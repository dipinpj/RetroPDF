import { requestPdfThumbnail } from "./pdf-preview.mjs";
import { adoptWorkspacePdf, downloadBytes, showPdfPreview } from "./browser-workflow.mjs";
import { checkedImageError, inputBytes, inspectImageBytes, totalPixels } from "./image-metadata.mjs";

const images = new Map();
let nextId = 0;
let active;
let output;

export function chooseImages(remaining, capture, item, done, fail) {
    const picker = document.createElement("input");
    picker.type = "file";
    picker.multiple = !capture;
    if (capture) picker.setAttribute("capture", "environment");
    picker.accept = "image/jpeg,image/png,.jpeg,.jpg,.png";
    picker.hidden = true;
    const stop = () => picker.remove();
    active = stop;
    picker.addEventListener("cancel", () => {
        if (active !== stop) return;
        active = undefined;
        stop();
        done();
    }, { once: true });
    picker.addEventListener("change", async () => {
        const files = Array.from(picker.files);
        picker.remove();
        try {
            if (active !== stop) return;
            if (files.length > remaining) throw new Error("image-count");
            if (files.reduce((sum, file) => sum + file.size, 0) > inputBytes) throw new Error("byte-limit");
            const results = [];
            let pixels = 0;
            for (const file of files) {
                const buffer = new Uint8Array(await file.arrayBuffer());
                if (active !== stop) return;
                const info = inspectImageBytes(buffer);
                pixels += info.width * info.height;
                if (pixels > totalPixels) throw new Error("total-pixels");

                const { width, height, preview } = await thumbnail(new Blob([buffer], { type: info.type }));
                if (active !== stop) return;
                results.push({ file, id: String(++nextId), width, height, preview });
            }
            for (const { file, id, width, height, preview } of results) {
                images.set(id, file);
                item(id, file.name, width, height, file.size, preview);
            }
            done();
        } catch (error) {
            if (active === stop) fail(checkedImageError(error));
        } finally {
            if (active === stop) active = undefined;
        }
    }, { once: true });
    try {
        document.body.append(picker);
        picker.click();
    } catch {
        active = undefined;
        stop();
        fail("processing-failed");
    }
}

async function thumbnail(blob) {
    let bitmap;
    try {
        bitmap = await createImageBitmap(blob, { imageOrientation: "from-image" });
    } catch {
        throw new Error("invalid-image");
    }
    try {
        const canvas = document.createElement("canvas");
        const scale = Math.min(1, 200 / Math.max(bitmap.width, bitmap.height));
        canvas.width = Math.max(1, Math.round(bitmap.width * scale));
        canvas.height = Math.max(1, Math.round(bitmap.height * scale));
        const context = canvas.getContext("2d");
        context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
        return { width: bitmap.width, height: bitmap.height, preview: canvas.toDataURL("image/png").split(",")[1] };
    } finally {
        bitmap.close();
    }
}

export function createImagePdf(ids, width, height, margin, done, fail) {
    const files = ids.split(",").map(id => images.get(id));
    if (files.some(file => !file)) {
        fail("invalid-image");
        return;
    }
    const worker = new Worker(new URL("./image-pdf-worker.mjs", import.meta.url), { type: "module" });
    const stop = () => worker.terminate();
    active = stop;
    const finish = callback => {
        if (active !== stop) return;
        active = undefined;
        stop();
        callback();
    };
    worker.onmessage = ({data}) => finish(() => {
        if (data.error) fail(data.error);
        else {
            output = data.bytes;
            done();
        }
    });
    worker.onerror = worker.onmessageerror = () => finish(() => fail("processing-failed"));
    try {
        worker.postMessage({ files, width, height, margin });
    } catch {
        finish(() => fail("processing-failed"));
    }
}

export function exportImagePdf(name, done, fail) {
    try {
        if (!output) throw new Error("Missing output");
        downloadBytes(output, name, "application/pdf");
        done();
    } catch {
        fail("processing-failed");
    }
}

export function removeImage(id) { images.delete(id); }
export function clearImagePdf() { output = undefined; }
export function cancelImageJob() {
    const stop = active;
    active = undefined;
    stop?.();
}
export function closeImagePdf() {
    cancelImageJob();
    images.clear();
    clearImagePdf();
}

export function useImagePdf(name, ready, fail) {
    adoptWorkspacePdf(output, name, ready, fail);
}
export function previewImagePdf(name) {
    if (output) showPdfPreview(output, name);
}

export function thumbnailImagePdf(request, done) { requestPdfThumbnail(request, output, done); }
