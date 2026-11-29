import {
    EncryptedPDFError, PDFDocument, PDFName, PDFNumber, PDFArray, PDFDict,
    pushGraphicsState, popGraphicsState, concatTransformationMatrix, rectangle, clip, endPath, drawObject,
} from "./vendor/pdf-lib.mjs";

const maxInput = 20 * 1024 * 1024;
const maxOutput = 40 * 1024 * 1024;
const key = PDFName.of;

function fail(code) {
    throw Object.assign(new Error(code), { code });
}

export async function applyPageLayout(input, plan) {
    if (!input.byteLength || input.byteLength > maxInput) fail("limit-exceeded");
    let source;
    try {
        source = await PDFDocument.load(input, { updateMetadata: false });
    } catch (error) {
        fail(error instanceof EncryptedPDFError ? "protected-input" : "unreadable-input");
    }
    const pages = source.getPages();
    if (!pages.length || pages.length > 2000) fail("limit-exceeded");
    if (source.catalog.has(key("AcroForm")) || source.catalog.has(key("Perms")) || pages.some(page => {
        const annotations = page.node.lookupMaybe(key("Annots"), PDFArray);
        for (let i = 0; i < (annotations?.size() ?? 0); i++) {
            if (annotations.lookupMaybe(i, PDFDict)?.get(key("Subtype")) === key("Widget")) return true;
        }
        return false;
    })) fail("interactive-layout");
    const boxes = pages.map(page => {
        const crop = page.getCropBox();
        const media = page.getMediaBox();
        const x = Math.max(crop.x, media.x);
        const y = Math.max(crop.y, media.y);
        const width = Math.min(crop.x + crop.width, media.x + media.width) - x;
        const height = Math.min(crop.y + crop.height, media.y + media.height) - y;
        const rotation = ((page.getRotation().angle % 360) + 360) % 360;
        const userUnit = page.node.lookupMaybe(key("UserUnit"), PDFNumber)?.asNumber() ?? 1;
        if (userUnit !== 1 || ![x, y, width, height].every(Number.isFinite) ||
            width < 1 || width > 14400 || height < 1 || height > 14400 || rotation % 90 !== 0) fail("unsupported-layout");
        return [x, y, width, height, rotation];
    });
    const response = JSON.parse(await plan(boxes.map(box => box.join(",")).join("\n")));
    if (!response?.length || response.length > 2000 || response.some(([w, h]) =>
        !Number.isFinite(w) || !Number.isFinite(h) || w <= 0 || h <= 0 || w > 14400 || h > 14400)) fail("invalid-layout");

    const cropOnly = response.some(sheet => sheet.slice(2).some(placement => placement.length === 5));
    let output = source;
    if (cropOnly) {
        for (const [, , ...placements] of response) {
            for (const [index, x, y, w, h, ...matrix] of placements) {
                if (!matrix.length) pages[index].setCropBox(x, y, w, h);
            }
        }
    } else {
        output = await PDFDocument.create({ updateMetadata: false });
        const forms = new Map();
        for (const [w, h, ...placements] of response) {
            const sheet = output.addPage([w, h]);
            for (const [index, x, y, width, height, ...matrix] of placements) {
                const original = pages[index];
                if (!original.node.Contents()) continue;
                if (!forms.has(index)) {
                    const [left, bottom, fw, fh] = boxes[index];
                    forms.set(index, await output.embedPage(original,
                        { left, bottom, right: left + fw, top: bottom + fh }, [1, 0, 0, 1, 0, 0]));
                }
                const object = sheet.node.newXObject("Layout", forms.get(index).ref);
                sheet.pushOperators(pushGraphicsState(), rectangle(x, y, width, height), clip(), endPath(),
                    concatTransformationMatrix(...matrix), drawObject(object), popGraphicsState());
            }
        }
    }
    const bytes = await output.save();
    if (bytes.byteLength > maxOutput || output.getPageCount() !== response.length) fail("limit-exceeded");
    return bytes;
}
