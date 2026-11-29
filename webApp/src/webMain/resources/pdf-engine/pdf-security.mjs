import { PDFArray, PDFDict, PDFDocument, PDFName, PDFRawStream, PDFRef, degrees, rgb } from "./vendor/pdf-lib.mjs";
import { inspectImageBytes } from "./image-metadata.mjs";

const key = PDFName.of;
const actionTypes = new Set(["GoTo", "GoToR", "GoToE", "Launch", "Thread", "URI", "Sound", "Movie", "Hide",
    "Named", "SubmitForm", "ResetForm", "ImportData", "JavaScript", "SetOCGState", "Rendition", "Trans", "GoTo3DView"]);

export async function secureRasterDocument(rasters) {
    if (!Array.isArray(rasters) || rasters.length < 1 || rasters.length > 30) throw new Error("security-raster-limit");
    const document = await PDFDocument.create({ updateMetadata: false });
    for (const { width, height, jpeg } of rasters) {
        if (![width, height].every(size => Number.isFinite(size) && size >= 1 && size <= 14400)) {
            throw new Error("unsupported-security");
        }
        const metadata = inspectImageBytes(new Uint8Array(jpeg));
        if (metadata.type !== "image/jpeg" || Math.max(metadata.width, metadata.height) > 1801) throw new Error("unsupported-security");
        const image = await document.embedJpg(jpeg);
        const page = document.addPage([width, height]);
        page.drawImage(image, { x: 0, y: 0, width, height });
        // PDF-lib creates an empty Annots array when normalizing a new page.
        page.node.delete(key("Annots"));
    }
    return finish(document, parsed => {
        if (parsed.catalog.keys().some(name => ![key("Type"), key("Pages"), key("Version")].includes(name))) return false;
        return parsed.getPages().every(page => {
            const resources = page.node.Resources();
            const fonts = resources?.lookup(key("Font"));
            const images = resources?.lookup(key("XObject"));
            return !page.node.has(key("Annots")) && (!fonts || fonts.keys().length === 0) &&
                images instanceof PDFDict && images.keys().length === 1;
        });
    });
}

function applySanitize(document, options, write) {
    const { context } = document;
    let changes = 0;
    if (options.metadata && context.trailerInfo.Info !== undefined) {
        changes++;
        if (write) delete context.trailerInfo.Info;
    }
    const pending = [document.catalog];
    const visited = new Set();
    const push = item => {
        const node = context.lookup(item);
        if (node instanceof PDFRawStream || node instanceof PDFDict || node instanceof PDFArray) pending.push(node);
    };
    while (pending.length) {
        const object = pending.pop();
        if (visited.has(object)) continue;
        visited.add(object);
        if (visited.size > 150000) throw new Error("limit-exceeded");
        if (object instanceof PDFArray) {
            object.asArray().forEach(push);
            continue;
        }
        const node = object instanceof PDFRawStream ? object.dict : object;
        const type = (name) => node.get(key(name))?.decodeText?.();
        const remove = (name) => {
            if (node.has(key(name))) {
                changes++;
                if (write) node.delete(key(name));
            }
        };
        if (options.metadata) remove("Metadata");
        if (options.attachments) {
            for (const name of ["EmbeddedFiles", "AF", "EF", "RF", "Collection"]) remove(name);
            const annotations = node.lookup(key("Annots"));
            if (annotations instanceof PDFArray) {
                const retained = annotations.asArray().filter(ref => {
                    const item = context.lookup(ref);
                    return !(item instanceof PDFDict && item.get(key("Subtype")) === key("FileAttachment"));
                });
                changes += annotations.size() - retained.length;
                if (write && retained.length !== annotations.size()) node.set(key("Annots"), context.obj(retained));
            }
            if (["RichMedia", "Screen", "Movie", "Sound"].includes(type("Subtype")) || type("Type") === "EmbeddedFile") {
                throw new Error("unsupported-security");
            }
        }
        if (options.actions) {
            if (node.has(key("XFA"))) throw new Error("unsupported-security");
            for (const name of ["OpenAction", "AA", "JavaScript", "JS"]) remove(name);
            const action = node.lookup(key("A"));
            if (action instanceof PDFDict && actionTypes.has(action.get(key("S"))?.decodeText?.())) remove("A");
            if (actionTypes.has(type("S"))) { remove("S"); remove("Next"); }
        }
        node.values().forEach(push);
    }
    return changes;
}

function purgeUnreachable(context) {
    const pending = Object.values(context.trailerInfo), references = new Set(), seen = new Set();
    while (pending.length) {
        let value = pending.pop();
        if (value instanceof PDFRef) {
            if (references.has(value)) continue;
            references.add(value);
            value = context.lookup(value);
        }
        if (!value || seen.has(value)) continue;
        seen.add(value);
        if (seen.size > 200000) throw new Error("limit-exceeded");
        if (value instanceof PDFRawStream) pending.push(value.dict);
        else if (value instanceof PDFDict) for (const entry of value.values()) pending.push(entry);
        else if (value instanceof PDFArray) for (const entry of value.asArray()) pending.push(entry);
    }
    for (const [reference] of context.enumerateIndirectObjects()) {
        if (!references.has(reference)) context.delete(reference);
    }
}

export async function sanitizePdf(document, options) {
    if (!(options.metadata || options.attachments || options.actions)) throw new Error("invalid-selection");
    applySanitize(document, options, true);
    purgeUnreachable(document.context);
    return finish(document, parsed => applySanitize(parsed, options, false) === 0);
}

function pageGeometry(page) {
    const media = page.getMediaBox(), crop = page.getCropBox();
    const x = Math.max(media.x, crop.x), y = Math.max(media.y, crop.y);
    const w = Math.min(media.x + media.width, crop.x + crop.width) - x;
    const h = Math.min(media.y + media.height, crop.y + crop.height) - y;
    const rotation = ((page.getRotation().angle % 360) + 360) % 360;
    const unit = page.node.lookup(key("UserUnit"))?.asNumber?.() ?? 1;
    if (![x, y, w, h].every(Number.isFinite) || w < 1 || h < 1 || w > 14400 || h > 14400 || rotation % 90 || unit !== 1) {
        throw new Error("unsupported-security");
    }
    const rotated = rotation % 180 !== 0;
    const width = rotated ? h : w, height = rotated ? w : h;
    const point = (xx, yy) => {
        if (rotation === 90) return [x + w - yy, y + xx];
        if (rotation === 180) return [x + w - xx, y + h - yy];
        if (rotation === 270) return [x + yy, y + h - xx];
        return [x + xx, y + yy];
    };
    return { rotation, width, height, point };
}

export async function visibleSignature(document, options, image) {
    let asset;
    if (options.image) {
        if (!image || image.byteLength > 8 * 1024 * 1024) throw new Error("invalid-selection");
        const metadata = inspectImageBytes(new Uint8Array(image));
        if (metadata.width * metadata.height > 12000000) throw new Error("limit-exceeded");
        asset = await (metadata.type === "image/png" ? document.embedPng(image) : document.embedJpg(image));
    }
    const pages = document.getPages();
    for (const [pageNumber, coords] of options.marks) {
        const page = pages[pageNumber - 1];
        if (!page) throw new Error("invalid-selection");
        const { rotation, width, height, point } = pageGeometry(page);
        if (asset) {
            const [[x1, y1], [x2, y2]] = coords;
            const scale = Math.min(Math.abs(x1 - x2) * width / asset.width, Math.abs(y1 - y2) * height / asset.height);
            const [x, y] = point(Math.min(x1, x2) * width, (1 - Math.max(y1, y2)) * height);
            page.drawImage(asset, { x, y, width: asset.width * scale, height: asset.height * scale, rotate: degrees(rotation) });
        } else {
            let previous;
            for (const [x, y] of coords) {
                const current = point(x * width, (1 - y) * height);
                if (previous) page.drawLine({ start: { x: previous[0], y: previous[1] }, end: { x: current[0], y: current[1] },
                    thickness: 2, color: rgb(.08, .16, .36) });
                previous = current;
            }
        }
    }
    return finish(document, () => true);
}

async function finish(document, validate) {
    const output = await document.save({ addDefaultPage: false, updateFieldAppearances: false });
    if (output.byteLength > 40 * 1024 * 1024) throw new Error("limit-exceeded");
    const parsed = await PDFDocument.load(output, { updateMetadata: false });
    if (parsed.getPageCount() !== document.getPageCount() || !validate(parsed)) throw new Error("processing-failed");
    return output;
}
