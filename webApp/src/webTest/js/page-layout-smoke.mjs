import assert from "node:assert/strict";
import { applyPageLayout } from "../../webMain/resources/pdf-engine/page-layout.mjs";
import { degrees, PDFDocument, PDFName, PDFDict, PDFNumber } from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";

const source = await PDFDocument.create();
const page = source.addPage([400, 600]);
page.setCropBox(20, 30, 300, 500);
page.setRotation(degrees(90));
page.drawText("Keep selectable vector contents", { x: 60, y: 130 });
source.addPage([612, 792]);
const input = await source.save();
const unchanged = input.slice();
const crop = await applyPageLayout(input, geometry => {
    assert.equal(geometry, "20,30,300,500,90\n0,0,612,792,0");
    return JSON.stringify([[500, 300, [0, 40, 50, 240, 300]], [612, 792, [1, 0, 0, 612, 792, 1, 0, 0, 1, 0, 0]]]);
});
const cropped = await PDFDocument.load(crop);
assert.deepEqual(cropped.getPage(0).getCropBox(), { x: 40, y: 50, width: 240, height: 300 });
assert.equal(cropped.getPage(0).getRotation().angle, 90);
assert.equal(cropped.getPage(1).getMediaBox().height, 792);

const composed = await PDFDocument.load(await applyPageLayout(input, () =>
    JSON.stringify([[500, 300, [0, 0, 0, 500, 300, 0, -1, 1, 0, -30, 320]], [612, 792, [1, 0, 0, 612, 792, 1, 0, 0, 1, 0, 0]]])));
assert.equal(composed.getPageCount(), 2);
assert.equal(composed.getPage(0).getRotation().angle, 0);
assert.deepEqual(composed.getPage(0).getSize(), { width: 500, height: 300 });
assert.equal(composed.getPage(0).node.Resources().lookup(PDFName.of("XObject"), PDFDict).keys().length, 1);
assert.deepEqual(input, unchanged);

source.catalog.set(PDFName.of("AcroForm"), source.context.obj({ Fields: [] }));
await assert.rejects(applyPageLayout(await source.save(), () => assert.fail("Form should be rejected")),
    { code: "interactive-layout" });
source.catalog.delete(PDFName.of("AcroForm"));
page.node.set(PDFName.of("UserUnit"), PDFNumber.of(2));
await assert.rejects(applyPageLayout(await source.save(), () => assert.fail("Nonstandard user unit should be rejected")),
    { code: "unsupported-layout" });
await assert.rejects(applyPageLayout(input, () => "null"), { code: "invalid-layout" });
console.log("Layout crop, rotation, vector forms, source preservation, and unsupported document checks passed.");
