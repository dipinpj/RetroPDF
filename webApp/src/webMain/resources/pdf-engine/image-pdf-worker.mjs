import { PDFDocument, rgb } from "./vendor/pdf-lib.mjs";
import { checkedImageError, inputBytes, inspectImageBytes, maxImages, totalPixels } from "./image-metadata.mjs";

self.onmessage = async ({ data }) => {
    try {
        const { files, width, height, margin } = data;
        if (!Array.isArray(files) || !files.length || files.length > maxImages) throw new Error("image-count");
        if (!files.every(file => file instanceof Blob)) throw new Error("invalid-image");
        if (files.reduce((sum, file) => sum + file.size, 0) > inputBytes) throw new Error("byte-limit");
        if (![[595, 842], [842, 595], [612, 792], [792, 612]].some(([w, h]) => width === w && height === h) ||
            !Number.isInteger(margin) || margin < 0 || margin * 2 >= Math.min(width, height)) {
            throw new Error("invalid-layout");
        }

        const pdf = await PDFDocument.create();
        let pixels = 0;
        for (const file of files) {
            const bytes = new Uint8Array(await file.arrayBuffer());
            const metadata = inspectImageBytes(bytes);
            pixels += metadata.width * metadata.height;
            if (pixels > totalPixels) throw new Error("total-pixels");

            const embedded = metadata.direct ? await pdf.embedJpg(bytes) : await embedOriented(pdf, bytes, metadata);
            const { w, h, x, y } = fit(embedded.width, embedded.height, width, height, margin);
            const page = pdf.addPage([width, height]);
            page.drawRectangle({ x: 0, y: 0, width, height, color: rgb(1, 1, 1) });
            page.drawImage(embedded, { x, y, width: w, height: h });
        }
        const result = await pdf.save();
        if (result.byteLength > 40 * 1024 * 1024) throw new Error("output-limit");
        self.postMessage({ bytes: result.buffer }, [result.buffer]);
    } catch (error) {
        self.postMessage({ error: checkedImageError(error) });
    } finally {
        self.close();
    }
};

async function embedOriented(pdf, bytes, info) {
    let bitmap;
    try {
        bitmap = await createImageBitmap(new Blob([bytes], { type: info.type }), { imageOrientation: "from-image" });
    } catch {
        throw new Error("invalid-image");
    }
    try {
        const canvas = new OffscreenCanvas(bitmap.width, bitmap.height);
        const context = canvas.getContext("2d", { alpha: false });
        context.fillStyle = "white";
        context.fillRect(0, 0, bitmap.width, bitmap.height);
        context.drawImage(bitmap, 0, 0);
        const encoded = await canvas.convertToBlob({ type: info.type, quality: 0.94 });
        return encoded.type === "image/jpeg"
            ? await pdf.embedJpg(await encoded.arrayBuffer())
            : await pdf.embedPng(await encoded.arrayBuffer());
    } finally {
        bitmap.close();
    }
}

function fit(imageWidth, imageHeight, pageWidth, pageHeight, margin) {
    const scale = Math.min((pageWidth - 2 * margin) / imageWidth, (pageHeight - 2 * margin) / imageHeight);
    const w = imageWidth * scale;
    const h = imageHeight * scale;
    return { w, h, x: (pageWidth - w) / 2, y: (pageHeight - h) / 2 };
}
