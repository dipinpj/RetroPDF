import { JpegEmbedder, PDFDict, PDFDocument, PDFName, PDFNumber, PDFRawStream } from "./vendor/pdf-lib.mjs";
import { decodeImage } from "./compress-images.mjs";

const key = PDFName.of;
const imageKeys = ["SMask", "Mask", "SMaskInData", "ImageMask", "Decode", "DecodeParms", "Alternates", "OC", "Metadata"].map(key);
const get = (dict, name) => dict instanceof PDFDict ? dict.context.lookup(dict.get(key(name))) : undefined;
const subtype = (stream, type) => get(stream?.dict, "Subtype") === key(type);
const label = value => value instanceof PDFName ? value.decodeText().slice(0, 80).replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]/g, "") : "";

function walkResources(page, visit) {
    const pending = [page.node.getInheritableAttribute(key("Resources"))];
    const visited = new Set();
    while (pending.length) {
        const resources = page.doc.context.lookup(pending.pop());
        if (!(resources instanceof PDFDict) || visited.has(resources)) continue;
        visited.add(resources);
        if (visited.size > 4096) throw new Error("Too many PDF resources");
        const objects = get(resources, "XObject");
        visit(resources, objects instanceof PDFDict ? objects : undefined);
        if (objects instanceof PDFDict) {
            for (const [, ref] of objects.entries()) {
                const stream = objects.context.lookup(ref);
                if (subtype(stream, "Form")) pending.push(stream.dict.get(key("Resources")));
            }
        }
    }
}

function inspect(pdf, indices) {
    return indices.map(index => {
        const page = pdf.getPage(index);
        const crop = page.getCropBox(), media = page.getMediaBox();
        const rotation = ((page.getRotation().angle % 360) + 360) % 360;
        const unit = get(page.node, "UserUnit")?.asNumber?.() ?? 1;
        let w = (Math.min(crop.x + crop.width, media.x + media.width) - Math.max(crop.x, media.x)) * unit;
        let h = (Math.min(crop.y + crop.height, media.y + media.height) - Math.max(crop.y, media.y)) * unit;
        if (rotation === 90 || rotation === 270) [w, h] = [h, w];
        const fonts = new Set(), images = new Map();
        walkResources(page, (resources, objects) => {
            const fontDict = get(resources, "Font");
            if (fontDict instanceof PDFDict) {
                for (const [id, ref] of fontDict.entries()) {
                    const font = pdf.context.lookup(ref);
                    if (fonts.size < 64) fonts.add(label(get(font, "BaseFont")) || label(get(font, "Subtype")) || label(id));
                }
            }
            for (const [, ref] of objects?.entries() ?? []) {
                const stream = pdf.context.lookup(ref);
                if (!subtype(stream, "Image") || images.has(stream)) continue;
                const width = get(stream.dict, "Width")?.asNumber?.(), height = get(stream.dict, "Height")?.asNumber?.();
                images.set(stream, width > 0 && height > 0 ? `${width} × ${height} px` : "Unknown dimensions");
            }
        });
        const points = value => Number.isFinite(value) && value >= 0 && value <= 1_000_000 ? value.toFixed(1) : "?";
        return `Page ${index + 1} · ${points(w)} × ${points(h)} pt · ${rotation}°\nFonts: ${[...fonts].slice(0, 24).join(", ") || "None listed"}\nImages: ${images.size}` +
            (images.size ? " · " + [...images.values()].slice(0, 16).join(", ") : "");
    });
}

async function updateImages(pdf, indices, edge, grayscale) {
    if (typeof OffscreenCanvas === "undefined") return { error: "unsupported-optimization" };
    const selected = new Set(indices);
    const protectedDictionaries = new Set(), editable = new Set();
    for (const [index, page] of pdf.getPages().entries()) {
        walkResources(page, (_, objects) => {
            if (objects) (selected.has(index) ? editable : protectedDictionaries).add(objects);
        });
    }
    const replacements = new Map();
    let remaining = 36_000_000, changed = 0;
    for (const objects of editable) {
        if (protectedDictionaries.has(objects)) continue;
        for (const [id, ref] of objects.entries()) {
            const stream = pdf.context.lookup(ref);
            if (!(stream instanceof PDFRawStream) || !subtype(stream, "Image")) continue;
            if (!replacements.has(stream)) {
                replacements.set(stream, null);
                const { dict } = stream;
                const width = get(dict, "Width")?.asNumber?.(), height = get(dict, "Height")?.asNumber?.();
                const pixels = width * height, color = get(dict, "ColorSpace");
                if (!Number.isSafeInteger(width) || !Number.isSafeInteger(height) || width < 1 || height < 1 ||
                    pixels > Math.min(6_000_000, remaining) || get(dict, "BitsPerComponent")?.asNumber?.() !== 8 ||
                    imageKeys.some(name => dict.has(name)) || ![key("DeviceRGB"), key("DeviceGray")].includes(color) ||
                    (grayscale ? color === key("DeviceGray") : Math.max(width, height) <= edge)) continue;
                remaining -= pixels;
                try {
                    const image = await decodeImage(get(dict, "Filter"), stream.getContents(), width, height, color);
                    if (!image) continue;
                    try {
                        const scale = grayscale ? 1 : Math.min(1, edge / Math.max(width, height));
                        const canvas = new OffscreenCanvas(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
                        const ctx = canvas.getContext("2d", { alpha: false, willReadFrequently: grayscale });
                        ctx.drawImage(image, 0, 0, canvas.width, canvas.height);
                        if (grayscale) grayCanvas(ctx, canvas.width, canvas.height);
                        const blob = await canvas.convertToBlob({ type: "image/jpeg", quality: .88 });
                        if (blob.type !== "image/jpeg") continue;
                        const bytes = new Uint8Array(await blob.arrayBuffer());
                        const header = await JpegEmbedder.for(bytes);
                        const next = dict.clone(pdf.context);
                        next.set(key("ColorSpace"), key(header.colorSpace));
                        next.set(key("Filter"), key("DCTDecode"));
                        next.set(key("Width"), PDFNumber.of(canvas.width));
                        next.set(key("Height"), PDFNumber.of(canvas.height));
                        next.set(key("Length"), PDFNumber.of(bytes.byteLength));
                        replacements.set(stream, pdf.context.register(PDFRawStream.of(next, bytes)));
                        changed++;
                    } finally {
                        image.close?.();
                    }
                } catch {
                    // Leave malformed and unsupported images unchanged.
                }
            }
            const replacement = replacements.get(stream);
            if (replacement) objects.set(id, replacement);
        }
    }
    return { changed };
}

export function grayCanvas(ctx, w, h) {
    const pixels = ctx.getImageData(0, 0, w, h);
    const { data } = pixels;
    for (let n = 0; n < data.length; n += 4) {
        const gray = Math.round((299 * data[n] + 587 * data[n + 1] + 114 * data[n + 2]) / 1000);
        data[n] = data[n + 1] = data[n + 2] = gray;
    }
    ctx.putImageData(pixels, 0, 0);
}

export async function editOptimization(input, options, indices, rasters) {
    const pdf = await PDFDocument.load(input, { updateMetadata: false });
    const { action, info, xmp, edge } = options;
    if (action === "Inspect") return { notes: inspect(pdf, indices), result: null };
    let notes;
    if (action === "Metadata") {
        if (info) delete pdf.context.trailerInfo.Info;
        if (xmp) pdf.catalog.delete(key("Metadata"));
        notes = ["Selected document-level metadata removed."];
    } else if (action === "Downsample" || action === "GrayImages") {
        const outcome = await updateImages(pdf, indices, edge, action === "GrayImages");
        if (outcome.error) return outcome;
        notes = [`Updated ${outcome.changed} image resources.`];
        if (!outcome.changed) return { notes, result: input.byteLength };
    } else if (action === "GrayPages") {
        if (pdf.catalog.has(key("AcroForm")) || pdf.catalog.has(key("Perms"))) return { error: "interactive-layout" };
        if (indices.length > 30 || rasters?.length !== indices.length) return { error: "invalid-selection" };
        for (const [position, index] of indices.entries()) {
            const page = pdf.getPage(index);
            const raster = rasters[position];
            if (get(page.node, "UserUnit")?.asNumber?.() > 1 || ![raster.width, raster.height].every(size =>
                Number.isFinite(size) && size >= 1 && size <= 14400)) return { error: "unsupported-optimization" };
            page.setMediaBox(0, 0, raster.width, raster.height);
            page.setCropBox(0, 0, raster.width, raster.height);
            page.node.set(key("Rotate"), PDFNumber.of(0));
            for (const name of ["Contents", "Annots", "ArtBox", "TrimBox", "BleedBox"]) page.node.delete(key(name));
            page.node.set(key("Resources"), pdf.context.obj({}));
            page.drawImage(await pdf.embedJpg(raster.jpeg), { x: 0, y: 0, width: raster.width, height: raster.height });
        }
        notes = [`Rasterized ${indices.length} pages. Text on those pages is no longer searchable.`];
    }
    return { notes, bytes: await pdf.save({ addDefaultPage: false, updateFieldAppearances: false }) };
}

export async function verifyMetadata(bytes, options) {
    const pdf = await PDFDocument.load(bytes, { updateMetadata: false });
    return (!options.info || !pdf.context.trailerInfo.Info) && (!options.xmp || !pdf.catalog.has(key("Metadata")));
}

export async function recoverPdf(input) {
    // The secondary parser rebuilds cross-references from object records.
    const pdf = await PDFDocument.load(input, { updateMetadata: false });
    const count = pdf.getPageCount();
    if (count < 1 || count > 2000) throw new Error("Recovered page limit");
    return pdf.save({ addDefaultPage: false, updateFieldAppearances: false });
}
