import { JpegEmbedder, PDFDocument, PDFName, PDFNumber, PDFRawStream } from "./vendor/pdf-lib.mjs";

const name = PDFName.of;
const dimensions = ["Width", "Height"].map(name);
const filter = name("Filter");
const colors = name("ColorSpace");
const excluded = ["SMask", "Mask", "SMaskInData", "ImageMask", "Decode", "DecodeParms", "Alternates"].map(name);

export async function compressImages(bytes, quality) {
    if (typeof OffscreenCanvas === "undefined") return null;
    const pdf = await PDFDocument.load(bytes, { updateMetadata: false });
    const target = 700 + quality * 12;
    let remaining = 64_000_000;
    let changed = false;
    for (const [ref, stream] of pdf.context.enumerateIndirectObjects()) {
        if (!(stream instanceof PDFRawStream)) continue;
        const { dict } = stream;
        const color = dict.get(colors);
        if (dict.get(name("Subtype")) !== name("Image") || ![name("DeviceRGB"), name("DeviceGray")].includes(color) ||
            dict.get(name("BitsPerComponent"))?.asNumber?.() !== 8 || excluded.some(key => dict.has(key))) continue;
        const [width, height] = dimensions.map(key => dict.get(key)?.asNumber?.());
        const pixels = width * height;
        if (!Number.isSafeInteger(width) || !Number.isSafeInteger(height) || width < 256 || height < 256 ||
            pixels > 16_000_000 || pixels > remaining) continue;
        remaining -= pixels;
        const original = stream.getContents();
        try {
            const image = await decodeImage(dict.get(filter), original, width, height, color);
            if (!image) continue;
            try {
                const scale = Math.min(1, target / Math.max(width, height));
                const canvas = new OffscreenCanvas(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
                canvas.getContext("2d", { alpha: false }).drawImage(image, 0, 0, canvas.width, canvas.height);
                const blob = await canvas.convertToBlob({ type: "image/jpeg", quality: quality / 100 });
                if (blob.type !== "image/jpeg" || blob.size >= original.length) continue;
                const jpeg = new Uint8Array(await blob.arrayBuffer());
                const header = await JpegEmbedder.for(jpeg);
                const replacement = dict.clone(pdf.context);
                replacement.set(colors, name(header.colorSpace));
                replacement.set(filter, name("DCTDecode"));
                replacement.set(dimensions[0], PDFNumber.of(canvas.width));
                replacement.set(dimensions[1], PDFNumber.of(canvas.height));
                replacement.set(name("Length"), PDFNumber.of(blob.size));
                pdf.context.assign(ref, PDFRawStream.of(replacement, jpeg));
                changed = true;
            } finally {
                image.close?.();
            }
        } catch {
            // An unsupported or malformed image remains intact.
        }
    }
    return changed ? pdf.save({ addDefaultPage: false, updateFieldAppearances: false }) : null;
}

export async function decodeImage(format, bytes, width, height, color) {
    if (format === name("DCTDecode")) {
        const header = await JpegEmbedder.for(bytes);
        if (header.width !== width || header.height !== height || name(header.colorSpace) !== color) return null;
        return createImageBitmap(new Blob([bytes], { type: "image/jpeg" }), { imageOrientation: "none" });
    }
    if (format && format !== name("FlateDecode")) return null;
    const channels = color === name("DeviceGray") ? 1 : 3;
    const length = width * height * channels;
    const samples = format ? await inflateImage(bytes, length) : bytes;
    if (samples?.length !== length) return null;
    const canvas = new OffscreenCanvas(width, height);
    const context = canvas.getContext("2d");
    const image = context.createImageData(width, height);
    for (let from = 0, to = 0; from < samples.length; from += channels, to += 4) {
        image.data[to] = samples[from];
        image.data[to + 1] = samples[from + (channels === 1 ? 0 : 1)];
        image.data[to + 2] = samples[from + (channels === 1 ? 0 : 2)];
        image.data[to + 3] = 255;
    }
    context.putImageData(image, 0, 0);
    return canvas;
}

async function inflateImage(bytes, expected) {
    const reader = new Blob([bytes]).stream().pipeThrough(new DecompressionStream("deflate")).getReader();
    const result = new Uint8Array(expected);
    let offset = 0;
    try {
        while (true) {
            const { value, done } = await reader.read();
            if (done) return offset === expected ? result : null;
            if (offset + value.length > expected) return null;
            result.set(value, offset);
            offset += value.length;
        }
    } finally {
        await reader.cancel().catch(() => {});
    }
}
