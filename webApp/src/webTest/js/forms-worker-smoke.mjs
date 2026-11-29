import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import * as pdf from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import { applyFormPlan, inspectFormPdf } from "../../webMain/resources/pdf-engine/forms-worker.mjs";

const root = new URL("../../webMain/resources/pdf-engine/vendor/", import.meta.url);
globalThis.fontkit = createRequire(import.meta.url)("../../webMain/resources/pdf-engine/vendor/fontkit.js");
const font = () => readFile(new URL("NotoSans-Regular.ttf", root));
const key = pdf.PDFName.of;
const doc = await pdf.PDFDocument.create();
const first = doc.addPage([420, 580]);
const second = doc.addPage([400, 600]);
second.setRotation(pdf.degrees(90));
second.setCropBox(20, 30, 350, 550);
const form = doc.getForm();
const text = form.createTextField("applicant");
text.enableRequired();
text.acroField.dict.set(key("TU"), pdf.PDFHexString.fromText("Applicant name"));
text.addToPage(first, { x: 40, y: 440, width: 190, height: 27 });
const check = form.createCheckBox("agree");
check.addToPage(first, { x: 40, y: 400 });
const radio = form.createRadioGroup("size");
radio.addOptionToPage("Small", first, { x: 40, y: 340 });
radio.addOptionToPage("Large", first, { x: 120, y: 340 });
const combo = form.createDropdown("region");
combo.setOptions(["North", "South"]);
combo.addToPage(first, { x: 40, y: 290, width: 150, height: 25 });
const source = await doc.save();

const definition = {
    fields: [
        { kind: "Text", name: "project", label: "Project name", page: 2, rect: [10, 15, 40, 8], required: true },
        { kind: "Dropdown", name: "status", label: "Status", page: 2, rect: [10, 30, 40, 8], required: false, options: ["Open", "Closed"] },
        { kind: "Check", name: "approved", label: "Approved", page: 2, rect: [10, 45, 6, 8], required: false },
        { kind: "Signature", name: "signer", label: "Sign here", page: 2, rect: [10, 60, 50, 10], required: false },
    ],
    edits: [["applicant", "Café García"], ["agree", "true"], ["size", "Large"], ["region", "South"],
        ["project", "Form fixture"], ["status", "Closed"], ["approved", "true"]],
    flatten: false,
};
const result = await applyFormPlan(source, definition, font);
const parsed = await inspectFormPdf(result);
const fields = new Map(parsed.fields.map(field => [field.name, field]));
assert.equal(parsed.pages, 2);
assert.equal(fields.get("applicant").value, "Café García");
assert.equal(fields.get("applicant").label, "Applicant name");
assert.equal(fields.get("agree").value, "true");
assert.equal(fields.get("size").value, "Large");
assert.equal(fields.get("region").value, "South");
assert.equal(fields.get("status").value, "Closed");
assert.equal(fields.get("approved").value, "true");
assert.equal(fields.get("signer").kind, "Signature");
assert.equal(fields.get("project").required, true);

const filled = await pdf.PDFDocument.load(result);
const placed = filled.getForm().getTextField("project").acroField.getWidgets()[0];
const rawRect = placed.getRectangle();
const near = (actual, expected) => assert.ok(Math.abs(actual - expected) < .001, actual + " != " + expected);
near(rawRect.x, 72.5);
near(rawRect.y, 85);
near(rawRect.width, 28);
near(rawRect.height, 220);
assert.equal(placed.getAppearanceCharacteristics().getRotation(), 90);

const flattened = await applyFormPlan(source, { ...definition, flatten: true }, font);
const flat = await pdf.PDFDocument.load(flattened);
assert.equal(flat.catalog.has(key("AcroForm")), false);
assert.equal(flat.getPageCount(), 2);
assert.equal(flat.getPages().some(page => page.node.Annots()?.size() > 0), false);
assert.ok(flat.getPages().every(page => (page.node.Contents()?.size?.() ?? 0) > 0));

const xfaDoc = await pdf.PDFDocument.create();
xfaDoc.addPage();
xfaDoc.getForm().acroForm.dict.set(key("XFA"), pdf.PDFString.of("test fixture"));
await assert.rejects(inspectFormPdf(await xfaDoc.save({ updateFieldAppearances: false })), /XFA/);
const signed = await pdf.PDFDocument.load(result);
signed.getForm().getSignature("signer").acroField.dict.set(key("V"), signed.context.obj({ Type: "Sig" }));
await assert.rejects(inspectFormPdf(await signed.save({ updateFieldAppearances: false })), /signed/);
console.log("AcroForm fill, widget creation, rotated crop placement, flatten, and incompatible input checks passed");
