import assert from "node:assert/strict";
import fs from "node:fs/promises";
import { PDFDocument, PDFName, PDFString, degrees } from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import fontkit from "../../webMain/resources/pdf-engine/vendor/fontkit.js";
globalThis.self = { fontkit };
globalThis.fetch = async url => new Response(await fs.readFile(url));
const { stampPdfDocument } = await import("../../webMain/resources/pdf-engine/stamp-worker.mjs");
const key = PDFName.of;
const source = await PDFDocument.create({ updateMetadata: false });
const { context, catalog } = source;
const first = source.addPage([300, 400]);
first.setCropBox(20, 30, 250, 350);
first.setRotation(degrees(90));
const last = source.addPage([300, 400]);
last.drawText("Untouched");
source.setTitle("Original title");
source.setSubject("Old subject");
const external = context.register(context.obj({ Type: "Annot", Subtype: "Link", Rect: [10, 10, 60, 30],
    A: { S: "URI", URI: PDFString.of("https://example.com/old") } }));
const unsafe = context.register(context.obj({ Type: "Annot", Subtype: "Link", Rect: [10, 40, 60, 70], A: { S: "Launch" } }));
first.node.set(key("Annots"), context.obj([external, unsafe]));
catalog.set(key("Names"), context.obj({ Dests: { Names: [PDFString.of("Section1"), [last.ref, "Fit"]] } }));

const root = context.obj({ Type: "Outlines", Count: 3 });
const rootRef = context.register(root);
const firstNode = context.obj({ Title: PDFString.of("Duplicate"), Parent: rootRef, Dest: [first.ref, "Fit"], Count: 1 });
const firstRef = context.register(firstNode);
const childRef = context.register(context.obj({ Title: PDFString.of("Nested"), Parent: firstRef, Dest: [last.ref, "Fit"] }));
firstNode.set(key("First"), childRef);
firstNode.set(key("Last"), childRef);
const secondRef = context.register(context.obj({ Title: PDFString.of("Duplicate"), Parent: rootRef, Prev: firstRef, Dest: [last.ref, "Fit"] }));
root.set(key("First"), firstRef);
root.set(key("Last"), secondRef);
firstNode.set(key("Next"), secondRef);
catalog.set(key("Outlines"), rootRef);
const ocg = context.register(context.obj({ Type: "OCG", Name: PDFString.of("Overlay") }));
const locked = context.register(context.obj({ Type: "OCG", Name: PDFString.of("Locked") }));
catalog.set(key("OCProperties"), context.obj({ OCGs: [ocg, locked], D: { BaseState: "ON", Locked: [locked] }, Configs: [{ BaseState: "ON" }] }));

const bytes = await source.save();
const untouched = bytes.slice();
const before = await stampPdfDocument(bytes, undefined, undefined, true);
assert.deepEqual(before.links.map(x => x.value), ["https://example.com/old"]);
assert.deepEqual(before.bookmarks.map(x => [x.depth, x.label]), [[0, "Duplicate"], [1, "Nested"], [0, "Duplicate"]]);
assert.deepEqual(before.layers.map(x => x.id), [0]);

const wrapper = body => `<?xml version="1.0" encoding="UTF-8"?><x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description xmlns:pdf="http://ns.adobe.com/pdf/1.3/" xmlns:dc="http://purl.org/dc/elements/1.1/" rdf:about="">${body}</rdf:Description></rdf:RDF></x:xmpmeta>`;
const xmp = wrapper('<dc:title><rdf:Alt><rdf:li xml:lang="x-default">Café &amp; notes</rdf:li></rdf:Alt></dc:title>');
async function apply(input, content) {
    return stampPdfDocument(input, undefined, () => JSON.stringify({ content, texts: [], overlays: [], marks: [] }));
}
const result = await apply(bytes, [
    { operation: "Text", page: 1, values: ["Café"], size: 14, color: [0, 0, 0], placement: [45, 150, 140, 42] },
    { operation: "LinkEdit", page: 1, id: 0, values: ["@Section1"] },
    { operation: "Link", page: 1, rect: [50, 70, 160, 90], values: ["#2"] },
    { operation: "BookmarkRename", id: 2, values: ["Second"] },
    { operation: "BookmarkMove", id: 2, values: ["up"] },
    { operation: "Layer", id: 0, values: ["off"] },
    { operation: "Metadata", values: ["Café & notes", "", "", "", "en-IN"], xmp: xmp.replace("</rdf:Description>", "<dc:language><rdf:Bag><rdf:li>en-IN</rdf:li></rdf:Bag></dc:language></rdf:Description>") },
]);
const after = await stampPdfDocument(result, undefined, undefined, true);
assert.deepEqual(after.links.map(x => x.value), ["@Section1", "#2"]);
assert.deepEqual(after.bookmarks.map(x => [x.depth, x.label]), [[0, "Second"], [0, "Duplicate"], [1, "Nested"]]);
assert.equal(after.layers[0].value, "off");
assert.deepEqual(after.metadata, ["Café & notes", "", "", "", "en-IN"]);
assert(after.xmp);
const reopened = await PDFDocument.load(result, { updateMetadata: false });
assert.equal(reopened.getPage(0).getRotation().angle, 90);
assert.equal(reopened.catalog.get(PDFName.of("Lang")).decodeText(), "en-IN");
assert.equal(reopened.catalog.lookup(PDFName.of("ViewerPreferences")).get(PDFName.of("DisplayDocTitle")).asBoolean(), true);
assert.deepEqual(reopened.getPage(0).getCropBox(), { x: 20, y: 30, width: 250, height: 350 });
assert.equal(reopened.getPage(1).node.Contents().size(), last.node.Contents().size());
const infos = reopened.catalog.lookup(key("OCProperties"));
assert(infos.has(key("Configs")));
assert.deepEqual(bytes, untouched);
await assert.rejects(apply(bytes, [{ operation: "LinkEdit", page: 1, id: 1, values: ["https://example.com"] }]), /unsupported-content-edit/);
await assert.rejects(apply(bytes, [{ operation: "Link", page: 1, rect: [50, 70, 160, 90], values: ["javascript:alert(1)"] }]), /invalid-selection/);
await assert.rejects(apply(bytes, [{ operation: "Link", page: 1, rect: [50, 70, 160, 90], values: ["@Missing"] }]), /unsupported-content-edit/);
const cleared = await apply(result, [{ operation: "Metadata", values: ["", "", "", ""], xmp: wrapper("") }]);
assert.deepEqual((await stampPdfDocument(cleared, undefined, undefined, true)).metadata, ["", "", "", "", "en-IN"]);
console.log("Content editor preserves nested destinations and other pages, rewrites safe links, updates metadata, and changes default layer visibility.");

const isolated = await PDFDocument.create({ updateMetadata: false });
const simplePage = isolated.addPage([250, 300]);
const duplicatePage = isolated.addPage([250, 300]);
const sharingPage = isolated.addPage([250, 300]);
const plainFont = isolated.context.register(isolated.context.obj({ Type: "Font", Subtype: "Type1", BaseFont: "Helvetica" }));
const shared = isolated.context.register(isolated.context.stream(new TextEncoder().encode("q BT /F1 14 Tf 20 80 Td (Shared) Tj ET Q")));
const resources = isolated.context.obj({ Font: { F1: plainFont } });
for (const page of [simplePage, duplicatePage, sharingPage]) page.node.set(key("Resources"), resources);
simplePage.node.set(key("Contents"), isolated.context.register(isolated.context.stream(new TextEncoder().encode("q BT /F1 14 Tf 20 80 Td (Simple) Tj ET Q"))));
for (const page of [duplicatePage, sharingPage]) page.node.set(key("Contents"), shared);
const isolatedBytes = await isolated.save();
const editable = await stampPdfDocument(isolatedBytes, undefined, undefined, true);
assert.deepEqual(editable.blocks.map(item => item.page), [1]);
const moved = await apply(isolatedBytes, [{ operation: "SimpleBlock", page: 1, id: 0, values: ["5", "-2", "Replacement", "blue", "keep"] }]);
const changed = await PDFDocument.load(moved);
assert.match(new TextDecoder().decode(changed.getPage(0).node.lookup(key("Contents")).getContents()), /0\.15 0\.32 0\.77 rg .*25\.000 78\.000 Td \(Replacement\)/);
assert.deepEqual((await stampPdfDocument(moved, undefined, undefined, true)).blocks.map(item => item.page), [1]);
await assert.rejects(apply(isolatedBytes, [{ operation: "SimpleBlock", page: 2, id: 0, values: ["5", "0", "", "keep", "keep"] }]), /unsupported-content-edit/);
console.log("Isolated existing text edits preserve scope and reject shared streams.");

const imagePdf = await PDFDocument.create({ updateMetadata: false });
const imagePage = imagePdf.addPage([240, 300]);
const png = Uint8Array.from(Buffer.from("iVBORw0KGgoAAAANSUhEUgAAACgAAAAoCAYAAACM/rhtAAAATElEQVR4nO3OwQmAAADDwJj9d9YVBBXz6L0DLczMzDxx3C5PzpeXjzuZxEmcxEmcxEmcxEmcxEmcxEmcxEmcxEmcfx+YmZnhUxdxpwIoxdzmugAAAABJRU5ErkJggg==", "base64"));
const originalImage = await imagePdf.embedPng(png);
imagePage.node.set(key("Resources"), imagePdf.context.obj({ XObject: { Im1: originalImage.ref } }));
imagePage.node.set(key("Contents"), imagePdf.context.register(imagePdf.context.stream(new TextEncoder().encode("q 100 0 0 80 20 40 cm /Im1 Do Q"))));
const imageInput = await imagePdf.save();
assert.equal((await stampPdfDocument(imageInput, undefined, undefined, true)).blocks[0].value, "image");
const imageResult = await stampPdfDocument(imageInput, png, () => JSON.stringify({
    content: [{ operation: "SimpleBlock", page: 1, id: 0, values: ["5", "0", "", "keep", "replace"] }],
    texts: [], overlays: [], marks: [],
}));
const replaced = await PDFDocument.load(imageResult);
assert.match(new TextDecoder().decode(replaced.getPage(0).node.lookup(key("Contents")).getContents()),
    /80\.000 0 0 80\.000 25\.000 40\.000 cm \/ToolkitImage1 Do/);
assert.equal((await stampPdfDocument(imageResult, undefined, undefined, true)).blocks[0].value, "image");
console.log("Isolated image replacement preserves aspect ratio and uses a new page resource.");
