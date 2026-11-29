const vendor = new URL("./vendor/pdfjs/", import.meta.url);

export function showPdfPreview(bytes, name, initialPage = 1) {
    const blob = new Blob([bytes], { type: "application/pdf" });
    const url = URL.createObjectURL(blob);
    const dialog = document.createElement("dialog");
    dialog.className = "pdf-result-preview";
    dialog.setAttribute("aria-label", "PDF preview");

    const header = document.createElement("header");
    const title = document.createElement("strong");
    title.textContent = name;
    const close = makeButton("Close", () => dialog.close());
    header.append(title, close);

    const sheet = document.createElement("div");
    sheet.className = "pdf-preview-sheet";
    const canvas = document.createElement("canvas");
    canvas.setAttribute("role", "img");
    canvas.hidden = true;
    sheet.append(canvas);

    const controls = document.createElement("div");
    controls.className = "pdf-preview-controls";
    const previous = makeButton("Previous", () => renderPage(current - 1));
    const status = document.createElement("span");
    status.setAttribute("role", "status");
    status.textContent = "Loading preview…";
    const next = makeButton("Next", () => renderPage(current + 1));
    const fallback = document.createElement("a");
    fallback.href = url;
    fallback.target = "_blank";
    fallback.rel = "noopener";
    fallback.textContent = "Open PDF in a new tab";
    controls.append(previous, status, next, fallback);
    previous.disabled = true;
    next.disabled = true;

    let documentPdf;
    let load;
    let render;
    let current = 1;
    let closed = false;

    dialog.addEventListener("close", () => {
        closed = true;
        render?.cancel();
        load?.destroy().catch(() => {});
        dialog.remove();
        setTimeout(() => URL.revokeObjectURL(url), 30_000);
    }, { once: true });
    dialog.append(header, sheet, controls);
    document.body.append(dialog);
    dialog.showModal();
    close.focus();
    initialize();

    async function initialize() {
        try {
            const pdfjs = await getRenderer();
            if (closed) return;
            load = await openPdf(pdfjs, blob);
            if (closed) { await load.destroy(); return; }
            documentPdf = await load.promise;
            if (!closed) await renderPage(Math.min(initialPage, documentPdf.numPages));
        } catch {
            if (!closed) status.textContent = "Preview unavailable. Open or download the PDF.";
        }
    }

    async function renderPage(number) {
        if (!documentPdf || closed || number < 1 || number > documentPdf.numPages) return;
        previous.disabled = true;
        next.disabled = true;
        status.textContent = `Loading page ${number}…`;
        try {
            const page = await documentPdf.getPage(number);
            if (closed) return;
            const natural = page.getViewport({ scale: 1 });
            const scale = Math.min(2, 1200 / Math.max(natural.width, natural.height));
            const viewport = page.getViewport({ scale });
            canvas.width = Math.max(1, Math.ceil(viewport.width));
            canvas.height = Math.max(1, Math.ceil(viewport.height));
            render = page.render({ canvas, viewport });
            await render.promise;
            if (closed) return;
            current = number;
            canvas.hidden = false;
            canvas.setAttribute("aria-label", `Page ${current} of ${documentPdf.numPages}`);
            status.textContent = `Page ${current} of ${documentPdf.numPages}`;
            sheet.scrollTop = 0;
        } catch {
            if (!closed) {
                canvas.hidden = true;
                current = number;
                status.textContent = `Page ${number} could not be previewed.`;
            }
        } finally {
            if (!closed) {
                previous.disabled = current <= 1;
                next.disabled = current >= documentPdf.numPages;
            }
        }
    }
}

function makeButton(label, click) {
    const button = document.createElement("button");
    button.textContent = label;
    button.type = "button";
    button.addEventListener("click", click);
    return button;
}

async function getRenderer() {
    const pdfjs = await import("./vendor/pdfjs/build/pdf.min.mjs");
    pdfjs.GlobalWorkerOptions.workerSrc = new URL("build/pdf.worker.min.mjs", vendor).href;
    return pdfjs;
}

async function openPdf(pdfjs, blob) {
    return pdfjs.getDocument({
        data: new Uint8Array(await blob.arrayBuffer()),
        cMapUrl: new URL("cmaps/", vendor).href,
        cMapPacked: true,
        standardFontDataUrl: new URL("standard_fonts/", vendor).href,
        wasmUrl: new URL("wasm/", vendor).href,
        iccUrl: new URL("iccs/", vendor).href,
        enableXfa: false,
        isEvalSupported: false,
    });
}

const thumbnailJobs = new Map();
let thumbnailQueue = Promise.resolve();

export function cancelPdfThumbnail(id) {
    thumbnailJobs.get(id)?.abort();
}

export function requestPdfThumbnail(id, bytes, done, pageNumber = 1) {
    if (!bytes) { done(""); return; }
    const controller = new AbortController();
    thumbnailJobs.set(id, controller);
    thumbnailQueue = thumbnailQueue.then(async () => {
        let load;
        let render;
        let destruction;
        const destroy = () => load ? (destruction ??= load.destroy().catch(() => {})) : undefined;
        const signal = controller.signal;
        signal.addEventListener("abort", () => {
            render?.cancel();
            destroy();
        }, { once: true });
        try {
            if (signal.aborted) return;
            load = await openPdf(await getRenderer(), new Blob([bytes]));
            if (signal.aborted) return;
            const pdf = await load.promise;
            const page = await pdf.getPage(pageNumber);
            if (signal.aborted) return;
            const natural = page.getViewport({ scale: 1 });
            const viewport = page.getViewport({ scale: 192 / Math.max(natural.width, natural.height) });
            const canvas = document.createElement("canvas");
            canvas.width = Math.max(1, Math.ceil(viewport.width));
            canvas.height = Math.max(1, Math.ceil(viewport.height));
            render = page.render({ canvas, viewport });
            await render.promise;
            if (!signal.aborted) done(canvas.toDataURL("image/png").split(",")[1]);
        } catch {
            if (!signal.aborted) done("");
        } finally {
            thumbnailJobs.delete(id);
            await destroy();
        }
    });
}

export async function detectTrim(input, indices, signal) {
    const renderer = await getRenderer();
    signal.throwIfAborted();
    const load = await openPdf(renderer, new Blob([input]));
    const abort = () => { load.destroy().catch(() => {}); };
    signal.addEventListener("abort", abort, { once: true });
    const canvas = document.createElement("canvas");
    const context = canvas.getContext("2d", { willReadFrequently: true });
    try {
        signal.throwIfAborted();
        const pdf = await load.promise;
        const boxes = [];
        for (const index of indices) {
            signal.throwIfAborted();
            const page = await pdf.getPage(index + 1);
            try {
                const original = page.getViewport({ scale: 1 });
                const viewport = page.getViewport({ scale: 192 / Math.max(original.width, original.height) });
                const w = canvas.width = Math.max(1, Math.ceil(viewport.width));
                const h = canvas.height = Math.max(1, Math.ceil(viewport.height));
                await page.render({ canvasContext: context, viewport, background: "#ffffff",
                    annotationMode: renderer.AnnotationMode.DISABLE }).promise;
                const { data } = context.getImageData(0, 0, w, h);
                let left = w, top = h, right = 0, bottom = 0;
                for (let y = 0; y < h; y++) {
                    for (let x = 0; x < w; x++) {
                        const j = (y * w + x) * 4;
                        if (data[j] === 255 && data[j + 1] === 255 && data[j + 2] === 255) continue;
                        left = Math.min(left, x);
                        top = Math.min(top, y);
                        right = Math.max(right, x + 1);
                        bottom = Math.max(bottom, y + 1);
                    }
                }
                if (right > left && bottom > top) {
                    const x = Math.max(0, left - 2), y = Math.max(0, top - 2);
                    boxes.push([index, x / w, (h - Math.min(h, bottom + 2)) / h,
                        (Math.min(w, right + 2) - x) / w, (Math.min(h, bottom + 2) - y) / h].join(","));
                }
            } finally {
                page.cleanup();
            }
        }
        return boxes.join("\n");
    } finally {
        signal.removeEventListener("abort", abort);
        await load.destroy();
    }
}

export async function grayscaleRasters(input, indices, signal) {
    const renderer = await getRenderer();
    const { grayCanvas } = await import("./pdf-optimization.mjs");
    signal.throwIfAborted();
    const load = await openPdf(renderer, new Blob([input]));
    const abort = () => { load.destroy().catch(() => {}); };
    signal.addEventListener("abort", abort, { once: true });
    const canvas = document.createElement("canvas");
    const context = canvas.getContext("2d", { willReadFrequently: true });
    try {
        signal.throwIfAborted();
        const pdf = await load.promise;
        const rasters = [];
        for (const index of indices) {
            signal.throwIfAborted();
            const page = await pdf.getPage(index + 1);
            try {
                const original = page.getViewport({ scale: 1 });
                const viewport = page.getViewport({ scale: 1200 / Math.max(original.width, original.height) });
                canvas.width = Math.max(1, Math.round(viewport.width));
                canvas.height = Math.max(1, Math.round(viewport.height));
                await page.render({ canvasContext: context, viewport, background: "#ffffff",
                    annotationMode: renderer.AnnotationMode.DISABLE }).promise;
                signal.throwIfAborted();
                grayCanvas(context, canvas.width, canvas.height);
                const blob = await new Promise(resolve => canvas.toBlob(resolve, "image/jpeg", .9));
                if (!blob || blob.type !== "image/jpeg") throw new Error("Could not rasterize page");
                rasters.push({ width: original.width, height: original.height, jpeg: await blob.arrayBuffer() });
            } finally {
                page.cleanup();
            }
        }
        return rasters;
    } finally {
        signal.removeEventListener("abort", abort);
        await load.destroy();
    }
}

export async function securityRasters(input, areas, signal) {
    const renderer = await getRenderer();
    signal.throwIfAborted();
    const load = await openPdf(renderer, new Blob([input]));
    const abort = () => { load.destroy().catch(() => {}); };
    signal.addEventListener("abort", abort, { once: true });
    const canvas = document.createElement("canvas");
    const context = canvas.getContext("2d", { alpha: false });
    if (!context) throw new Error("processing-failed");
    try {
        const pdf = await load.promise;
        if (pdf.numPages > 30) throw new Error("security-raster-limit");
        const rasters = [];
        let total = 0;
        const defaultLayers = await pdf.getOptionalContentConfig({ intent: "display" });
        for (let index = 1; index <= pdf.numPages; index++) {
            signal.throwIfAborted();
            const page = await pdf.getPage(index);
            try {
                const original = page.getViewport({ scale: 1 });
                if (page.userUnit !== 1 || ![original.width, original.height].every(value => Number.isFinite(value) && value >= 1 && value <= 14400)) {
                    throw new Error("unsupported-security");
                }
                const viewport = page.getViewport({ scale: 1800 / Math.max(original.width, original.height) });
                const w = canvas.width = Math.max(1, Math.ceil(viewport.width));
                const h = canvas.height = Math.max(1, Math.ceil(viewport.height));
                await page.render({ canvasContext: context, viewport, background: "#ffffff",
                    optionalContentConfigPromise: Promise.resolve(defaultLayers),
                    annotationMode: renderer.AnnotationMode.DISABLE }).promise;
                signal.throwIfAborted();
                context.fillStyle = "#000000";
                for (const [pageIndex, x1, y1, x2, y2] of areas) {
                    if (pageIndex !== index) continue;
                    const left = Math.max(0, Math.floor(Math.min(x1, x2) * w) - 2);
                    const top = Math.max(0, Math.floor(Math.min(y1, y2) * h) - 2);
                    const right = Math.min(w, Math.ceil(Math.max(x1, x2) * w) + 2);
                    const bottom = Math.min(h, Math.ceil(Math.max(y1, y2) * h) + 2);
                    context.fillRect(left, top, right - left, bottom - top);
                }
                const blob = await new Promise(resolve => canvas.toBlob(resolve, "image/jpeg", .9));
                if (!blob || blob.type !== "image/jpeg") throw new Error("processing-failed");
                total += blob.size;
                if (total > 38 * 1024 * 1024) throw new Error("limit-exceeded");
                rasters.push({ width: original.width, height: original.height, jpeg: await blob.arrayBuffer() });
            } finally {
                page.cleanup();
            }
        }
        return rasters;
    } finally {
        signal.removeEventListener("abort", abort);
        await load.destroy();
    }
}
