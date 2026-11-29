import { EncryptedPDFError, PDFDocument, degrees, rgb } from "./vendor/pdf-lib.mjs";
import "./vendor/fontkit.js";

const maxBytes = 20 * 1024 * 1024;
const maxPages = 2000;

self.onmessage = async ({ data }) => {
    try {
        const { input, spans, style } = data;
        if (!(input instanceof ArrayBuffer) || !input.byteLength) throw new Error("unreadable-input");
        if (input.byteLength > maxBytes) throw new Error("limit-exceeded");
        if (!style || typeof style.text !== "string" || !style.text.trim() || style.text.length > 120 ||
            !["Top", "Center", "Bottom"].includes(style.position) ||
            !integerIn(style.size, 8, 144) || !integerIn(style.opacity, 10, 100) ||
            !integerIn(style.angle, -180, 180)) throw new Error("invalid-selection");

        let document;
        try {
            document = await PDFDocument.load(input, { updateMetadata: false });
        } catch (error) {
            throw new Error(error instanceof EncryptedPDFError ? "protected-input" : "unreadable-input");
        }
        const pages = document.getPages();
        if (pages.length < 1 || pages.length > maxPages) throw new Error("limit-exceeded");
        const selected = selectedPages(spans, pages.length);
        const response = await fetch(new URL("./vendor/NotoSans-Regular.ttf", import.meta.url));
        if (!response.ok) throw new Error("processing-failed");
        document.registerFontkit(self.fontkit);
        const font = await document.embedFont(await response.arrayBuffer(), { subset: true });
        const glyphs = new Set(font.getCharacterSet());
        if ([...style.text].some(char => !allowedCodepoint(char.codePointAt(0)) || !glyphs.has(char.codePointAt(0)))) {
            throw new Error("watermark-glyph");
        }
        const width = font.widthOfTextAtSize(style.text, style.size);
        const ascent = font.heightAtSize(style.size, { descender: false });
        const descent = ascent - font.heightAtSize(style.size);
        for (const index of selected) {
            const page = pages[index];
            const box = page.getCropBox();
            const orientation = (page.getRotation().angle % 360 + 360) % 360;
            const { x, y } = textBaseline(box, orientation, width, ascent, descent, style);
            page.drawText(style.text, {
                x, y, size: style.size, font, rotate: degrees(style.angle + orientation),
                opacity: style.opacity / 100, color: rgb(0.5, 0.5, 0.5),
            });
        }
        const result = await document.save({ addDefaultPage: false });
        if (result.byteLength > 40 * 1024 * 1024) throw new Error("limit-exceeded");
        self.postMessage({ files: [{ name: "watermarked.pdf", bytes: result.buffer }] }, [result.buffer]);
    } catch (error) {
        const known = ["unreadable-input", "protected-input", "invalid-selection", "limit-exceeded", "watermark-glyph", "watermark-fit"];
        self.postMessage({ error: known.includes(error?.message) ? error.message : "processing-failed" });
    } finally {
        self.close();
    }
};

function integerIn(value, min, max) {
    return Number.isInteger(value) && value >= min && value <= max;
}

function allowedCodepoint(value) {
    return integerIn(value, 0x20, 0x7e) || integerIn(value, 0xa0, 0x24f) && value !== 0xad ||
        integerIn(value, 0x370, 0x52f) || integerIn(value, 0x1e00, 0x1fff) ||
        integerIn(value, 0x2010, 0x2027);
}

function selectedPages(spans, count) {
    if (!Array.isArray(spans) || !spans.length || spans.length > count) throw new Error("invalid-selection");
    const selected = new Set();
    for (const { first, last } of spans) {
        if (!integerIn(first, 1, count) || !integerIn(last, first, count)) throw new Error("invalid-selection");
        for (let page = first; page <= last; page++) {
            if (selected.has(page - 1)) throw new Error("invalid-selection");
            selected.add(page - 1);
        }
    }
    return selected;
}

function textBaseline(box, rotation, textWidth, ascent, descent, style) {
    const width = rotation % 180 === 0 ? box.width : box.height;
    const height = rotation % 180 === 0 ? box.height : box.width;
    const angle = style.angle * Math.PI / 180;
    const cos = Math.cos(angle);
    const sin = Math.sin(angle);
    const textHeight = ascent - descent;
    const boundWidth = Math.abs(cos) * textWidth + Math.abs(sin) * textHeight;
    const boundHeight = Math.abs(sin) * textWidth + Math.abs(cos) * textHeight;
    const inset = Math.min(16, Math.min(width, height) * 0.05);
    if (!(boundWidth + inset * 2 <= width && boundHeight + inset * 2 <= height)) throw new Error("watermark-fit");
    const center = style.position === "Top" ? height - inset - boundHeight / 2
        : style.position === "Bottom" ? inset + boundHeight / 2 : height / 2;
    const middle = (ascent + descent) / 2;
    const x = width / 2 - cos * textWidth / 2 + sin * middle;
    const y = center - sin * textWidth / 2 - cos * middle;
    if (rotation === 90) return { x: box.x + box.width - y, y: box.y + x };
    if (rotation === 180) return { x: box.x + box.width - x, y: box.y + box.height - y };
    if (rotation === 270) return { x: box.x + y, y: box.y + box.height - x };
    return { x: box.x + x, y: box.y + y };
}
