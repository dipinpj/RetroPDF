import assert from "node:assert/strict";
import { PDFArray, PDFDocument, PDFDict, PDFName, degrees, StandardFonts } from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import { organizePages } from "../../webMain/resources/pdf-engine/organize-pages.mjs";

const a = await PDFDocument.create();
const first = a.addPage([300, 400]);
const second = a.addPage([400, 500]);
second.setRotation(degrees(90));
second.setCropBox(15, 20, 250, 320);
const font = await a.embedFont(StandardFonts.Helvetica);
first.drawText("First page", { x: 45, y: 100, size: 12, font });
second.drawText("Second page", { x: 45, y: 100, size: 12, font });
first.node.addAnnot(a.context.register(a.context.obj({
    Type: "Annot", Subtype: "Link", Rect: [0, 0, 35, 35], Dest: [second.ref, "Fit"],
})));
second.node.addAnnot(a.context.register(a.context.obj({
    Type: "Annot", Subtype: "Link", Rect: [0, 0, 35, 35],
    A: { S: "GoTo", D: [first.ref, "Fit"] },
})));
const b = await PDFDocument.create();
b.addPage([333, 444]);
const source = (await a.save()).slice().buffer;
const donor = (await b.save()).slice().buffer;
const originalBytes = source.slice(0);
const sequence = [[0, 2], [2, 0], [1, 1], [0, 1], [0, 2], [3, 0]].map(([source, page]) => ({ source, page }));
const result = await PDFDocument.load(await organizePages([source, donor], sequence));
const pages = result.getPages();
assert.deepEqual(pages.map(page => Math.round(page.getWidth())), [400, 595, 333, 300, 400, 612]);
assert.deepEqual(pages.map(page => page.getRotation().angle), [90, 0, 0, 0, 90, 0]);
assert.equal(pages[0].getCropBox().width, 250);
assert.notEqual(pages[0].ref.toString(), pages[4].ref.toString());
const annotations = page => result.context.lookup(page.node.get(PDFName.of("Annots")), PDFArray);
const link = result.context.lookup(annotations(pages[3]).get(0), PDFDict);
assert.equal(link.lookup(PDFName.of("Dest"), PDFArray).get(0).toString(), pages[0].ref.toString());
const back = result.context.lookup(annotations(pages[0]).get(0), PDFDict)
    .lookup(PDFName.of("A"), PDFDict).lookup(PDFName.of("D"), PDFArray);
assert.equal(back.get(0).toString(), pages[3].ref.toString());
const deleted = await PDFDocument.load(await organizePages([source], [{ source: 0, page: 1 }]));
const remaining = deleted.getPages()[0].node.Annots();
assert.equal(remaining?.size() ?? 0, 0);
assert.deepEqual(new Uint8Array(source), new Uint8Array(originalBytes));
await assert.rejects(organizePages([source], [{ source: 1, page: 1 }]), { code: "invalid-selection" });
await assert.rejects(organizePages([source], []), { code: "invalid-selection" });
console.log("Organizer ordering, donor, blanks, rotations, crop boxes, and internal destinations passed.");
