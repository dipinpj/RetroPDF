import assert from "node:assert/strict";
import * as p from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import { inspectionJob } from "../../webMain/resources/pdf-engine/inspection-worker.mjs";

const doc = await p.PDFDocument.create();
const page = doc.addPage([400, 500]);
doc.addPage();
doc.setTitle("Inspection fixture");
await doc.attach(new Uint8Array([0, 23, 127, 255]), "../folder/notes.bin", { mimeType: "application/octet-stream" });
const png = await doc.embedPng("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRfkAAAAASUVORK5CYII=");
page.drawImage(png, { x: 30, y: 20, width: 140, height: 140 });
page.drawImage(png, { x: 280, y: 300, width: 30, height: 30 });
const ctx = doc.context;
const go = ctx.register(ctx.obj({ Type: "Annot", Subtype: "Link", Rect: [10, 5, 35, 20],
    A: { S: "URI", URI: p.PDFString.of("javascript:alert(1)") } }));
page.node.addAnnot(go);
page.node.addAnnot(ctx.register(ctx.obj({ Type: "Annot", Subtype: "Link", Rect: [30, 20, 55, 36], Dest: [page.ref, "Fit"] })));
page.node.addAnnot(ctx.register(ctx.obj({ Type: "Annot", Subtype: "Link", Rect: [30, 40, 55, 55], Dest: [900, "Fit"] })));
const item = ctx.register(ctx.obj({ Title: p.PDFHexString.fromText("Chapter one"), Dest: [page.ref, "Fit"] }));
const outline = ctx.register(ctx.obj({ Type: "Outlines", First: item, Last: item, Count: 1 }));
doc.catalog.set(p.PDFName.of("Outlines"), outline);
const bytes = await doc.save();
const image = await inspectionJob(bytes, { mode: "Images", pages: [1] });
assert.equal(image.assets.length, 1);
assert.equal(image.assets[0].supported, true);
const attachments = await inspectionJob(bytes, { mode: "Attachments", pages: [1] });
assert.equal(attachments.assets.length, 1);
const extracted = await inspectionJob(bytes, { mode: "Attachments", pages: [1], keys: ["file-1"] });
assert.deepEqual([...extracted.parts[0].bytes], [0, 23, 127, 255]);
const details = (await inspectionJob(bytes, { mode: "Details", pages: [1] })).details;
assert.ok(details.some(item => item.name === "Title" && item.value === "Inspection fixture"));
assert.ok(details.some(item => item.type === "Bookmark" && item.name === "Chapter one" && item.value === "Internal page 1"));
assert.ok(details.some(item => item.type === "Link" && item.value === "Broken or unavailable destination"));
assert.ok(details.some(item => item.type === "LinkUri" && item.value.startsWith("javascript:")));

const oversized = await p.PDFDocument.create();
oversized.addPage();
await oversized.attach(new Uint8Array(8 * 1024 * 1024 + 1), "over-limit.txt");
const result = await oversized.save();
const descriptors = (await inspectionJob(result, { mode: "Attachments", pages: [1] })).assets;
assert.equal(descriptors[0].supported, false);
await assert.rejects(inspectionJob(result, { mode: "Attachments", pages: [1], keys: ["file-1"] }), /no longer available/);
const lying = await p.PDFDocument.load(result);
const entry = lying.context.enumerateIndirectObjects().find(([, object]) => object instanceof p.PDFRawStream &&
    object.dict.get(p.PDFName.of("Type"))?.asString() === "/EmbeddedFile")?.[1];
entry.dict.lookup(p.PDFName.of("Params"), p.PDFDict).set(p.PDFName.of("Size"), p.PDFNumber.of(1));
await assert.rejects(inspectionJob(await lying.save(), { mode: "Attachments", pages: [1], keys: ["file-1"] }), /allowed size/);
console.log("Inspection worker attachment caps, image deduplication, link classification, bookmarks, and metadata passed");
