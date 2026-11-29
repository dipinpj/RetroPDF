const fs = require('node:fs');
const assert = require('node:assert/strict');
const path = require('node:path');
const root = path.resolve(__dirname, '../../webMain/resources/pdf-engine');
const Qpdf = require(path.join(root, 'vendor/qpdf.js'));

const objects = [
  '<< /Type /Catalog /Pages 2 0 R >>',
  '<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 /Rotate 90 >>',
  ...[5, 6].map(n => `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n === 5 ? 200 : 300} 200] /Resources << /Font << /F1 7 0 R >> >> /Contents ${n} 0 R${n === 6 ? " /Rotate 0" : ""} >>`),
  ...['Page One', 'Page Two'].map(label => {
    const stream = `BT /F1 16 Tf 25 100 Td (${label}) Tj ET\n`;
    return `<< /Length ${stream.length} >>\nstream\n${stream}endstream`;
  }),
  '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
];
let pdf = '%PDF-1.4\n';
const offsets = objects.map((object, index) => {
  const offset = pdf.length;
  pdf += `${index + 1} 0 obj\n${object}\nendobj\n`;
  return offset;
});
const xref = pdf.length;
pdf += `xref\n0 8\n0000000000 65535 f \n${offsets.map(n => String(n).padStart(10,'0') + ' 00000 n \n').join('')}trailer\n<< /Size 8 /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`;


const vm = require('node:vm');
const browserResponse = Response;
const wasm = fs.readFileSync(path.join(root,'vendor/qpdf.wasm'));
async function run(input, spans, inputs, extracting, rotation, protection, compression, optimization) {
    let result;
    const context = vm.createContext({
        loadOptimization: () => import(path.join(root, "pdf-optimization.mjs")),
        self: { location: {href:'https://local.test/pdf-engine/split-worker.js'}, postMessage: reply => result = reply, close() {} },
        URL, ArrayBuffer, Uint8Array, TextDecoder, WebAssembly, crypto: require("node:crypto").webcrypto, console, setTimeout, clearTimeout, Response: browserResponse,
        fetch: async url => {
            assert.equal(url, 'https://local.test/pdf-engine/vendor/qpdf.wasm');
            return new browserResponse(wasm, { headers: {'Content-Type':'application/wasm'} });
        },
        importScripts: file => vm.runInContext(fs.readFileSync(path.join(root,file),'utf8'),context),
    });
    vm.runInContext(fs.readFileSync(path.join(root,'split-worker.js'),'utf8')
        .replaceAll('import("./pdf-optimization.mjs")', 'loadOptimization()'), context);
    await context.self.onmessage({data:{input, spans, inputs, extracting, rotation, protection, compression, optimization}});
    return result;
}
(async () => {
    const encode = text => new TextEncoder().encode(text).buffer;
    assert.equal((await run(encode(pdf))).pageCount, 2);
    const restricted = await run(encode(pdf), undefined, undefined, undefined, undefined,
        { password: "fixture password", canPrint: false, canCopy: false });
    assert.equal(restricted.files?.length, 1, restricted.error);
    const lockedBytes = restricted.files[0].bytes;
    assert.equal((await run(lockedBytes.slice(0), undefined, undefined, undefined, undefined,
        { currentPassword: "wrong", unlock: true })).error, "incorrect-password");
    const openCopy = await run(lockedBytes.slice(0), undefined, undefined, undefined, undefined,
        { currentPassword: "fixture password", unlock: true });
    assert.equal(openCopy.files?.length, 1, openCopy.error);
    assert.equal((await run(openCopy.files[0].bytes)).pageCount, 2);
    const options = [{ first: 1, last: 2 }];
    const optimize = (input, action) => run(input, options, undefined, undefined, undefined, undefined, undefined, { action });
    const compact = await optimize(encode(pdf), 'Compact');
    assert.equal(compact.files?.length, 1, compact.error);
    const repaired = await optimize(encode(pdf.replace(/startxref\n\d+/, 'startxref\n1')), 'Repair');
    assert.equal(repaired.files?.length, 1, repaired.error);
    const linearized = await optimize(encode(pdf), 'Linearize');
    assert.equal(linearized.files?.length, 1, linearized.error);
    assert.match(Buffer.from(linearized.files[0].bytes).subarray(0, 256).toString(), /\/Linearized/);
    const { PDFDocument, PDFName, StandardFonts } = await import(path.join(root, 'vendor/pdf-lib.mjs'));
    const rich = await PDFDocument.create({ updateMetadata: false });
    rich.setTitle('Private title');
    rich.catalog.set(PDFName.of('Metadata'), rich.context.register(rich.context.flateStream(
        new TextEncoder().encode('<fixture>document XMP</fixture>'),
        { Type: 'Metadata', Subtype: 'XML' })));
    const richPage = rich.addPage([300, 400]);
    const nested = await PDFDocument.create();
    const inner = nested.addPage([300, 400]);
    inner.drawText('Nested text', { font: await nested.embedFont(StandardFonts.Helvetica) });
    await nested.flush();
    richPage.drawPage(await rich.embedPage(inner));
    await rich.attach(new Uint8Array([1, 2, 3]), 'fixture.bin');
    rich.getForm().createTextField('fixture-field').addToPage(richPage);
    rich.context.register(rich.context.obj({ UnusedFixture: true }));
    const richBytes = await rich.save();
    const richRun = settings => run(richBytes.slice().buffer, [{ first: 1, last: 1 }], undefined, undefined, undefined,
        undefined, undefined, settings);
    const inspection = await richRun({ action: 'Inspect' });
    assert.equal(inspection.report?.result, null, inspection.error);
    assert.match(inspection.report.notes[0], /300.0 × 400.0 pt.*\nFonts: Helvetica/);
    const withoutInfo = await richRun({ action: 'Metadata', info: true, xmp: false });
    assert.equal(withoutInfo.files?.length, 1, withoutInfo.error);
    const stripped = await PDFDocument.load(withoutInfo.files[0].bytes, { updateMetadata: false });
    assert.equal(stripped.context.trailerInfo.Info, undefined);
    assert(stripped.catalog.has(PDFName.of('Metadata')));
    const withoutXmp = await richRun({ action: 'Metadata', info: false, xmp: true });
    assert.equal(withoutXmp.files?.length, 1, withoutXmp.error);
    const metadata = await PDFDocument.load(withoutXmp.files[0].bytes, { updateMetadata: false });
    assert(!metadata.catalog.has(PDFName.of('Metadata')));
    assert.equal(metadata.getTitle(), 'Private title');
    const compactRich = await richRun({ action: 'Compact' });
    assert.equal(compactRich.files?.length, 1, compactRich.error);
    const clean = await PDFDocument.load(compactRich.files[0].bytes, { updateMetadata: false });
    assert(clean.catalog.has(PDFName.of('Names')));
    assert.equal(clean.getForm().getTextField('fixture-field').getName(), 'fixture-field');
    assert(!clean.context.enumerateIndirectObjects().some(([, object]) => object.has?.(PDFName.of('UnusedFixture'))));
    const split = await run(encode(pdf), [{first:2,last:2}]);
    assert.equal(split.files.length, 1);
    assert.equal(split.files[0].name, 'split-001.pdf');
    const originalFetch = globalThis.fetch;
    let engine;
    try {
        // The Node build expects native filesystem loading.
        globalThis.fetch = undefined;
        engine = await Qpdf({ wasmBinary: wasm });
    } finally {
        globalThis.fetch = originalFetch;
    }
    engine.FS.writeFile('/split.pdf', new Uint8Array(split.files[0].bytes));
    engine.callMain(['--stream-data=uncompress','/split.pdf','/plain.pdf']);
    const plain = new TextDecoder().decode(engine.FS.readFile('/plain.pdf'));
    assert.match(plain,/\(Page Two\) Tj/);
    assert.doesNotMatch(plain,/\(Page One\) Tj/);
    engine.FS.writeFile('/source.pdf', new Uint8Array(encode(pdf)));
    engine.callMain(['--encrypt','open','owner','256','--','/source.pdf','/locked.pdf']);
    assert.equal((await run(engine.FS.readFile('/locked.pdf').slice().buffer)).error,'protected-input');
    assert.equal((await run(encode('not a pdf'))).error,'unreadable-input');
    assert.equal((await run(encode(pdf),[{first:1,last:2},{first:2,last:2}])).error,'invalid-selection');
    const first = (await run(encode(pdf), [{first:1,last:1}])).files[0].bytes;
    const second = split.files[0].bytes;
    const merge = await run(undefined, undefined, [second, first, second]);
    assert.equal(merge.pageCount, 3);
    assert.equal(merge.files[0].name, 'merged.pdf');
    engine.FS.writeFile('/merged.pdf', new Uint8Array(merge.files[0].bytes));
    for (const [index, [label, width]] of [['Page Two', 300], ['Page One', 200], ['Page Two', 300]].entries()) {
        const selected = `/check-${index}.pdf`;
        engine.callMain(['--empty','--stream-data=uncompress','--pages','/merged.pdf',String(index + 1),'--',selected]);
        const page = new TextDecoder().decode(engine.FS.readFile(selected));
        assert.ok(page.includes(`(${label}) Tj`));
        assert.match(page, new RegExp(`/MediaBox \\[ 0 0 ${width} 200 \\]`));
    }
    assert.equal((await run(undefined, undefined, [first, encode('not a pdf')])).error, 'unreadable-input');
    assert.equal((await run(undefined, undefined, [first])).error, 'invalid-selection');
    const extracted = await run(encode(pdf), [{first:2,last:2}, {first:1,last:1}], undefined, true);
    assert.equal(extracted.files.length, 1);
    assert.equal(extracted.files[0].name, 'extracted-pages.pdf');
    engine.FS.writeFile('/extracted.pdf', new Uint8Array(extracted.files[0].bytes));
    for (const [index, label] of ['Page Two', 'Page One'].entries()) {
        const selected = `/extracted-check-${index}.pdf`;
        engine.callMain(['--empty','--stream-data=uncompress','--pages','/extracted.pdf', String(index + 1), '--', selected]);
        const page = new TextDecoder().decode(engine.FS.readFile(selected));
        assert.ok(page.includes(`(${label}) Tj`));
    }
    const duplicated = await run(encode(pdf), [{first:1,last:2}, {first:2,last:2}], undefined, true);
    assert.equal(duplicated.error, 'invalid-selection');

    const rotationSpans = [{first:1,last:1}];
    const orientation = await run(encode(pdf), undefined, undefined, false, 0);
    assert.deepEqual(Array.from(orientation.rotations), [90, 0]);
    const rotated = await run(encode(pdf), rotationSpans, undefined, false, 90);
    assert.equal(rotated.files[0].name, 'rotated.pdf');
    const after = await run(rotated.files[0].bytes, undefined, undefined, false, 0);
    assert.deepEqual(Array.from(after.rotations), [180, 0]);
    engine.FS.writeFile('/rotated.pdf', new Uint8Array(rotated.files[0].bytes));
    engine.callMain(['--stream-data=uncompress', '/rotated.pdf', '/plain-rotated.pdf']);
    const rotatedText = new TextDecoder().decode(engine.FS.readFile('/plain-rotated.pdf'));
    assert.match(rotatedText, /\(Page One\) Tj/);
    assert.match(rotatedText, /\(Page Two\) Tj/);
    assert.equal((await run(encode(pdf), rotationSpans, undefined, false, 0)).error, 'invalid-selection');
    const passphrase = "--Example passphrase #27 ";
    const protectedPdf = await run(encode(pdf), undefined, undefined, false, undefined, { password: passphrase, currentPassword: null });
    assert.equal(protectedPdf.files?.[0]?.name, 'protected.pdf');
    const protectedBytes = protectedPdf.files[0].bytes;
    assert.equal((await run(protectedBytes)).error, 'protected-input');
    const wrongReplacement = await run(protectedBytes, undefined, undefined, false, undefined, {
        password: 'Replacement example password', currentPassword: 'incorrect',
    });
    assert.equal(wrongReplacement.error, 'incorrect-password');
    const replacement = await run(protectedBytes, undefined, undefined, false, undefined, {
        password: 'Replacement example password', currentPassword: passphrase,
    });
    assert.equal(replacement.files?.[0]?.name, 'protected.pdf');
    assert.equal((await run(replacement.files[0].bytes)).error, 'protected-input');
    assert.doesNotMatch(new TextDecoder().decode(protectedBytes), /Page One/);
    const compress = (bytes, quality) => run(bytes, undefined, undefined, false, undefined, undefined, quality);
    const scanSource = scanFixture();
    if (process.env.SCAN_FIXTURE) fs.writeFileSync(process.env.SCAN_FIXTURE, new Uint8Array(scanSource));
    const lossless = await compress(encode(pdf.slice(0, xref) + " ".repeat(3000) + pdf.slice(xref).replace(String(xref), String(xref + 3000))), 100);
    assert.equal(lossless.pageCount, 2, JSON.stringify(lossless));
    const fallback = await compress(scanSource, 42);
    assert.equal(fallback.pageCount, 2);
    assert.equal(fallback.compression.scanApplied, false); // Node fixture has no browser canvas.
    assert.equal(fallback.compression.original, scanSource.byteLength);
    const repeated = await compress(lossless.files[0].bytes, 100);
    assert.equal(repeated.files.length, 0, JSON.stringify(repeated.compression));
    assert.equal((await compress(protectedBytes, 100)).error, 'protected-input');
    assert.equal((await compress(scanSource, 34)).error, 'invalid-selection');
    await verifyWorkspaceChain(encode(pdf));
    console.log('Worker split, merge, extract, rotation, protection and compression passed');
})().catch(error => { console.error(error); process.exitCode = 1; });

function scanFixture(masked = false) {
    const size = 600;
    const image = Buffer.alloc(size * size * 3);
    let random = 431;
    for (let index = 0; index < image.length; index++) {
        random = (Math.imul(random, 1664525) + 1013904223) >>> 0;
        image[index] = ((random >>> 24) % 40) + (index % 360 > 160 ? 170 : 45);
    }
    const compressed = require('node:zlib').deflateSync(image);
    const scanObjects = objects.map(object => Buffer.from(object));
    scanObjects[2] = Buffer.from(objects[2].replace('/Font <<', '/XObject << /Im 8 0 R >> /Font <<'));
    const contents = 'q 200 0 0 200 0 0 cm /Im Do Q BT /F1 16 Tf 25 100 Td (Page One) Tj ET\n';
    scanObjects[4] = Buffer.from(`<< /Length ${contents.length} >>\nstream\n${contents}endstream`);
    scanObjects.push(Buffer.concat([
        Buffer.from(`<< /Type /XObject /Subtype /Image /Width ${size} /Height ${size} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode ${masked ? '/Mask [0 0 0 0 0 0]' : ''} /Length ${compressed.length} >>\nstream\n`),
        compressed,
        Buffer.from('\nendstream'),
    ]));
    const chunks = [Buffer.from('%PDF-1.4\n')];
    let offset = chunks[0].length;
    const locations = scanObjects.map((object, index) => {
        const start = offset;
        const chunk = Buffer.concat([Buffer.from(`${index + 1} 0 obj\n`), object, Buffer.from('\nendobj\n')]);
        chunks.push(chunk);
        offset += chunk.length;
        return String(start).padStart(10, '0') + ' 00000 n \n';
    });
    const count = locations.length + 1;
    chunks.push(Buffer.from(`xref\n0 ${count}\n0000000000 65535 f \n${locations.join('')}trailer\n<< /Size ${count} /Root 1 0 R >>\nstartxref\n${offset}\n%%EOF\n`));
    return Uint8Array.from(Buffer.concat(chunks)).buffer;
}

async function verifyWorkspaceChain(input) {
    globalThis.File = require('node:buffer').File;
    globalThis.Worker = class {
        postMessage({ input, spans, inputs, extracting, rotation, protection, compression }) {
            run(input, spans, inputs, extracting, rotation, protection, compression)
                .then(data => this.onmessage({ data }), error => this.onerror(error));
        }
        terminate() {}
    };
    const workspace = await import(path.join(root, 'browser-workflow.mjs'));
    const invoke = (method, ...args) => new Promise((resolve, reject) =>
        method(...args, (...values) => resolve(values), reject));
    await invoke(workspace.adoptWorkspacePdf, input, 'invoice.pdf');
    assert.deepEqual(await invoke(workspace.openWorkspacePdf, 'extract'), ['invoice.pdf', 2, '']);
    await invoke(workspace.splitPdf, 'extract', '2-2', 0);
    await invoke(workspace.useStagedPdf, 'extract', 0, 'invoice-extracted-20261127-100000Z.pdf');
    assert.deepEqual(await invoke(workspace.openWorkspacePdf, 'rotate'),
        ['invoice-extracted-20261127-100000Z.pdf', 1, '0']);
    await invoke(workspace.splitPdf, 'rotate', '1-1', 90);
    await invoke(workspace.useStagedPdf, 'rotate', 0, 'invoice-extracted-rotated-20261127-100100Z.pdf');
    assert.deepEqual(await invoke(workspace.openWorkspacePdf, 'rotate'),
        ['invoice-extracted-rotated-20261127-100100Z.pdf', 1, '90']);
    const [, name, pages] = await invoke(workspace.inspectWorkspaceForMerge);
    assert.equal(name, 'invoice-extracted-rotated-20261127-100100Z.pdf');
    assert.equal(pages, 1);
    workspace.clearWorkspacePdf();
    await assert.rejects(invoke(workspace.openWorkspacePdf, 'extract'), error => error === 'unreadable-input');
    console.log('Workspace selection, extract-to-rotate chaining and merge seed passed');
}
