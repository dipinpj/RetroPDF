import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { strToU8, zipSync } from "../../webMain/resources/pdf-engine/vendor/fflate.mjs";
import { PDFDocument } from "../../webMain/resources/pdf-engine/vendor/pdf-lib.mjs";
import { readConversion, renderConversion } from "../../webMain/resources/pdf-engine/conversion-worker.mjs";

const vendor = new URL("../../webMain/resources/pdf-engine/vendor/", import.meta.url);
globalThis.fontkit = createRequire(import.meta.url)("../../webMain/resources/pdf-engine/vendor/fontkit.js");
const font = readFileSync(new URL("NotoSans-Regular.ttf", vendor));

assert.equal(readConversion(strToU8("Καφές"), false), "Καφές");
assert.throws(() => readConversion(new Uint8Array([0xc3, 0x28]), false), TypeError);
assert.equal(readConversion(zipSync({ "word/document.xml": strToU8("<document/>") }), true),
    "word/document.xml\u001f<document/>");
assert.throws(() => readConversion(zipSync({ "../word/document.xml": strToU8("x") }), true), /invalid/);
assert.throws(() => readConversion(zipSync({ "word/document.xml": new Uint8Array(2 * 1024 * 1024 + 1) }), true), /limit/);

const bytes = await renderConversion([
    [595, 842, [[30, 790, 120, 30, 0, "", 1], [35, 800, 0, 0, 12, "Καφές — café", 0]]],
    [595, 842, [[30, 790, 120, 30, 0, "", 2], [35, 800, 0, 0, 12, "Second page", 0]]],
], font);
const document = await PDFDocument.load(bytes);
assert.equal(document.getPageCount(), 2);
assert.deepEqual(document.getPage(0).getSize(), { width: 595, height: 842 });
await assert.rejects(renderConversion([[595, 842, [[35, 800, 0, 0, 12, "🫠", 0]]]], font), /missing a character/);
console.log("Conversion worker smoke passed");
