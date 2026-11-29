import { PDFArray, PDFDict, PDFName, PDFRawStream } from "./vendor/pdf-lib.mjs";

const key = PDFName.of;
const token = "(-?(?:[0-9]{1,6}(?:\\.[0-9]{1,6})?|\\.[0-9]{1,6}))";
const textPattern = new RegExp(String.raw`^\s*q\s+(?:(0\.15\s+0\.32\s+0\.77|0\.000\s+0\.000\s+0\.000)\s+rg\s+)?BT\s+/([A-Za-z0-9_-]{1,64})\s+${token}\s+Tf\s+${token}\s+${token}\s+Td\s+\(([A-Za-z0-9 .,!?_-]{1,120})\)\s+Tj\s+ET\s+Q\s*$`);
const imagePattern = new RegExp(String.raw`^\s*q\s+${token}\s+0\s+0\s+${token}\s+${token}\s+${token}\s+cm\s+/([A-Za-z0-9_-]{1,64})\s+Do\s+Q\s*$`);
const fonts = new Set(["Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique",
    "Times-Roman", "Times-Bold", "Times-Italic", "Times-BoldItalic", "Courier", "Courier-Bold", "Courier-Oblique", "Courier-BoldOblique"]);

function streams(page) {
    const stream = page.node.lookup(key("Contents"));
    return stream instanceof PDFArray ? stream.asArray().map(ref => page.doc.context.lookup(ref)) : [stream];
}

export function sharedContentStreams(document) {
    const seen = new Set(), shared = new Set();
    for (const page of document.getPages()) for (const stream of streams(page)) {
        if (!(stream instanceof PDFRawStream)) continue;
        if (seen.has(stream)) shared.add(stream);
        else seen.add(stream);
    }
    return shared;
}

function block(page, shared) {
    const parts = streams(page);
    const stream = parts[0];
    if (parts.length !== 1 || !(stream instanceof PDFRawStream) || shared.has(stream) ||
        stream.dict.keys().some(name => name !== key("Length")) || stream.getContentsSize() > 2048) return;
    const data = new TextDecoder().decode(stream.getContents());
    const context = page.doc.context;
    const resources = context.lookup(page.node.getInheritableAttribute(key("Resources")));
    const text = textPattern.exec(data);
    if (text) {
        const [, color, name, size, x, y, value] = text;
        const table = resources?.lookup(key("Font"));
        const font = table?.lookup(key(name));
        if (!(font instanceof PDFDict) || font.get(key("Subtype")) !== key("Type1") ||
            !fonts.has(font.get(key("BaseFont"))?.decodeText?.()) ||
            ["FontDescriptor", "ToUnicode", "Widths"].some(field => font.has(key(field))) || +size < 8 || +size > 144) return;
        const encoding = font.lookup(key("Encoding"));
        if (encoding && ![key("StandardEncoding"), key("WinAnsiEncoding")].includes(encoding)) return;
        return { name, size: +size, x: +x, y: +y, value, color };
    }
    const image = imagePattern.exec(data);
    if (image) {
        const [, width, height, x, y, name] = image;
        const object = resources?.lookup(key("XObject"))?.lookup(key(name));
        if (!(object instanceof PDFRawStream) || object.dict.get(key("Subtype")) !== key("Image") ||
            +width < 1 || +width > 14400 || +height < 1 || +height > 14400) return;
        return { name, width: +width, height: +height, x: +x, y: +y };
    }
}

export function inspectSimpleBlocks(document) {
    const shared = sharedContentStreams(document);
    return document.getPages().flatMap((page, index) => {
        const entry = block(page, shared);
        if (!entry) return [];
        const label = entry.value ? "Text · " + entry.value.slice(0, 40) : "Image · " + entry.name;
        return [{ id: 0, page: index + 1, label: `Page ${index + 1} · ${label}`, value: entry.value ? "text" : "image" }];
    });
}

export function applySimpleBlock(page, edit, shared, geometry, asset) {
    const entry = block(page, shared);
    if (!entry || edit.id !== 0) throw new Error("unsupported-content-edit");
    const [dx, dy, newText, color, imageMode] = edit.values;
    const x = entry.x + Number(dx), y = entry.y + Number(dy);
    const [left, bottom, w, h, , unit] = geometry;
    const right = left + w, top = bottom + h;
    if (unit !== 1 || !Number.isFinite(x) || !Number.isFinite(y) || x < left || y < bottom || x >= right || y >= top) {
        throw new Error("invalid-selection");
    }
    const xyz = `${x.toFixed(3)} ${y.toFixed(3)}`;
    let output;
    if (entry.value) {
        if (imageMode === "replace") throw new Error("invalid-selection");
        const value = newText || entry.value;
        if (!/^[A-Za-z0-9 .,!?_-]{1,120}$/.test(value) || x + value.length * entry.size > right ||
            y - entry.size / 3 < bottom || y + entry.size > top) throw new Error("invalid-selection");
        const chosen = color === "keep" ? entry.color : color === "blue" ? "0.15 0.32 0.77" : "0.000 0.000 0.000";
        output = `q ${chosen ? chosen + " rg " : ""}BT /${entry.name} ${entry.size.toFixed(3)} Tf ${xyz} Td (${value}) Tj ET Q\n`;
    } else {
        if (imageMode === "replace") {
            if (!asset) throw new Error("invalid-selection");
            const context = page.doc.context;
            const resources = context.lookup(page.node.getInheritableAttribute(key("Resources")));
            const owned = resources.clone(context);
            const objects = resources.lookup(key("XObject"), PDFDict).clone(context);
            let index = 1;
            while (objects.has(key("ToolkitImage" + index))) index++;
            entry.name = "ToolkitImage" + index;
            objects.set(key(entry.name), asset.ref);
            owned.set(key("XObject"), objects);
            page.node.set(key("Resources"), owned);
            const scale = Math.min(entry.width / asset.width, entry.height / asset.height);
            entry.width = asset.width * scale;
            entry.height = asset.height * scale;
        }
        if (newText || color !== "keep" || x + entry.width > right || y + entry.height > top) throw new Error("invalid-selection");
        output = `q ${entry.width.toFixed(3)} 0 0 ${entry.height.toFixed(3)} ${xyz} cm /${entry.name} Do Q\n`;
    }
    const context = page.doc.context;
    page.node.set(key("Contents"), context.register(context.stream(new TextEncoder().encode(output))));
}
