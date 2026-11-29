import assert from "node:assert/strict";
import fs from "node:fs/promises";
import * as pdfLib from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import fontkit from "../../webMain/resources/pdf-engine/vendor/fontkit.js";

let reply;
globalThis.self = { fontkit, postMessage: value => { reply = value; }, close() {} };
globalThis.fetch = async url => {
    assert.equal(url.pathname.split("/").at(-1), "NotoSans-Regular.ttf");
    return new Response(await fs.readFile(url));
};
await import("../../webMain/resources/pdf-engine/watermark-worker.mjs");

const source = await pdfLib.PDFDocument.create();
const first = source.addPage([320, 420]);
first.setCropBox(40, 20, 200, 300);
first.setRotation(pdfLib.degrees(90));
first.drawText("Original 1", { x: 100, y: 130, size: 12 });
source.addPage([420, 220]).drawText("Original 2", { x: 100, y: 140, size: 12 });
const input = (await source.save()).buffer;
const style = { text: "DRAFT (É)", size: 24, opacity: 65, angle: 12, position: "Top" };
const spans = [{ first: 1, last: 1 }];

async function run(settings) {
    reply = undefined;
    await self.onmessage({ data: { input, spans, style: settings } });
    return reply;
}

const result = await run(style);
assert.equal(result.files?.[0]?.name, "watermarked.pdf");
const pdf = await pdfLib.PDFDocument.load(result.files[0].bytes);
assert.equal(pdf.getPageCount(), 2);
assert.equal(pdf.getPage(0).getRotation().angle, 90);
assert.deepEqual(pdf.getPage(0).getCropBox(), { x: 40, y: 20, width: 200, height: 300 });
assert.ok(pdf.getPage(0).node.Contents().size() > source.getPage(0).node.Contents().size());
assert.equal(pdf.getPage(1).node.Contents().size(), source.getPage(1).node.Contents().size());
assert.equal((await run({ ...style, text: "Draft 🙂" })).error, "watermark-glyph");
assert.equal((await run({ ...style, size: 144 })).error, "watermark-fit");
console.log("Watermark worker preserves rotation, crop, and unselected streams; validates glyphs and fit.");
