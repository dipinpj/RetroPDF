import assert from "node:assert/strict";
import fs from "node:fs/promises";
import { PDFDocument, PDFName, PDFRawStream, PDFString } from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import { processSecurity } from "../../webMain/resources/pdf-engine/security-worker.mjs";
const key = PDFName.of;
const pdf = await PDFDocument.create();
const page = pdf.addPage([300, 400]);
page.drawText("Leave searchable text");
pdf.setTitle("FIXTURE-METADATA");
await pdf.attach(new Uint8Array([10, 24, 8]), "fixture.dat");
const { context, catalog } = pdf;
catalog.set(key("Metadata"), context.register(context.stream(new TextEncoder().encode("<fixture>hidden</fixture>"),
    { Type: "Metadata", Subtype: "XML" })));
catalog.set(key("OpenAction"), context.obj({ S: "JavaScript", JS: PDFString.of("void 0") }));
const action = context.register(context.obj({ Type: "Annot", Subtype: "Link", Rect: [20, 30, 80, 50],
    A: { S: "URI", URI: PDFString.of("https://example.com/") } }));
page.node.set(key("Annots"), context.obj([action]));
const input = await pdf.save();
const originalBytes = input.slice();
const sanitized = await processSecurity({ input, options: { action: "Sanitize", metadata: true, attachments: true, actions: true } });
const checked = await PDFDocument.load(sanitized.bytes, { updateMetadata: false });
assert.equal(checked.context.trailerInfo.Info, undefined);
assert.equal(checked.catalog.has(key("OpenAction")), false);
assert.equal(checked.catalog.has(key("Metadata")), false);
assert.equal(checked.catalog.lookup(key("Names")).has(key("EmbeddedFiles")), false);
assert.equal(checked.getPage(0).node.lookup(key("Annots")).lookup(0).has(key("A")), false);
assert(!checked.context.enumerateIndirectObjects().some(([, obj]) => obj instanceof PDFRawStream && obj.dict.get(key("Type")) === key("EmbeddedFile")));
assert(checked.getPage(0).node.Contents());
assert.deepEqual(input, originalBytes);
assert.deepEqual((await processSecurity({ input, options: { action: "Verify" } })).report, ["No digital signatures found."]);

const visible = await processSecurity({ input, options: { action: "Visible", image: false, marks: [[1, [[.3, .4], [.35, .45], [.5, .42]]]] } });
const signedPage = (await PDFDocument.load(visible.bytes)).getPage(0);
assert(signedPage.node.Contents().size() > page.node.Contents().size());
await assert.rejects(processSecurity({ options: { action: "Redact" }, rasters: [] }), /security-raster-limit/);
for (const path of process.argv.slice(2)) {
    const report = (await processSecurity({ input: new Uint8Array(await fs.readFile(path)), options: { action: "Verify" } })).report;
    if (path.includes("tampered")) assert.match(report.join(), /Integrity: Failed/);
    else if (path.includes("signed")) assert.match(report.join(), /Integrity: Valid for this file/);
    console.log(report.join("\n"));
}
console.log("Security worker removes selected objects and actions, preserves visible content, and appends visible ink.");
