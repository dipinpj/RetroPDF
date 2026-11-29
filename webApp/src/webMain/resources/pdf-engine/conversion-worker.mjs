import { unzipSync } from "./vendor/fflate.mjs";
import { PDFDocument, rgb } from "./vendor/pdf-lib.mjs";
import "./vendor/fontkit.js";

const mib = 1024 * 1024;
const decoder = new TextDecoder("utf-8", { fatal: true });

export function readConversion(bytes, archive) {
    if (bytes.length > 8 * mib) throw new Error("Choose a document of 8 MiB or less.");
    if (!archive) return decoder.decode(bytes);
    const sizes = new Map();
    let expandedSize = 0;
    const entries = unzipSync(bytes, { filter({ name, originalSize, compression, size }) {
        const path = name.replace(/\/$/, "");
        const textual = !name.endsWith("/") && (path === "mimetype" || /\.(xml|rels|html?|xhtml|opf)$/i.test(path));
        if (!path || path.length > 240 || /[\\:\u0000-\u001f\u007f]/.test(path) ||
            path.split("/").some(part => !part || part === "." || part === "..") ||
            sizes.has(path) || sizes.size >= 256 || ![0, 8].includes(compression) ||
            (compression === 0 && size !== originalSize)) {
            throw new Error("The archive contains invalid, duplicate, or unsupported entries.");
        }
        sizes.set(path, originalSize);
        expandedSize += originalSize;
        if (expandedSize > 12 * mib || (textual && originalSize > 2 * mib)) {
            throw new Error("Choose a smaller archive. Its expanded size exceeds the limit.");
        }
        return textual;
    } });
    return Object.entries(entries).map(([name, data]) => {
        if (data.length !== sizes.get(name)) throw new Error("The archive contains an invalid entry.");
        const value = decoder.decode(data);
        if (/[\u001e\u001f]/.test(value)) throw new Error("A document part contains invalid control characters.");
        return name + "\u001f" + value;
    }).join("\u001e");
}

export async function renderConversion(pages, fontBytes) {
    const document = await PDFDocument.create();
    document.registerFontkit(globalThis.fontkit);
    const font = await document.embedFont(fontBytes, { subset: true });
    const borderColor = rgb(0, 0, 0);
    const glyphs = new Set(font.getCharacterSet());
    for (const [width, height, marks] of pages) {
        const page = document.addPage([width, height]);
        for (const [x, y, w, h, size, text, shape] of marks) {
            if (shape === 1) page.drawRectangle({ x, y, width: w, height: h, borderWidth: 0.7, borderColor });
            else if (shape === 2) page.drawEllipse({ x: x + w / 2, y: y + h / 2, xScale: w / 2, yScale: h / 2, borderWidth: 0.7, borderColor });
            else {
                if ([...text].some(character => !glyphs.has(character.codePointAt(0)))) {
                    throw new Error("The embedded font is missing a character in this document.");
                }
                page.drawText(text, { x, y, font, size });
            }
        }
    }
    const bytes = await document.save();
    if (bytes.length > 40 * mib) throw new Error("The PDF exceeds 40 MiB.");
    if ((await PDFDocument.load(bytes)).getPageCount() !== pages.length) throw new Error("The generated PDF could not be verified.");
    return bytes;
}

if (typeof WorkerGlobalScope !== "undefined" && self instanceof WorkerGlobalScope) {
    self.onmessage = async ({ data }) => {
        try {
            if (data.file) {
                const value = readConversion(new Uint8Array(await data.file.arrayBuffer()), data.archive);
                self.postMessage({ value });
            } else {
                const response = await fetch(new URL("./vendor/NotoSans-Regular.ttf", import.meta.url));
                if (!response.ok) throw new Error("Could not open the bundled font.");
                const bytes = await renderConversion(JSON.parse(data.plan), await response.arrayBuffer());
                self.postMessage({ bytes }, [bytes.buffer]);
            }
        } catch (error) {
            const message = error instanceof TypeError ? "The document contains text that is not valid UTF-8." : error.message;
            self.postMessage({ error: typeof message === "string" && message.length <= 160 ? message : "Could not convert this document." });
        }
    };
}
