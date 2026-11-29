import { adoptWorkspacePdf, downloadBytes, scanWorkspaceInput, showPdfPreview } from "./browser-workflow.mjs";
import { getRenderer, openPdf, requestPdfThumbnail } from "./pdf-preview.mjs";
import { inspectImageBytes } from "./image-metadata.mjs";
import { PDFDocument } from "./vendor/pdf-lib.mjs";
import * as pdf from "./vendor/pdf-lib.mjs";
import "./vendor/fontkit.js";

const OCR = new URL("./vendor/ocr/", import.meta.url);
const edge = 1800;
const maxInput = 20 * 1024 * 1024;
const maxOutput = 36 * 1024 * 1024;
let active;
let input;
let staged;
let draft;

function cancel() {
    active?.abort();
    active = undefined;
}

function start() {
    cancel();
    active = new AbortController();
    return active;
}

function failure(error) {
    if (error?.name === "PasswordException") return "Unlock this PDF before scanning.";
    if (error?.name === "InvalidPDFException") return "Could not open this PDF.";
    return error instanceof Error && error.message.length < 180 ? error.message : "Could not finish this scan.";
}

async function localJob(work, done, fail) {
    const controller = start();
    try {
        const result = await work(controller.signal);
        if (active === controller) done(result);
    } catch (error) {
        if (active === controller) fail(failure(error));
    } finally {
        if (active === controller) active = undefined;
    }
}

export function cancelScan() { cancel(); draft = undefined; }
export function clearScanOutput() { staged = draft = undefined; }
export function closeScan() { cancelScan(); input = staged = undefined; }

async function useReader(file, signal, work) {
    const loading = await openPdf(await getRenderer(), file);
    const close = () => loading.destroy().catch(() => {});
    signal.addEventListener("abort", close, { once: true });
    try {
        if (signal.aborted) return undefined;
        return await work(await loading.promise);
    } finally {
        signal.removeEventListener("abort", close);
        await close();
    }
}

export function openScans(workspace, opened, fail, canceled) {
    const handle = files => localJob(async signal => {
        if (!files.length) return null;
        if (files.length > 12 || files.reduce((sum, f) => sum + f.size, 0) > maxInput) {
            throw new Error("Choose up to 12 files totaling 20 MiB.");
        }
        const name = files[0].name + (files.length > 1 ? " and " + (files.length - 1) + " more" : "");
        const header = new TextDecoder().decode(await files[0].slice(0, 1024).arrayBuffer());
        const isPdf = files.length === 1 && header.includes("%PDF-");
        const count = isPdf ? await useReader(files[0], signal, pdf => pdf.numPages) : files.length;
        if (!isPdf) for (const file of files) inspectImageBytes(new Uint8Array(await file.arrayBuffer()));
        if (!count || signal.aborted) return null;
        input = { files, isPdf };
        return { name, count, isPdf };
    }, result => result ? opened(result.name, result.count, result.isPdf) : canceled(), fail);
    if (workspace) { handle([scanWorkspaceInput()].filter(Boolean)); return; }
    const controller = start();
    const picker = document.createElement("input");
    picker.type = "file";
    picker.accept = "application/pdf,image/jpeg,image/png,.pdf,.jpg,.jpeg,.png";
    picker.multiple = true;
    picker.hidden = true;
    controller.signal.addEventListener("abort", () => picker.remove(), { once: true });
    picker.addEventListener("cancel", () => {
        if (active !== controller) return;
        cancel();
        canceled();
    }, { once: true });
    picker.addEventListener("change", () => {
        if (active !== controller) return;
        const files = Array.from(picker.files);
        picker.remove();
        handle(files);
    }, { once: true });
    try { document.body.append(picker); picker.click(); }
    catch { cancel(); fail("Could not open the file picker."); }
}

function canvasFor(width, height, max, upscale = false) {
    const canvas = document.createElement("canvas");
    const scale = upscale ? max / Math.max(width, height) : Math.min(1, max / Math.max(width, height));
    canvas.width = Math.max(1, Math.round(width * scale));
    canvas.height = Math.max(1, Math.round(height * scale));
    return canvas;
}

async function imageCanvas(raw, number, signal) {
    if (!raw.isPdf) {
        const image = await createImageBitmap(raw.files[number - 1], { imageOrientation: "from-image" });
        try {
            const canvas = canvasFor(image.width, image.height, edge);
            const context = canvas.getContext("2d", { alpha: false });
            context.fillStyle = "white";
            context.fillRect(0, 0, canvas.width, canvas.height);
            context.drawImage(image, 0, 0, canvas.width, canvas.height);
            return canvas;
        } finally { image.close(); }
    }
    return useReader(raw.files[0], signal, async doc => {
        const page = await doc.getPage(number);
        const viewport = page.getViewport({ scale: 1 });
        const canvas = canvasFor(viewport.width, viewport.height, edge, true);
        const transform = [canvas.width / viewport.width, 0, 0, canvas.height / viewport.height, 0, 0];
        const task = page.render({ canvasContext: canvas.getContext("2d", { alpha: false }),
            viewport, transform, background: "#ffffff" });
        const cancelRender = () => task.cancel();
        signal.addEventListener("abort", cancelRender, { once: true });
        try {
            await task.promise;
            return canvas;
        } catch (error) {
            canvas.width = canvas.height = 1;
            throw error;
        } finally {
            signal.removeEventListener("abort", cancelRender);
            page.cleanup();
        }
    });
}

function encode64(bytes) {
    const chunks = [];
    for (let i = 0; i < bytes.length; i += 16384) chunks.push(String.fromCharCode(...bytes.subarray(i, i + 16384)));
    return btoa(chunks.join(""));
}

function decode64(value) {
    const chars = atob(value);
    const bytes = new Uint8Array(chars.length);
    for (let i = 0; i < chars.length; i++) bytes[i] = chars.charCodeAt(i);
    return bytes;
}

export function readScan(number, done, fail) {
    localJob(async signal => {
        if (!input) throw new Error("Choose a PDF or images.");
        const canvas = await imageCanvas(input, number, signal);
        const { width, height } = canvas;
        try {
            const { data } = canvas.getContext("2d").getImageData(0, 0, width, height);
            const rgb = new Uint8Array(width * height * 3);
            for (let src = 0, dst = 0; src < data.length; src += 4) {
                rgb[dst++] = data[src]; rgb[dst++] = data[src + 1]; rgb[dst++] = data[src + 2];
            }
            return [width, height, encode64(rgb)];
        } finally { canvas.width = canvas.height = 1; }
    }, result => done(...result), fail);
}

function fromRgb(width, height, data) {
    const canvas = canvasFor(width, height, edge);
    const bytes = decode64(data);
    const context = canvas.getContext("2d", { alpha: false });
    const image = context.createImageData(width, height);
    for (let src = 0, dst = 0; src < bytes.length; src += 3, dst += 4) {
        image.data[dst] = bytes[src]; image.data[dst + 1] = bytes[src + 1]; image.data[dst + 2] = bytes[src + 2];
        image.data[dst + 3] = 255;
    }
    context.putImageData(image, 0, 0);
    return canvas;
}

export function encodeScan(width, height, data, thumbnail, done, fail) {
    localJob(async () => {
        const original = fromRgb(width, height, data);
        const canvas = thumbnail ? canvasFor(width, height, 650) : original;
        try {
            if (thumbnail) canvas.getContext("2d").drawImage(original, 0, 0, canvas.width, canvas.height);
            return canvas.toDataURL("image/png").split(",")[1];
        } finally { original.width = original.height = canvas.width = canvas.height = 1; }
    }, done, fail);
}

export function scanHasText(number, done, fail) {
    localJob(signal => useReader(input.files[0], signal, async doc => {
        const page = await doc.getPage(number);
        const reader = page.streamTextContent().getReader();
        try {
            while (!signal.aborted) {
                const chunk = await reader.read();
                if (chunk.done) return false;
                if (chunk.value.items.some(item => typeof item.str === "string" && /[\p{L}\p{N}]/u.test(item.str))) return true;
            }
            return false;
        } finally {
            await reader.cancel().catch(() => {});
            reader.releaseLock();
            page.cleanup();
        }
    }), done, fail);
}

export function recognizeScan(width, height, data, language, done, fail) {
    localJob(async signal => {
        if (!["eng", "spa"].includes(language)) throw new Error("This OCR language is unavailable.");
        const { default: Tesseract } = await import(new URL("tesseract.esm.min.js", OCR));
        const { createWorker, OEM, PSM } = Tesseract;
        const canvas = fromRgb(width, height, data);
        let worker;
        let rejectEngine;
        const engineError = new Promise((_, reject) => { rejectEngine = reject; });
        const stop = () => {
            worker?.terminate().catch(() => {});
            rejectEngine(new DOMException("Canceled", "AbortError"));
        };
        const opening = createWorker(language, OEM.LSTM_ONLY, {
            workerPath: new URL("worker.min.js", OCR).href,
            corePath: new URL("tesseract-core-lstm.wasm.js", OCR).href,
            langPath: OCR.href.replace(/\/$/, ""),
            workerBlobURL: false, cacheMethod: "none",
            errorHandler: () => rejectEngine(new Error("The local OCR model could not load. Reopen the site while online to cache its files.")),
        }).then(value => {
            if (signal.aborted) { value.terminate().catch(() => {}); throw new DOMException("Canceled", "AbortError"); }
            return value;
        });
        signal.addEventListener("abort", stop, { once: true });
        try {
            worker = await Promise.race([opening, engineError]);
            await Promise.race([worker.setParameters({ tessedit_pageseg_mode: PSM.AUTO }), engineError]);
            const result = (await Promise.race([worker.recognize(canvas, {}, { text: true, blocks: true }), engineError])).data;
            const words = (result.blocks ?? []).flatMap(block => block.paragraphs).flatMap(p => p.lines).flatMap(line => line.words);
            const lines = words.slice(0, 10000).map(word => {
                const { x0, y0, x1, y1 } = word.bbox;
                const clamp = n => Math.min(1, Math.max(0, n));
                return [clamp(x0 / width), clamp(y0 / height), clamp(x1 / width), clamp(y1 / height),
                    word.text.replace(/[\u001e\u001f]/g, " ")].join("\u001f");
            });
            return [result.text ?? "", lines.join("\u001e"), Math.round(result.confidence ?? -1)];
        } finally {
            signal.removeEventListener("abort", stop);
            await worker?.terminate().catch(() => {});
            canvas.width = canvas.height = 1;
        }
    }, result => done(...result), fail);
}

export function startScanPdf(preserve, done, fail) {
    localJob(async signal => {
        const document = preserve ? await PDFDocument.load(await input.files[0].arrayBuffer()) : await PDFDocument.create();
        const response = await fetch(new URL("./vendor/NotoSans-Regular.ttf", import.meta.url), { signal });
        if (!response.ok) throw new Error("Could not load the embedded PDF font.");
        document.registerFontkit(globalThis.fontkit);
        const font = await document.embedFont(await response.arrayBuffer(), { subset: true });
        if (!signal.aborted) draft = { document, font, glyphs: new Set(font.getCharacterSet()), preserve };
    }, done, fail);
}

export function appendScanPage(number, width, height, encoded, packed, done, fail) {
    localJob(async signal => {
        const { document, font, glyphs, preserve } = draft;
        const page = preserve ? document.getPage(number - 1) : document.addPage([width, height]);
        if (encoded) {
            const png = await document.embedPng(decode64(encoded));
            page.drawImage(png, { x: 0, y: 0, width, height });
        }
        const box = page.getCropBox();
        const angle = ((page.getRotation().angle % 360) + 360) % 360;
        const swap = angle === 90 || angle === 270;
        const radians = angle * Math.PI / 180;
        const words = JSON.parse(packed);
        const fontKey = words.length ? page.node.newFontDictionary(font.name, font.ref) : null;
        for (const [left, top, right, bottom, word] of words) {
            if (signal.aborted) return;
            const u = left;
            const v = top + (bottom - top) * .82;
            const [x, y] = angle === 90 ? [box.x + v * box.width, box.y + u * box.height]
                : angle === 180 ? [box.x + (1 - u) * box.width, box.y + v * box.height]
                : angle === 270 ? [box.x + (1 - v) * box.width, box.y + (1 - u) * box.height]
                : [box.x + u * box.width, box.y + (1 - v) * box.height];
            const text = word.replace(/[\u0000-\u001f\u007f]/g, "").trim();
            if ([...text].some(char => !glyphs.has(char.codePointAt(0)))) continue;
            const size = Math.min(144, Math.max(.5, (bottom - top) * (swap ? box.width : box.height)));
            const textWidth = font.widthOfTextAtSize(text, size);
            if (textWidth <= 0) continue;
            const ratio = Math.min(5, Math.max(.05, (right - left) * (swap ? box.height : box.width) / textWidth));
            page.pushOperators(pdf.pushGraphicsState(), pdf.beginText(), pdf.setFontAndSize(fontKey, size),
                pdf.setTextRenderingMode(pdf.TextRenderingMode.Invisible),
                pdf.setTextMatrix(Math.cos(radians) * ratio, Math.sin(radians) * ratio, -Math.sin(radians), Math.cos(radians), x, y),
                pdf.showText(font.encodeText(text)), pdf.endText(), pdf.popGraphicsState());
        }
    }, done, fail);
}

export function finishScanPdf(done, fail) {
    localJob(async signal => {
        const document = draft.document;
        const bytes = await document.save();
        if (bytes.byteLength > maxOutput) throw new Error("The result exceeds 36 MiB. Select fewer pages.");
        if (!(await PDFDocument.load(bytes)).getPageCount()) throw new Error("The PDF contains no pages.");
        if (!signal.aborted) staged = bytes;
        draft = undefined;
    }, done, fail);
}

export function stageScanText(value) { staged = new TextEncoder().encode(value); }
export function saveScan(name, mime) {
    if (!staged) return false;
    try { downloadBytes(staged, name, mime); return true; }
    catch { return false; }
}
export function thumbnailScan(id, done) { requestPdfThumbnail(id, staged, done); }
export function previewScan(name) { if (staged) showPdfPreview(staged, name); }
export function useScan(name, done, fail) { adoptWorkspacePdf(staged, name, done, fail); }
