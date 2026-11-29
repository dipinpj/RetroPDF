import { EncryptedPDFError, PDFArray, PDFDocument, PDFHexString, PDFName, degrees, rgb } from "./vendor/pdf-lib.mjs";
import { inspectImageBytes } from "./image-metadata.mjs";
import "./vendor/fontkit.js";
import { applyContent, inspectContent } from "./content-editor.mjs";

const key = PDFName.of;
const cap = 20 * 1024 * 1024;
const failures = ["invalid-selection", "limit-exceeded", "watermark-fit", "watermark-glyph", "protected-input", "unreadable-input", "unsupported-content-edit"];

export async function stampPdfDocument(input, image, getPlan, inventory = false) {
    if (!input?.byteLength || input.byteLength + (image?.byteLength ?? 0) > cap) throw new Error("limit-exceeded");
    let document;
    try {
        document = await PDFDocument.load(input, { updateMetadata: false });
    } catch (error) {
        throw new Error(error instanceof EncryptedPDFError ? "protected-input" : "unreadable-input");
    }
    const pages = document.getPages();
    if (pages.length < 1 || pages.length > 2000) throw new Error("limit-exceeded");
    if (inventory) return inspectContent(document);
    const geometry = pages.map(page => {
        const box = page.getCropBox(), media = page.getMediaBox();
        const x = Math.max(box.x, media.x), y = Math.max(box.y, media.y);
        const w = Math.min(box.x + box.width, media.x + media.width) - x;
        const h = Math.min(box.y + box.height, media.y + media.height) - y;
        const r = ((page.getRotation().angle % 360) + 360) % 360;
        const unit = page.node.lookup(key("UserUnit"))?.asNumber?.() ?? 1;
        return [x, y, w, h, r, unit];
    });
    const plan = JSON.parse(await getPlan(geometry.map(item => item.join(",")).join("\n")));
    if (!plan) throw new Error("invalid-selection");
    const asset = image ? await embedImage(document, image) : undefined;
    if (plan.content) await applyContent(document, plan.content, geometry, asset, loadFont, userPoint);
    const font = plan.texts.length ? await loadFont(document) : undefined;
    const glyphs = font ? new Set(font.getCharacterSet()) : null;
    const { size, opacity, position, scale, barcode } = plan;
    for (const [index, groups] of plan.texts) {
        const page = pages[index], box = geometry[index];
        const h = font.heightAtSize(size);
        const ascent = font.heightAtSize(size, { descender: false });
        const descent = ascent - h;
        for (const [placement, lines] of groups) {
            const step = h * 1.18;
            lines.forEach((text, line) => {
                if ([...text].some(c => !glyphs.has(c.codePointAt(0)))) throw new Error("watermark-glyph");
                const w = font.widthOfTextAtSize(text, size);
                const [x, y] = boxAnchor(box, w, step * lines.length, placement);
                const [left, bottom] = userPoint(box, x, y + step * (lines.length - line - 1) - descent);
                page.drawText(text, { x: left, y: bottom, size, font, rotate: degrees(box[4]),
                    opacity, color: rgb(.15, .15, .15) });
            });
        }
    }
    for (const index of plan.overlays) {
        const page = pages[index], box = geometry[index];
        const [visibleW, visibleH] = visibleSize(box);
        const unit = .9;
        const width = barcode ? barcode[0] * unit : Math.min(visibleW * scale / 100, visibleH * .8 * asset.width / asset.height);
        const height = barcode ? 36 : width * asset.height / asset.width;
        const [x, y] = boxAnchor(box, width, height, position);
        const [left, bottom] = userPoint(box, x, y);
        const rotate = degrees(box[4]);
        if (barcode) {
            page.drawRectangle({ x: left, y: bottom, width, height, rotate, color: rgb(1, 1, 1), borderWidth: 0 });
            for (const [start, w] of barcode[1]) {
                const [barX, barY] = userPoint(box, x + start * unit, y + height * .1);
                page.drawRectangle({ x: barX, y: barY, width: w * unit, height: height * .8, rotate,
                    color: rgb(0, 0, 0), borderWidth: 0 });
            }
        } else {
            page.drawImage(asset, { x: left, y: bottom, width, height, opacity, rotate });
        }
    }
    for (const mark of plan.marks) addAnnotation(document, pages[mark.page], mark);
    const result = await document.save({ addDefaultPage: false, updateFieldAppearances: false });
    if (result.byteLength > 40 * 1024 * 1024) throw new Error("limit-exceeded");
    const reopened = await PDFDocument.load(result, { updateMetadata: false });
    if (reopened.getPageCount() !== pages.length) throw new Error("processing-failed");
    return result;
}

async function embedImage(document, image) {
    if (image.byteLength > 8 * 1024 * 1024) throw new Error("limit-exceeded");
    const metadata = inspectImageBytes(new Uint8Array(image));
    if (metadata.width * metadata.height > 12_000_000) throw new Error("limit-exceeded");
    return metadata.type === "image/png" ? document.embedPng(image) : document.embedJpg(image);
}

async function loadFont(document) {
    const response = await fetch(new URL("./vendor/NotoSans-Regular.ttf", import.meta.url));
    if (!response.ok) throw new Error("processing-failed");
    document.registerFontkit(self.fontkit);
    return document.embedFont(await response.arrayBuffer(), { subset: true });
}

function visibleSize([, , w, h, r]) {
    return r % 180 === 0 ? [w, h] : [h, w];
}

function boxAnchor(box, w, h, position) {
    const [width, height] = visibleSize(box);
    const margin = Math.min(16, Math.min(width, height) * .05);
    if (w + 2 * margin > width || h + 2 * margin > height) throw new Error("watermark-fit");
    return [(width - w) / 2, position === "Top" ? height - margin - h : position === "Bottom" ? margin : (height - h) / 2];
}

function userPoint([left, bottom, w, h, r], x, y) {
    if (r === 90) return [left + w - y, bottom + x];
    if (r === 180) return [left + w - x, bottom + h - y];
    if (r === 270) return [left + y, bottom + h - x];
    return [left + x, bottom + y];
}

function addAnnotation(document, page, mark) {
    const context = document.context;
    const normal = context.flateStream(new TextEncoder().encode(mark.appearance), {
        Type: "XObject", Subtype: "Form", FormType: 1, BBox: mark.rect,
        Resources: { ExtGState: { Translucent: { Type: "ExtGState", ca: .35, BM: "Multiply" } } },
    });
    const dictionary = {
        Type: "Annot", Subtype: mark.type, F: 4, P: page.ref,
        Rect: mark.rect, C: mark.color, AP: { N: context.register(normal) },
    };
    if (["Highlight", "Underline", "StrikeOut"].includes(mark.type)) dictionary.QuadPoints = mark.quads;
    if (mark.type === "Highlight") dictionary.CA = .35;
    if (mark.type === "Ink") dictionary.InkList = [mark.ink];
    if (mark.type === "Text") {
        dictionary.Contents = PDFHexString.fromText(mark.text);
        if (mark.author) dictionary.T = PDFHexString.fromText(mark.author);
        dictionary.Name = "Comment";
    }
    const existing = page.node.lookupMaybe(key("Annots"), PDFArray);
    const owned = existing ? existing.clone(context) : context.obj([]);
    owned.push(context.register(context.obj(dictionary)));
    page.node.set(key("Annots"), owned);
}

if (typeof self !== "undefined") self.onmessage = async ({ data: { input, image, inventory } }) => {
    try {
        if (inventory) {
            self.postMessage({ inventory: await stampPdfDocument(input, undefined, undefined, true) });
            return;
        }
        const bytes = await stampPdfDocument(input, image, geometry => new Promise(resolve => {
            self.onmessage = ({ data }) => resolve(data.plan);
            self.postMessage({ geometry });
        }));
        const file = bytes.slice().buffer;
        self.postMessage({ files: [{ name: "stamped.pdf", bytes: file }] }, [file]);
    } catch (error) {
        self.postMessage({ error: failures.includes(error.message) ? error.message : "processing-failed" });
    } finally {
        self.close();
    }
};
