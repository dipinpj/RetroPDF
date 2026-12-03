import { adoptWorkspacePdf, downloadBytes, scanWorkspaceInput, showPdfPreview } from "./browser-workflow.mjs";
import { getRenderer, openPdf, requestPdfThumbnail } from "./pdf-preview.mjs";
import { zipSync } from "./vendor/fflate.mjs";

const inputs = new Map();
let active;
let staged;
let entries;
let nextId = 0;

export function cancelInspection() { const stop = active; active = undefined; stop?.(); }
export function clearInspection() { staged = entries = undefined; }
export function closeInspection() { cancelInspection(); clearInspection(); inputs.clear(); }

function binary(bytes) {
    const chunks = [];
    for (let i = 0; i < bytes.length; i += 8192) chunks.push(String.fromCharCode(...bytes.subarray(i, i + 8192)));
    return btoa(chunks.join(""));
}
const encoder = new TextEncoder();
const pack = value => binary(encoder.encode(value));

async function localJob(operation, done, fail) {
    cancelInspection();
    const controller = new AbortController();
    const stop = () => controller.abort();
    active = stop;
    try {
        const result = await operation(controller.signal);
        if (active === stop) done(result);
    } catch (error) {
        if (active === stop) fail(error?.name === "PasswordException" ? "Unlock the PDF before inspecting it."
            : error?.message?.length < 175 ? error.message : "Could not read this PDF.");
    } finally {
        if (active === stop) active = undefined;
    }
}

async function useDocument(file, signal, operation) {
    if (!file) throw new Error("Choose a PDF first.");
    const load = await openPdf(await getRenderer(), file);
    const stop = () => load.destroy().catch(() => {});
    signal.addEventListener("abort", stop, { once: true });
    try {
        if (signal.aborted) return undefined;
        return await operation(await load.promise);
    } finally {
        signal.removeEventListener("abort", stop);
        await stop();
    }
}

export function openInspection(side, workspace, opened, fail, canceled) {
    const open = file => {
        if (!file) { canceled(); return; }
        if (file.size < 1 || file.size > 20 * 1024 * 1024) { fail("Choose a PDF of 20 MiB or less."); return; }
        localJob(async signal => useDocument(file, signal, pdf => pdf.numPages), count => {
            for (const [id, input] of inputs) if (input.side === side) inputs.delete(id);
            const id = String(++nextId);
            inputs.set(id, { file, side });
            opened(file.name, count, id);
        }, fail);
    };
    if (workspace) { open(scanWorkspaceInput()); return; }
    cancelInspection();
    const picker = document.createElement("input");
    picker.type = "file";
    picker.accept = "application/pdf,.pdf";
    picker.hidden = true;
    const stop = () => picker.remove();
    active = stop;
    const finish = callback => {
        if (active !== stop) return;
        cancelInspection();
        callback();
    };
    picker.addEventListener("cancel", () => finish(canceled), { once: true });
    picker.addEventListener("change", () => {
        const file = picker.files[0];
        finish(() => open(file));
    }, { once: true });
    try { document.body.append(picker); picker.click(); }
    catch { finish(() => fail("Could not open the file picker.")); }
}

export function inspectDocument(id, packed, done, fail) {
    const input = inputs.get(id)?.file;
    if (!input) { fail("Choose a PDF first."); return; }
    cancelInspection();
    const worker = new Worker(new URL("inspection-worker.mjs", import.meta.url), { type: "module" });
    const stop = () => worker.terminate();
    active = stop;
    const finish = action => {
        if (active !== stop) return;
        cancelInspection();
        action();
    };
    worker.onmessage = ({ data }) => finish(() => {
        if (data.error) { fail(data.error); return; }
        try {
            if (data.assets) done(data.assets.map(it => [it.key, pack(it.name), pack(it.details), it.supported ? 1 : 0, it.bytes ?? ""].join("\t")).join("\n"));
            else if (data.details) done(data.details.map(it => [it.type, it.page ?? "", pack(it.name), pack(it.value)].join("\t")).join("\n"));
            else if (data.parts) done(data.parts.map(it => [pack(it.name), binary(it.bytes)].join("\t")).join("\n"));
            else fail("The inspection result is unavailable.");
        } catch { fail("Could not prepare the inspection result."); }
    });
    worker.onerror = worker.onmessageerror = () => finish(() => fail("Could not start the PDF inspection engine."));
    input.arrayBuffer().then(bytes => {
        if (active === stop) worker.postMessage({ bytes, request: JSON.parse(packed) }, [bytes]);
    }).catch(() => finish(() => fail("Could not read this PDF.")));
}

export function inspectionText(id, selection, done, fail) {
    localJob(signal => useDocument(inputs.get(id)?.file, signal, async doc => {
        const result = [];
        let textCount = 0;
        for (const number of selection.split(",").map(Number)) {
            if (signal.aborted) break;
            const page = await doc.getPage(number);
            const stream = page.streamTextContent().getReader();
            const lines = [];
            try {
                while (!signal.aborted) {
                    const chunk = await stream.read();
                    if (chunk.done) break;
                    for (const item of chunk.value.items) {
                        if (typeof item.str !== "string") continue;
                        textCount += item.str.length + 1;
                        if (textCount > 240000) throw new Error("Select fewer pages. Text extraction is capped at 240,000 characters.");
                        lines.push(item.str, item.hasEOL ? "\n" : " ");
                    }
                }
            } finally {
                await stream.cancel().catch(() => {});
                stream.releaseLock();
                page.cleanup();
            }
            result.push(number + "\t" + pack(lines.join("")));
        }
        return result.join("\n");
    }), done, fail);
}

export function inspectionRaster(id, number, edge, done, fail) {
    localJob(signal => useDocument(inputs.get(id)?.file, signal, async doc => {
        const page = await doc.getPage(number);
        const view = page.getViewport({ scale: 1 });
        const factor = Math.min(1600, Math.max(1, edge)) / Math.max(view.width, view.height);
        const canvas = document.createElement("canvas");
        const w = canvas.width = Math.max(1, Math.round(view.width * factor));
        const h = canvas.height = Math.max(1, Math.round(view.height * factor));
        const ctx = canvas.getContext("2d", { alpha: false });
        const task = page.render({ canvasContext: ctx, viewport: view,
            transform: [w / view.width, 0, 0, h / view.height, 0, 0], background: "#ffffff" });
        const stop = () => task.cancel();
        signal.addEventListener("abort", stop, { once: true });
        try {
            await task.promise;
            const { data } = ctx.getImageData(0, 0, w, h);
            const rgb = new Uint8Array(w * h * 3);
            for (let i = 0, at = 0; i < data.length; i += 4) {
                rgb[at++] = data[i]; rgb[at++] = data[i + 1]; rgb[at++] = data[i + 2];
            }
            return [w, h, view.width, view.height, binary(rgb)];
        } finally {
            signal.removeEventListener("abort", stop);
            canvas.width = canvas.height = 1;
            page.cleanup();
        }
    }), result => done(...result), fail);
}

export function comparisonPicture(w, h, encoded, mime = "image/png") {
    const binary = atob(encoded);
    const canvas = document.createElement("canvas");
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext("2d");
    const image = ctx.createImageData(w, h);
    for (let i = 0, next = 0; i < binary.length; i += 3, next += 4) {
        image.data[next] = binary.charCodeAt(i);
        image.data[next + 1] = binary.charCodeAt(i + 1);
        image.data[next + 2] = binary.charCodeAt(i + 2);
        image.data[next + 3] = 255;
    }
    ctx.putImageData(image, 0, 0);
    try { return canvas.toDataURL(mime, .92).split(",")[1]; }
    finally { canvas.width = canvas.height = 1; }
}

export function initInspectionStage() { entries = Object.create(null); }
export function addInspectionEntry(path, encoded) {
    const binary = atob(encoded);
    const data = new Uint8Array(binary.length);
    for (let i = 0; i < data.length; i++) data[i] = binary.charCodeAt(i);
    entries[path] = data;
}
export function finishInspectionStage(archive) {
    try { staged = archive ? zipSync(entries, { level: 0 }) : Object.values(entries)[0]; }
    finally { entries = undefined; }
}
export function saveInspection(filename, mime) {
    if (!staged) return false;
    downloadBytes(staged, filename, mime);
    return true;
}
export function thumbnailInspection(id, input, done) { requestPdfThumbnail(id, inputs.get(input)?.file, done); }
export function previewInspection(input, name) {
    const file = inputs.get(input)?.file;
    if (file) showPdfPreview(file, name);
}

let published;
export function stagePublished(encoded) {
    const binary = atob(encoded);
    const data = new Uint8Array(binary.length);
    for (let i = 0; i < data.length; i++) data[i] = binary.charCodeAt(i);
    published = data;
}
export function clearPublished() { published = undefined; }
export function savePublished(name, pdf) {
    if (!published) return false;
    downloadBytes(published, name, pdf ? "application/pdf" : "application/json");
    return true;
}
export function previewPublished(name) { if (published) showPdfPreview(published, name); }
export function thumbnailPublished(id, done) { requestPdfThumbnail(id, published, done); }
export function usePublished(name, done, fail) { adoptWorkspacePdf(published, name, done, fail); }
export function closePublished(id) { if (id) inputs.delete(id); clearPublished(); }
