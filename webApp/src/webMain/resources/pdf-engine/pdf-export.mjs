import { downloadBytes, pdfExportInput } from "./browser-workflow.mjs";
import { getRenderer, openPdf } from "./pdf-preview.mjs";
import { zipSync } from "./vendor/fflate.mjs";

const limit = 32 * 1024 * 1024;
let running;
let staged;
let parts;

export function supportsWebp() {
    return document.createElement("canvas").toDataURL("image/webp").startsWith("data:image/webp");
}

export function cancelExport() {
    running?.abort();
    running = undefined;
    parts = undefined;
}

function field(value) { return value.replace(/[\u001e\u001f]/g, " "); }
function dataUrl(blob) {
    return new Promise((resolve, reject) => {
        const reader = new FileReader();
        reader.onerror = () => reject(reader.error);
        reader.onload = () => resolve(String(reader.result).split(",")[1]);
        reader.readAsDataURL(blob);
    });
}

export async function collectExport(selection, dpi, quality, raster, mime, table, item, done, fail) {
    cancelExport();
    const controller = new AbortController();
    running = controller;
    const { signal } = controller;
    let load;
    let total = 0;
    let characters = 0;
    try {
        load = await openPdf(await getRenderer(), pdfExportInput());
        await load.promise;
        for (const number of selection.split(",").map(Number)) {
            if (signal.aborted) return;
            const pdf = await load.promise;
            const page = await pdf.getPage(number);
            const viewport = page.getViewport({ scale: 1 });
            try {
                if (raster) {
                    const view = page.getViewport({ scale: dpi / 72 });
                    if (view.width < 1 || view.height < 1 || view.width > 4096 || view.height > 4096 ||
                        view.width * view.height > 12_000_000) throw new Error("This page is too large at the selected DPI. Choose a lower resolution.");
                    const canvas = document.createElement("canvas");
                    canvas.width = Math.round(view.width);
                    canvas.height = Math.round(view.height);
                    let task;
                    const stop = () => task?.cancel();
                    signal.addEventListener("abort", stop, { once: true });
                    try {
                        const canvasContext = canvas.getContext("2d", { alpha: false });
                        const transform = [canvas.width / view.width, 0, 0, canvas.height / view.height, 0, 0];
                        task = page.render({ canvasContext, viewport: view, transform, background: "#ffffff" });
                        await task.promise;
                        if (signal.aborted) return;
                        let blob;
                        if (mime === "image/tiff") {
                            const count = canvas.width * canvas.height * 3;
                            if (total + count + 192 > limit) throw new Error("TIFF exceeds 32 MiB. Select fewer pages or lower the DPI.");
                            const { data } = canvasContext.getImageData(0, 0, canvas.width, canvas.height);
                            const rgb = new Uint8Array(count);
                            for (let i = 0, j = 0; i < data.length; i += 4) {
                                rgb[j++] = data[i];
                                rgb[j++] = data[i + 1];
                                rgb[j++] = data[i + 2];
                            }
                            blob = new Blob([rgb]);
                        } else {
                            blob = await new Promise(resolve => canvas.toBlob(resolve, mime, quality / 100));
                            if (!blob || blob.type !== mime) throw new Error("The requested image encoder is unavailable in this browser.");
                        }
                        total += blob.size + (mime === "image/tiff" ? 192 : 0);
                        if (total > limit) throw new Error("Export exceeds 32 MiB. Select fewer pages or lower the DPI.");
                        const image = await dataUrl(blob);
                        let thumbnail = "";
                        if (number === Number(selection.split(",")[0])) {
                            const small = document.createElement("canvas");
                            const ratio = Math.min(1, 480 / Math.max(canvas.width, canvas.height));
                            small.width = Math.max(1, Math.round(canvas.width * ratio));
                            small.height = Math.max(1, Math.round(canvas.height * ratio));
                            try {
                                small.getContext("2d").drawImage(canvas, 0, 0, small.width, small.height);
                                thumbnail = small.toDataURL("image/png").split(",")[1];
                            } finally { small.width = small.height = 1; }
                        }
                        if (!signal.aborted) item(number, viewport.width, viewport.height, "", "", image, thumbnail);
                    } finally {
                        signal.removeEventListener("abort", stop);
                        canvas.width = canvas.height = 1;
                    }
                } else {
                    const reader = page.streamTextContent().getReader();
                    const stop = () => reader.cancel().catch(() => {});
                    signal.addEventListener("abort", stop, { once: true });
                    const lines = [];
                    const runs = [];
                    try {
                        while (!signal.aborted) {
                            const chunk = await reader.read();
                            if (chunk.done) break;
                            for (const glyph of chunk.value.items) {
                                if (typeof glyph.str !== "string") continue;
                                characters += glyph.str.length + 1;
                                if (characters > 240_000) throw new Error("Select fewer pages. The text limit is 240,000 characters.");
                                lines.push(glyph.str, glyph.hasEOL ? "\n" : " ");
                                if (table && glyph.str.trim()) {
                                    if (runs.length >= 12_000) throw new Error("Too much table text on this page.");
                                    const [x, y] = viewport.convertToViewportPoint(glyph.transform[4], glyph.transform[5]);
                                    runs.push([x, y, glyph.width, glyph.height, field(glyph.str)].join("\u001f"));
                                }
                            }
                        }
                    } finally {
                        signal.removeEventListener("abort", stop);
                        await reader.cancel().catch(() => {});
                        reader.releaseLock();
                    }
                    if (!signal.aborted) item(number, viewport.width, viewport.height, lines.join(""), runs.join("\u001e"), "", "");
                }
            } finally { page.cleanup(); }
        }
        if (!signal.aborted) done();
    } catch (error) {
        if (!signal.aborted) fail(error?.message || "Could not export the selected pages.");
    } finally {
        if (running === controller) running = undefined;
        await load?.destroy().catch(() => {});
    }
}

export function beginExportStage() { parts = Object.create(null); }
export function addExportPart(path, base64) {
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < bytes.length; i++) bytes[i] = binary.charCodeAt(i);
    parts[path] = bytes;
}
export function finishExportStage(archive) {
    try {
        const data = archive ? zipSync(parts, { level: 0 }) : Object.values(parts)[0];
        if (!data || data.byteLength > limit + 100_000) return false;
        staged = data;
        return true;
    } finally { parts = undefined; }
}
export function clearExport() { parts = staged = undefined; }
export function saveExport(name, mime) {
    if (!staged) return false;
    try { downloadBytes(staged, name, mime); return true; }
    catch { return false; }
}
