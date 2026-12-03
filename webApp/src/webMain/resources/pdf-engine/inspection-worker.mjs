import { publishingJob } from "./publishing.mjs";
import * as p from "./vendor/pdf-lib.mjs";
import { Unzlib } from "./vendor/fflate.mjs";

const key = p.PDFName.of;
const cap = 8 * 1024 * 1024;
const maxRows = 160;
const resolve = (ctx, value) => value === undefined ? undefined : ctx.lookup(value);
const value = (ctx, node, name) => resolve(ctx, node?.get?.(key(name)));
const name = node => node instanceof p.PDFName ? node.asString().slice(1) : undefined;
const text = node => node?.decodeText?.() ?? (node instanceof p.PDFName ? name(node) : "");
const number = node => node?.asNumber?.();
const list = node => node instanceof p.PDFArray ? node.asArray() : [];

export function decodeInspectionStream(stream, limit, callback) {
    if (!(stream instanceof p.PDFRawStream)) throw new Error("Embedded stream is unavailable.");
    const contents = stream.getContents();
    if (contents.byteLength > cap) throw new Error("Embedded data exceeds the allowed size.");
    const filter = streamFilter(stream);
    if (filter === "") {
        if (contents.length > limit) throw new Error("Embedded data exceeds the allowed size.");
        if (callback) callback(contents);
        return callback ? undefined : contents;
    }
    if (filter !== "FlateDecode") throw new Error("This embedded stream uses an unsupported encoding.");
    const chunks = [];
    let size = 0;
    const inflater = new Unzlib((chunk) => {
        size += chunk.byteLength;
        if (size > limit) throw new Error("Embedded data exceeds the allowed size.");
        if (callback) callback(chunk);
        else if (chunk.byteLength) chunks.push(chunk);
    });
    for (let i = 0; i < contents.length; i += 1024) {
        inflater.push(contents.subarray(i, i + 1024), i + 1024 >= contents.length);
    }
    if (callback) return undefined;
    const out = new Uint8Array(size);
    let pos = 0;
    for (const chunk of chunks) { out.set(chunk, pos); pos += chunk.length; }
    return out;
}

function streamFilter(stream) {
    const ctx = stream.dict.context;
    const filter = value(ctx, stream.dict, "Filter");
    if (!filter) return "";
    if (filter instanceof p.PDFArray && filter.size() === 1) return name(resolve(ctx, filter.get(0)));
    return name(filter);
}

function predictor(stream) {
    const ctx = stream.dict.context;
    let parameters = value(ctx, stream.dict, "DecodeParms");
    if (parameters instanceof p.PDFArray) parameters = resolve(ctx, parameters.get(0));
    return parameters instanceof p.PDFDict ? number(value(ctx, parameters, "Predictor")) ?? 1 : 1;
}

function imageInfo(stream, depth = 0) {
    const ctx = stream.dict.context;
    const width = number(value(ctx, stream.dict, "Width"));
    const height = number(value(ctx, stream.dict, "Height"));
    const color = name(value(ctx, stream.dict, "ColorSpace"));
    const bits = number(value(ctx, stream.dict, "BitsPerComponent"));
    const filter = streamFilter(stream);
    const pred = predictor(stream);
    const channels = color === "DeviceRGB" ? 3 : color === "DeviceGray" ? 1 : 0;
    const mask = value(ctx, stream.dict, "SMask");
    const keyMask = value(ctx, stream.dict, "Mask");
    const imageMask = value(ctx, stream.dict, "ImageMask");
    const decode = value(ctx, stream.dict, "Decode");
    const maskInfo = depth < 1 && mask instanceof p.PDFRawStream ? imageInfo(mask, depth + 1) : null;
    const supported = depth <= 1 && (!mask || (maskInfo?.supported && maskInfo.channels === 1 && maskInfo.filter !== "DCTDecode")) &&
        (!keyMask || keyMask === p.PDFNull) && String(imageMask) !== "true" &&
        (!decode || list(decode).every((n, index) => number(resolve(ctx, n)) === index % 2)) &&
        Number.isInteger(width) && Number.isInteger(height) && width > 0 && height > 0 &&
        width <= 4096 && height <= 4096 && width * height <= 4_000_000 && stream.getContents().length <= cap &&
        bits === 8 && Boolean(channels) && (filter === "DCTDecode" || ["", "FlateDecode"].includes(filter) &&
            (pred === 1 || pred >= 10 && pred <= 15));
    return { width, height, channels, filter, pred, mask, maskInfo, supported };
}

function imageInventory(doc, pages) {
    const seen = new Set();
    const ctx = doc.context;
    const result = [];
    let visited = 0;
    function walk(resources, page, inherited, depth) {
        if (!resources || seen.has(resources) || depth > 14 || ++visited > 2000) return;
        seen.add(resources);
        const xobjects = value(ctx, resources, "XObject");
        if (!(xobjects instanceof p.PDFDict)) return;
        for (const ref of xobjects.values()) {
            if (result.length >= maxRows || ++visited > 2000) return;
            const item = resolve(ctx, ref);
            if (!(item instanceof p.PDFRawStream) || seen.has(item)) continue;
            const kind = name(value(ctx, item.dict, "Subtype"));
            if (kind === "Form") {
                seen.add(item);
                walk(value(ctx, item.dict, "Resources") ?? inherited, page, inherited, depth + 1);
            } else if (kind === "Image") {
                seen.add(item);
                const info = imageInfo(item);
                const n = result.length + 1;
                result.push({
                    record: { key: "image-" + String(n).padStart(3, "0"), name: "Image " + n,
                        details: "Page " + page + " · " + (info.width ?? "?") + " × " + (info.height ?? "?") + " px" +
                            (info.supported ? "" : " · Unsupported codec, mask, or dimensions"),
                        supported: info.supported },
                    item, info,
                });
            }
        }
    }
    for (const number of pages) {
        const resources = doc.getPage(number - 1).node.Resources();
        walk(resources, number, resources, 0);
    }
    return result;
}

function walkNames(ctx, node, action, state, depth = 0) {
    if (!(node instanceof p.PDFDict) || depth > 14 || state.seen.has(node) || ++state.nodes > 1000) return;
    state.seen.add(node);
    const names = list(value(ctx, node, "Names"));
    for (let i = 0; i + 1 < names.length && state.count < state.limit; i += 2) {
        state.count++;
        if (action(text(resolve(ctx, names[i])), resolve(ctx, names[i + 1])) === false) return;
    }
    for (const kid of list(value(ctx, node, "Kids"))) {
        if (state.count >= state.limit) break;
        walkNames(ctx, resolve(ctx, kid), action, state, depth + 1);
    }
}

function attachmentInventory(doc, pages) {
    const ctx = doc.context;
    const result = [];
    const seen = new Set();
    function append(fallback, spec) {
        if (!(spec instanceof p.PDFDict) || result.length >= maxRows) return;
        const ef = value(ctx, spec, "EF");
        const bytes = ["UF", "F", "DOS", "Mac", "Unix"].map(k => value(ctx, ef, k)).find(k => k instanceof p.PDFRawStream);
        if (!bytes || seen.has(bytes)) return;
        seen.add(bytes);
        const declared = number(value(ctx, value(ctx, bytes.dict, "Params"), "Size"));
        const supported = (!declared || declared <= cap) && bytes.getContents().length <= cap &&
            ["", "FlateDecode"].includes(streamFilter(bytes)) && !value(ctx, bytes.dict, "DecodeParms");
        const clean = (text(value(ctx, spec, "UF")) || text(value(ctx, spec, "F")) || fallback).slice(0, 400);
        result.push({ record: {
            key: "file-" + (result.length + 1), name: clean,
            details: (name(value(ctx, bytes.dict, "Subtype")) || "Embedded file").slice(0, 100) +
                (supported ? "" : " · Unsupported size or encoding"), supported, bytes: declared > 0 ? declared : undefined,
        }, item: bytes });
    }
    const root = value(ctx, value(ctx, doc.catalog, "Names"), "EmbeddedFiles");
    walkNames(ctx, root, append, { seen: new Set(), nodes: 0, count: 0, limit: 1500 });
    for (const page of pages) for (const ref of list(doc.getPage(page - 1).node.Annots())) {
        if (result.length >= maxRows) break;
        const annotation = resolve(ctx, ref);
        if (name(value(ctx, annotation, "Subtype")) === "FileAttachment") append("attachment", value(ctx, annotation, "FS"));
    }
    return result;
}

function details(doc, selected) {
    const ctx = doc.context;
    const info = resolve(ctx, ctx.trailerInfo.Info);
    const rows = [];
    function row(type, page, label, content) {
        if (rows.length < maxRows) rows.push({ type, page, name: label.slice(0, 190), value: content.slice(0, 4000) });
    }
    if (info instanceof p.PDFDict) for (const [property, data] of info.entries().slice(0, 40)) {
        const resolved = resolve(ctx, data);
        const metadata = text(resolved) || (resolved instanceof p.PDFNumber ? resolved.asString() : "");
        if (metadata) row("Metadata", null, name(property), metadata);
    }
    const xmp = value(ctx, doc.catalog, "Metadata");
    if (xmp instanceof p.PDFRawStream) {
        try {
            if (xmp.getContents().length > 256 * 1024 || value(ctx, xmp.dict, "DecodeParms")) throw new Error();
            row("Metadata", null, "XMP packet", new TextDecoder().decode(decodeInspectionStream(xmp, 64 * 1024)));
        } catch { row("Metadata", null, "XMP packet", "Unavailable or exceeds 64 KiB."); }
    }
    const pageRefs = new Map(doc.getPages().map((page, i) => [page.ref, i + 1]));
    const pageNodes = new Map(doc.getPages().map((page, i) => [page.node, i + 1]));
    const named = new Map();
    walkNames(ctx, value(ctx, value(ctx, doc.catalog, "Names"), "Dests"),
        (n, dest) => { named.set(n, dest); }, { seen: new Set(), nodes: 0, count: 0, limit: 1500 });
    const legacy = value(ctx, doc.catalog, "Dests");
    function dest(node, depth = 0) {
        if (depth > 3) return undefined;
        if (node instanceof p.PDFArray) {
            const ref = node.get(0);
            const target = resolve(ctx, ref);
            const index = number(target);
            return pageRefs.get(ref) || pageNodes.get(target) || (Number.isInteger(index) && index >= 0 && index < pageRefs.size ? index + 1 : undefined);
        }
        if (node instanceof p.PDFDict) return dest(value(ctx, node, "D"), depth + 1);
        const n = text(node);
        return n ? dest(named.get(n) ?? value(ctx, legacy, n), depth + 1) : undefined;
    }
    function target(node) {
        const action = value(ctx, node, "A");
        const kind = name(value(ctx, action, "S"));
        if (kind === "URI") return { target: text(value(ctx, action, "URI")), uri: true };
        if (kind && kind !== "GoTo") return { target: "Blocked external action" };
        const page = dest(value(ctx, node, "Dest") ?? value(ctx, action, "D"));
        return { page, target: page ? "Internal page " + page : "Broken or unavailable destination" };
    }
    const seen = new Set();
    function outlines(node, depth) {
        if (depth > 14) return;
        let item = value(ctx, node, "First");
        while (item instanceof p.PDFDict && !seen.has(item) && rows.length < maxRows) {
            seen.add(item);
            const link = target(item);
            row(link.uri ? "BookmarkUri" : "Bookmark", link.page, "› ".repeat(depth) + (text(value(ctx, item, "Title")) || "Untitled"), link.target);
            outlines(item, depth + 1);
            item = value(ctx, item, "Next");
        }
    }
    outlines(value(ctx, doc.catalog, "Outlines"), 0);
    for (const page of selected) for (const ref of list(doc.getPage(page - 1).node.Annots())) {
        if (rows.length >= maxRows) break;
        const item = resolve(ctx, ref);
        if (name(value(ctx, item, "Subtype")) !== "Link") continue;
        const link = target(item);
        row(link.uri ? "LinkUri" : "Link", page, text(value(ctx, item, "Contents")) || "Page link", link.target);
    }
    return rows;
}

function rawSamples(stream, info) {
    const { width, height, channels, pred } = info;
    const stride = width * channels;
    const padded = pred >= 10 ? stride + 1 : stride;
    const data = decodeInspectionStream(stream, padded * height);
    if (data.length !== padded * height) throw new Error("Image samples do not match the embedded dimensions.");
    if (pred < 10) return data;
    const out = new Uint8Array(stride * height);
    for (let row = 0; row < height; row++) {
        const type = data[row * padded];
        if (type > 4) throw new Error("Unsupported PNG predictor in PDF.");
        for (let i = 0; i < stride; i++) {
            const offset = row * stride + i;
            const left = i >= channels ? out[offset - channels] : 0;
            const up = row ? out[offset - stride] : 0;
            const corner = row && i >= channels ? out[offset - stride - channels] : 0;
            let adjustment = 0;
            if (type === 1) adjustment = left;
            else if (type === 2) adjustment = up;
            else if (type === 3) adjustment = (left + up) >> 1;
            else if (type === 4) {
                const prediction = left + up - corner;
                const a = Math.abs(prediction - left), b = Math.abs(prediction - up), c = Math.abs(prediction - corner);
                adjustment = a <= b && a <= c ? left : b <= c ? up : corner;
            }
            out[offset] = data[row * padded + 1 + i] + adjustment;
        }
    }
    return out;
}

async function exportImage(asset, jpeg) {
    if (typeof OffscreenCanvas === "undefined") throw new Error("This browser cannot encode extracted images.");
    const { width, height, channels, filter, mask, maskInfo } = asset.info;
    const canvas = new OffscreenCanvas(width, height);
    const ctx = canvas.getContext("2d", { alpha: true });
    if (!ctx) throw new Error("Could not start this browser's image encoder.");
    const alpha = mask && maskInfo ? rawSamples(mask, maskInfo) : null;
    if (filter === "DCTDecode") {
        const raw = asset.item.getContents();
        // Check the JPEG's own dimensions before a browser decoder can allocate its raster.
        const { inspectImageBytes } = await import("./image-metadata.mjs");
        const jpegInfo = inspectImageBytes(raw);
        if (jpegInfo.width !== width || jpegInfo.height !== height)
            throw new Error("The embedded JPEG dimensions do not match the PDF image record.");
        const bitmap = await createImageBitmap(new Blob([raw], { type: "image/jpeg" }), { imageOrientation: "none" });
        try { ctx.drawImage(bitmap, 0, 0, width, height); }
        finally { bitmap.close(); }
    }
    const pixels = filter === "DCTDecode" ? ctx.getImageData(0, 0, width, height) : ctx.createImageData(width, height);
    const samples = filter === "DCTDecode" ? null : rawSamples(asset.item, asset.info);
    for (let i = 0; i < width * height; i++) {
        const at = i * 4;
        const input = i * channels;
        const opacity = alpha ? alpha[Math.floor(Math.floor(i / width) * maskInfo.height / height) * maskInfo.width +
            Math.floor(i % width * maskInfo.width / width)] : 255;
        for (let color = 0; color < 3; color++) {
            const channel = samples ? samples[input + (channels > 1 ? color : 0)] : pixels.data[at + color];
            pixels.data[at + color] = jpeg ? Math.round((channel * opacity + 255 * (255 - opacity)) / 255) : channel;
        }
        pixels.data[at + 3] = jpeg ? 255 : opacity;
    }
    ctx.putImageData(pixels, 0, 0);
    const blob = await canvas.convertToBlob({ type: jpeg ? "image/jpeg" : "image/png", quality: .9 });
    if (blob.size > cap) throw new Error("The image cannot be exported within 8 MiB. Try JPG or another image.");
    return new Uint8Array(await blob.arrayBuffer());
}

export async function inspectionJob(bytes, request) {
    if (!bytes?.byteLength || bytes.byteLength > 20 * 1024 * 1024) throw new Error("Choose a PDF of 20 MiB or less.");
    const doc = await p.PDFDocument.load(bytes, { updateMetadata: false });
    if (request.mode === "Publishing") return publishingJob(doc, request, decodeInspectionStream);
    if (request.mode === "Details") return { details: details(doc, request.pages) };
    const found = request.mode === "Images" ? imageInventory(doc, request.pages) : attachmentInventory(doc, request.pages);
    if (!request.keys) return { assets: found.map(item => item.record) };
    let size = 0;
    const parts = [];
    for (const wanted of request.keys) {
        const asset = found.find(item => item.record.key === wanted);
        if (!asset?.record.supported) throw new Error("A selected item is no longer available.");
        const image = request.mode === "Images";
        const bytes = image ? await exportImage(asset, request.jpeg) : decodeInspectionStream(asset.item, cap);
        size += bytes.length;
        if (size > 24 * 1024 * 1024) throw new Error("The export exceeds 24 MiB. Select fewer files.");
        parts.push({ name: image ? wanted + (request.jpeg ? ".jpg" : ".png") : asset.record.name, bytes });
    }
    return { parts };
}

if (typeof WorkerGlobalScope !== "undefined" && self instanceof WorkerGlobalScope) {
    self.onmessage = async ({ data }) => {
        try {
            const result = await inspectionJob(data.bytes, data.request);
            const transfers = result.parts?.map(item => item.bytes.buffer) ?? [];
            self.postMessage(result, [...new Set(transfers)]);
        } catch (error) {
            self.postMessage({ error: error?.message?.length < 200 ? error.message : "Could not inspect this PDF." });
        }
    };
}
