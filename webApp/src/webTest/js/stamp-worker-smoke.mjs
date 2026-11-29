import assert from "node:assert/strict";
import fs from "node:fs/promises";
import { PDFArray, PDFDict, PDFDocument, PDFHexString, PDFName, degrees } from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import fontkit from "../../webMain/resources/pdf-engine/vendor/fontkit.js";

globalThis.self = { fontkit };
globalThis.fetch = async url => new Response(await fs.readFile(url));
const { stampPdfDocument } = await import("../../webMain/resources/pdf-engine/stamp-worker.mjs");

const source = await PDFDocument.create();
const page = source.addPage([430, 500]);
page.setCropBox(20, 30, 300, 400);
page.setRotation(degrees(90));
source.addPage([430, 500]);
const bytes = await source.save();
const original = bytes.slice();
const base = { size: 14, opacity: .75, position: "Bottom", scale: 35, overlays: [], barcode: null, texts: [], marks: [] };
const key = PDFName.of;
const reopen = async plan => PDFDocument.load(await stampPdfDocument(bytes, undefined, geometry => {
    assert.equal(geometry, "20,30,300,400,90,1\n0,0,430,500,0,1");
    return JSON.stringify({ ...base, ...plan });
}), { updateMetadata: false });

const numbered = await reopen({ texts: [[0, [["Bottom", ["REF-009"]], ["Top", ["Quarterly report", "Accounting"]]]]] });
assert.equal(numbered.getPageCount(), 2);
assert.equal(numbered.getPage(0).getRotation().angle, 90);
assert.ok(numbered.getPage(0).node.Contents());
assert.equal(numbered.getPage(1).node.Contents(), undefined);
assert.deepEqual(numbered.getPage(0).getCropBox(), { x: 20, y: 30, width: 300, height: 400 });

const rect = [100, 120, 180, 145];
const mark = { page: 0, rect, color: [1, .65, 0], quads: [100, 145, 180, 145, 100, 120, 180, 120],
    ink: [100, 120, 138, 138, 180, 145], appearance: "q 1 0.65 0 rg 100 120 80 25 re f Q",
    text: "നമസ്കാരം — café", author: "QA" };
const types = ["Highlight", "Underline", "StrikeOut", "Ink", "Square", "Circle", "Text"];
const annotated = await reopen({ marks: types.map(type => ({ ...mark, type })) });
const items = annotated.getPage(0).node.lookup(key("Annots"), PDFArray);
assert.equal(items.size(), types.length);
for (const [index, type] of types.entries()) {
    const item = items.lookup(index, PDFDict);
    assert.equal(item.get(key("Subtype")), key(type));
    assert.ok(item.lookup(key("AP"), PDFDict).get(key("N")));
}
assert.equal(items.lookup(6, PDFDict).lookup(key("Contents"), PDFHexString).decodeText(), mark.text);
assert.equal(annotated.getPage(1).node.get(key("Annots")), undefined);
const png = Uint8Array.from(Buffer.from("iVBORw0KGgoAAAANSUhEUgAAACgAAAAoCAYAAACM/rhtAAAATElEQVR4nO3OwQmAAADDwJj9d9YVBBXz6L0DLczMzDxx3C5PzpeXjzuZxEmcxEmcxEmcxEmcxEmcxEmcxEmcxEmcxEmcfx+YmZnhUxdxpwIoxdzmugAAAABJRU5ErkJggg==", "base64"));
const withImage = await PDFDocument.load(await stampPdfDocument(bytes, png, () => JSON.stringify({ ...base, overlays: [1] })));
const images = withImage.getPage(1).node.Resources().lookup(key("XObject"), PDFDict);
const overlay = withImage.context.lookup(images.values()[0]);
assert.equal(overlay.dict.get(key("Subtype")), key("Image"));
assert.ok(overlay.dict.get(key("SMask")));
assert.equal(withImage.getPage(0).node.Contents(), undefined);
assert.deepEqual(bytes, original);
await assert.rejects(reopen({ texts: [[0, [["Bottom", ["🙂"]]]]] }), /watermark-glyph/);
console.log("Stamps preserve rotated crop, vector text, annotation appearances, Unicode, and unselected pages.");
