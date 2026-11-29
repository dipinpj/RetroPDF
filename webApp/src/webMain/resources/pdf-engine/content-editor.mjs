import { PDFArray, PDFDict, PDFHexString, PDFName, PDFRawStream, PDFString, degrees, rgb } from "./vendor/pdf-lib.mjs";

import { applySimpleBlock, inspectSimpleBlocks, sharedContentStreams } from "./simple-content.mjs";

const key = PDFName.of;
const fields = ["Title", "Author", "Subject", "Keywords"];
const unsupported = () => { throw new Error("unsupported-content-edit"); };
const dict = (node, name) => node?.lookupMaybe(key(name), PDFDict);
const array = (node, name) => node?.lookupMaybe(key(name), PDFArray);
const kind = (node, name) => node?.get(key(name))?.asString?.();
const str = (node, name) => {
    const value = node?.lookup(key(name));
    return value instanceof PDFHexString || value instanceof PDFString ? value.decodeText() : "";
};
const members = list => list?.asArray() ?? [];

function siblings(parent) {
    const values = [], seen = new Set();
    for (let ref = parent.get(key("First")); ref;) {
        const node = parent.context.lookup(ref);
        if (!(node instanceof PDFDict) || seen.has(node) || values.length >= 500) unsupported();
        seen.add(node);
        values.push(ref);
        ref = node.get(key("Next"));
    }
    return values;
}

function bookmarks(document) {
    const root = dict(document.catalog, "Outlines");
    const values = [], seen = new Set();
    function visit(parent, depth) {
        if (depth > 24) unsupported();
        for (const ref of siblings(parent)) {
            const node = document.context.lookup(ref);
            if (seen.has(node) || values.length >= 500) unsupported();
            seen.add(node);
            values.push({ node, parent, depth });
            if (node.has(key("First"))) visit(node, depth + 1);
        }
    }
    if (root) visit(root, 0);
    return values;
}

function moveBookmark({ node, parent }, up) {
    const refs = siblings(parent);
    const index = refs.findIndex(ref => parent.context.lookup(ref) === node);
    if (index < 0) unsupported();
    const other = index + (up ? -1 : 1);
    if (other < 0 || other >= refs.length) return;
    [refs[index], refs[other]] = [refs[other], refs[index]];
    parent.set(key("First"), refs[0]);
    parent.set(key("Last"), refs.at(-1));
    refs.forEach((ref, position) => {
        const entry = parent.context.lookup(ref);
        for (const [name, adjacent] of [["Prev", position - 1], ["Next", position + 1]]) {
            if (refs[adjacent] === undefined) entry.delete(key(name));
            else entry.set(key(name), refs[adjacent]);
        }
    });
}

function supportedLink(node) {
    if (!(node instanceof PDFDict) || kind(node, "Subtype") !== "/Link" || node.has(key("AA"))) return false;
    if (!node.has(key("A"))) return node.has(key("Dest"));
    const action = dict(node, "A");
    return ["/URI", "/GoTo"].includes(kind(action, "S")) && !action.has(key("Next"));
}

function safeUrl(value) {
    if (!/^https?:\/\/[^\s/@?#\\]+(?:[/?#]|$)/i.test(value) || /[^\x21-\x7e]|\\/.test(value)) return false;
    try { const url = new URL(value); return !!url.hostname && !url.username && !url.password; }
    catch { return false; }
}

function namedDestination(document, name) {
    const context = document.context;
    const pages = document.getPages();
    function target(value) {
        let dest = context.lookup(value);
        if (dest instanceof PDFDict) dest = context.lookup(dest.get(key("D")));
        return dest instanceof PDFArray && pages.some(page => page.node === context.lookup(dest.get(0)));
    }
    const legacy = dict(document.catalog, "Dests");
    if (legacy && target(legacy.get(key(name)))) return true;
    const names = dict(dict(document.catalog, "Names"), "Dests");
    const pending = names ? [names] : [];
    const seen = new Set();
    while (pending.length) {
        const node = pending.pop();
        if (!(node instanceof PDFDict) || seen.has(node)) continue;
        seen.add(node);
        if (seen.size > 500) unsupported();
        const values = members(array(node, "Names"));
        for (let index = 0; index + 1 < values.length; index += 2) {
            const label = context.lookup(values[index]);
            if (label?.decodeText?.() === name && target(values[index + 1])) return true;
        }
        pending.push(...members(array(node, "Kids")).map(ref => context.lookup(ref)));
    }
    return false;
}

function linkTarget(document, node) {
    const action = dict(node, "A");
    const uri = str(action, "URI");
    if (uri) return safeUrl(uri) ? uri : "";
    const dest = document.context.lookup(action?.get(key("D")) ?? node.get(key("Dest")));
    if (dest instanceof PDFArray) {
        const page = document.getPages().findIndex(item => item.node === document.context.lookup(dest.get(0)));
        return page >= 0 ? `#${page + 1}` : "";
    }
    const label = dest?.decodeText?.();
    return (label && /^[A-Za-z0-9_. -]{1,120}$/.test(label)) ? "@" + label : "";
}

function layerState(document) {
    const properties = dict(document.catalog, "OCProperties");
    const config = dict(properties, "D");
    const groups = members(array(properties, "OCGs"));
    if (!config || !groups.length) return { config: undefined, items: [] };
    if (groups.length > 500) unsupported();
    if (config.has(key("AS"))) return { config, items: [] };
    const context = document.context;
    const contains = (list, node) => members(list).some(ref => context.lookup(ref) === node);
    const items = groups.flatMap((ref, id) => {
        const node = context.lookup(ref);
        if (!(node instanceof PDFDict) || kind(node, "Type") !== "/OCG" ||
            contains(array(config, "Locked"), node) ||
            members(array(config, "RBGroups")).some(group => contains(context.lookup(group), node))) return [];
        const value = contains(array(config, "ON"), node) ? "on" :
            contains(array(config, "OFF"), node) || kind(config, "BaseState") === "/OFF" ? "off" :
            kind(config, "BaseState") === "/Unchanged" ? "" : "on";
        return [{ ref, node, id, value, label: str(node, "Name").slice(0, 160) || `Layer ${id + 1}` }];
    });
    return { config, items };
}

export function inspectContent(document) {
    const links = [];
    for (const [index, page] of document.getPages().entries()) {
        const list = members(array(page.node, "Annots"));
        for (const [id, ref] of list.entries()) {
            const node = document.context.lookup(ref);
            if (!supportedLink(node)) continue;
            links.push({ id, label: `Page ${index + 1} · Link ${id + 1}`, page: index + 1, value: linkTarget(document, node) });
            if (links.length >= 500) break;
        }
        if (links.length >= 500) break;
    }
    let outline = [], layers = [];
    try {
        outline = bookmarks(document).map(({ node, depth }, id) => ({
            id, depth, label: str(node, "Title").slice(0, 160) || "Untitled bookmark"
        }));
    } catch {}
    try { layers = layerState(document).items.map(({ id, label, value }) => ({ id, label, value })); } catch {}
    const info = document.context.lookup(document.context.trailerInfo.Info);
    return {
        links, bookmarks: outline, layers, blocks: inspectSimpleBlocks(document), metadata: [...fields.map(field => str(info, field).slice(0, 500)), str(document.catalog, "Lang").slice(0, 63)],
        xmp: document.catalog.has(key("Metadata")),
    };
}

function applyMetadata(document, values, xmp) {
    const { context, catalog } = document;
    if (catalog.has(key("Metadata"))) {
        const stream = catalog.lookup(key("Metadata"));
        if (!(stream instanceof PDFRawStream) || stream.dict.has(key("Filter")) || stream.getContentsSize() > 128 * 1024) unsupported();
        const old = new TextDecoder("utf-8", { fatal: true }).decode(stream.getContents());
        const bodyStart = xmp.indexOf("</rdf:Description>");
        const headerEnd = xmp.indexOf('rdf:about="">') + 'rdf:about="">'.length;
        if (!old.startsWith(xmp.slice(0, headerEnd)) || !old.endsWith(xmp.slice(bodyStart))) unsupported();
        const body = old.slice(headerEnd, old.length - (xmp.length - bodyStart));
        const removable = /<dc:title><rdf:Alt><rdf:li xml:lang="x-default">[^<]*<\/rdf:li><\/rdf:Alt><\/dc:title>|<dc:creator><rdf:Seq><rdf:li>[^<]*<\/rdf:li><\/rdf:Seq><\/dc:creator>|<dc:description><rdf:Alt><rdf:li xml:lang="x-default">[^<]*<\/rdf:li><\/rdf:Alt><\/dc:description>|<pdf:Keywords>[^<]*<\/pdf:Keywords>|<dc:language><rdf:Bag><rdf:li>[^<]*<\/rdf:li><\/rdf:Bag><\/dc:language>/g;
        if (body.replace(removable, "")) unsupported();
    }
    let info = context.lookup(context.trailerInfo.Info);
    if (!(info instanceof PDFDict)) {
        info = context.obj({});
        context.trailerInfo.Info = context.register(info);
    }
    if (values.length === 5) {
        if (values[4]) catalog.set(key("Lang"), PDFHexString.fromText(values[4]));
        else catalog.delete(key("Lang"));
    }
    if (values[0].trim()) {
        let prefs = catalog.lookup(key("ViewerPreferences"));
        if (!(prefs instanceof PDFDict)) {
            prefs = context.obj({});
            catalog.set(key("ViewerPreferences"), prefs);
        }
        prefs.set(key("DisplayDocTitle"), context.obj(true));
    }
    fields.forEach((field, index) => {
        if (!values[index].trim()) info.delete(key(field));
        else info.set(key(field), PDFHexString.fromText(values[index]));
    });
    catalog.set(key("Metadata"), context.register(context.stream(new TextEncoder().encode(xmp), { Type: "Metadata", Subtype: "XML" })));
}

export async function applyContent(document, plan, geometry, asset, loadFont, userPoint) {
    const { context } = document;
    const pages = document.getPages();
    const outline = plan.some(edit => edit.operation.startsWith("Bookmark")) ? bookmarks(document) : [];
    const layers = plan.some(edit => edit.operation === "Layer") ? layerState(document) : { items: [] };
    const font = plan.some(edit => edit.operation === "Text") ? await loadFont(document) : undefined;
    const glyphs = font ? new Set(font.getCharacterSet()) : null;
    const shared = plan.some(edit => edit.operation === "SimpleBlock") ? sharedContentStreams(document) : new Set();
    const ordered = [...plan.filter(edit => edit.operation === "SimpleBlock"), ...plan.filter(edit => edit.operation !== "SimpleBlock")];
    for (const edit of ordered) {
        const value = edit.values[0];
        const page = pages[edit.page - 1];
        switch (edit.operation) {
            case "SimpleBlock":
                applySimpleBlock(page, edit, shared, geometry[edit.page - 1], asset);
                break;
            case "BookmarkRename":
            case "BookmarkMove": {
                const bookmark = outline[edit.id];
                if (!bookmark) unsupported();
                if (edit.operation === "BookmarkRename") bookmark.node.set(key("Title"), PDFHexString.fromText(value));
                else moveBookmark(bookmark, value === "up");
                break;
            }
            case "Metadata":
                applyMetadata(document, edit.values, edit.xmp);
                break;
            case "Layer": {
                const layer = layers.items.find(item => item.id === edit.id);
                if (!layer) unsupported();
                for (const name of ["ON", "OFF"]) {
                    const refs = members(array(layers.config, name)).filter(ref => context.lookup(ref) !== layer.node);
                    if ((name === "ON") === (value === "on")) refs.push(layer.ref);
                    layers.config.set(key(name), context.obj(refs));
                }
                break;
            }
            case "Link":
            case "LinkEdit": {
                const previous = array(page.node, "Annots");
                let link;
                if (edit.operation === "LinkEdit") {
                    link = context.lookup(previous?.get(edit.id));
                    if (!supportedLink(link)) unsupported();
                } else link = context.obj({ Type: "Annot", Subtype: "Link", P: page.ref, Rect: edit.rect, Border: [0, 0, 0] });
                link.delete(key("A"));
                link.delete(key("Dest"));
                if (/^#\d+$/.test(value) && pages[Number(value.slice(1)) - 1]) {
                    link.set(key("Dest"), context.obj([pages[Number(value.slice(1)) - 1].ref, "Fit"]));
                } else if (value.startsWith("@")) {
                    const name = value.slice(1);
                    if (!namedDestination(document, name)) unsupported();
                    link.set(key("Dest"), PDFHexString.fromText(name));
                } else if (safeUrl(value)) {
                    link.set(key("A"), context.obj({ S: "URI", URI: PDFString.of(value) }));
                } else throw new Error("invalid-selection");
                if (edit.operation === "Link") {
                    const list = previous ? previous.clone(context) : context.obj([]);
                    list.push(context.register(link));
                    page.node.set(key("Annots"), list);
                }
                break;
            }
            case "Text":
            case "Image": {
                const box = geometry[edit.page - 1];
                const [x, y, width, height] = edit.placement;
                const rotate = degrees(box[4]);
                if (edit.operation === "Text") {
                    if ([...value].some(c => !glyphs.has(c.codePointAt(0)))) throw new Error("watermark-glyph");
                    const ascent = font.heightAtSize(edit.size, { descender: false });
                    if (font.widthOfTextAtSize(value, edit.size) > width || font.heightAtSize(edit.size) > height) throw new Error("watermark-fit");
                    const [left, bottom] = userPoint(box, x, y + height - ascent);
                    page.drawText(value, { x: left, y: bottom, size: edit.size, rotate, font, color: rgb(...edit.color) });
                } else {
                    const [left, bottom] = userPoint(box, x, y);
                    const scale = Math.min(width / asset.width, height / asset.height);
                    page.drawImage(asset, { x: left, y: bottom, width: asset.width * scale, height: asset.height * scale, rotate });
                }
                break;
            }
            default: unsupported();
        }
    }
}
