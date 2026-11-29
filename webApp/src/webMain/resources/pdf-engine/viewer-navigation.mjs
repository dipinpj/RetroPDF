export function viewerUrl(value) {
    if (typeof value !== "string" || !/^https?:\/\//i.test(value) || value.length > 1500 || /[\s\\\x00-\x1f\x7f]/.test(value)) return null;
    try {
        const url = new URL(value);
        return url.hostname && !url.username && !url.password && ["http:", "https:"].includes(url.protocol) ? url.href : null;
    } catch { return null; }
}

export function viewerSpread(page, count, spread, cover) {
    if (!spread || count < 2 || cover && page === 1) return [page];
    const offset = cover ? 2 : 1;
    const start = offset + Math.floor((page - offset) / 2) * 2;
    return start < count ? [start, start + 1] : [start];
}

const normalize = value => value.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

function toViewerPoint(viewport, x, y) {
    const [a, b, c, d, e, f] = viewport.transform;
    return [a*x + c*y + e, b*x + d*y + f];
}

export async function viewerTarget(doc, destination) {
    try {
        let location = destination;
        if (typeof location === "string") location = await doc.getDestination(location);
        if (!Array.isArray(location) || !location.length) return null;
        const entry = location[0];
        const page = (Number.isInteger(entry) ? entry : await doc.getPageIndex(entry)) + 1;
        return page >= 1 && page <= doc.numPages ? page : null;
    } catch { return null; }
}

export async function viewerText(page, signal, cap = 24000) {
    const viewport = page.getViewport({ scale: 1 });
    const stream = page.streamTextContent().getReader();
    const close = () => stream.cancel().catch(() => {});
    signal.addEventListener("abort", close, { once: true });
    let text = "";
    const boxes = [];
    let limited = false;
    const append = (value, box) => {
        const clean = /\s/.test(value) ? " " : value;
        if (clean === " " && (!text || text.endsWith(" "))) return;
        text += clean;
        for (let i = 0; i < clean.length; i++) boxes.push(box);
    };
    try {
        while (!signal.aborted && !limited) {
            const chunk = await stream.read();
            if (chunk.done) break;
            for (const item of chunk.value.items) {
                if (typeof item.str !== "string") continue;
                if (text.length + item.str.length > cap) { limited = true; break; }
                const [a,b,,,x,y] = item.transform;
                const length = Math.hypot(a,b) || 1;
                const ux = a / length, uy = b / length;
                const letters = [...item.str];
                const width = item.width / Math.max(1, letters.length);
                letters.forEach((letter, index) => {
                    const end = index + 1;
                    const left = x + ux * width * index, right = x + ux * width * end;
                    const top = y + uy * width * index, bottom = y + uy * width * end;
                    const corners = [toViewerPoint(viewport, left, top), toViewerPoint(viewport, right, bottom),
                        toViewerPoint(viewport, left - uy * item.height, top + ux * item.height),
                        toViewerPoint(viewport, right - uy * item.height, bottom + ux * item.height)];
                    const l = Math.min(...corners.map(point => point[0])), r = Math.max(...corners.map(point => point[0]));
                    const t = Math.min(...corners.map(point => point[1])), b = Math.max(...corners.map(point => point[1]));
                    const box = [l / viewport.width, t / viewport.height,
                        Math.max(.002, (r - l) / viewport.width), Math.max(.005, (b - t) / viewport.height)];
                    for (const character of normalize(letter)) append(character, box);
                });
                // PDF.js emits explicit spaces between text items on the same line.
                if (item.hasEOL) append(" ", null);
            }
        }
    } finally {
        signal.removeEventListener("abort", close);
        await close();
        stream.releaseLock();
    }
    return { text, boxes, limited };
}

export async function viewerPageText(page, signal) {
    const stream = page.streamTextContent().getReader();
    const stop = () => stream.cancel().catch(() => {});
    signal.addEventListener("abort", stop, { once: true });
    let text = "";
    try {
        while (!signal.aborted && text.length < 24000) {
            const chunk = await stream.read();
            if (chunk.done) break;
            for (const item of chunk.value.items) {
                if (typeof item.str === "string") text += item.str + (item.hasEOL ? "\n" : "");
                if (text.length >= 24000) break;
            }
        }
        return text.slice(0, 24000);
    } finally {
        signal.removeEventListener("abort", stop);
        await stop();
        stream.releaseLock();
    }
}

export async function searchViewer(doc, request, signal) {
    const query = normalize(request.trim()).replace(/\s+/g, " ");
    const hits = [];
    let hasText = false;
    let limited = doc.numPages > 300, total = 0;
    if (!query) return { hits, hasText, limited };
    for (let number = 1; number <= Math.min(300, doc.numPages) && !signal.aborted; number++) {
        const page = await doc.getPage(number);
        const found = await viewerText(page, signal);
        if (signal.aborted) break;
        limited ||= found.limited;
        hasText ||= Boolean(found.text.trim());
        total += found.text.length;
        if (total > 600000) { limited = true; break; }
        for (let start = found.text.indexOf(query); start >= 0; start = found.text.indexOf(query, start + query.length)) {
            const end = start + query.length;
            hits.push({ page: number, boxes: found.boxes.slice(start, end).filter(Boolean),
                excerpt: found.text.slice(Math.max(0,start - 24), end + 42) });
            if (hits.length === 200) return { hits, hasText, limited: true };
        }
    }
    return { hits, hasText, limited };
}

export async function viewerBookmarks(doc) {
    const results = [];
    const outline = await doc.getOutline();
    function collect(items, depth) {
        if (!items || depth > 12) return;
        for (const item of items) {
            if (results.length >= 150) break;
            const url = viewerUrl(item.unsafeUrl || item.url);
            if (url || item.dest) results.push({ title: item.title?.slice(0, 180) || "Bookmark", depth, url, dest: item.dest });
            collect(item.items, depth + 1);
        }
    }
    collect(outline, 0);
    return results;
}

export async function viewerAnnotations(page) {
    const viewport = page.getViewport({ scale: 1 });
    return (await page.getAnnotations({ intent: "display" })).filter(item => item.subtype === "Link").slice(0,120)
        .flatMap(item => {
            const url = viewerUrl(item.unsafeUrl || item.url);
            if (!url && !item.dest) return [];
            let box;
            if (Array.isArray(item.rect) && item.rect.length === 4) {
                const [left, bottom, right, top] = item.rect;
                const [x,y] = toViewerPoint(viewport, left, bottom);
                const [z,w] = toViewerPoint(viewport, right, top);
                box = [Math.min(x,z)/viewport.width, Math.min(y,w)/viewport.height,
                    Math.abs(x-z)/viewport.width, Math.abs(y-w)/viewport.height];
            }
            return [{ url, dest: item.dest, box }];
        });
}

export function printViewer(doc, title, fallback) {
    if (!doc || doc.numPages > 30) { fallback("For PDFs over 30 pages, open the PDF in a new tab to print."); return; }
    const popup = window.open("", "_blank");
    if (!popup) { fallback("Allow popups or open the PDF in a new tab to print."); return; }
    popup.opener = null;
    const output = popup.document;
    output.title = title;
    const style = output.createElement("style");
    style.textContent = "body{margin:0;font:16px system-ui;background:#eee}section{display:grid;place-items:center;page-break-after:always}section:last-child{page-break-after:auto}canvas{display:block;background:white;width:min(92vw,950px);height:auto;margin:8px}header{padding:12px;position:sticky;top:0;background:white}button{padding:8px}@page{margin:10mm}@media print{header{display:none}body{background:white}section{height:92vh;break-inside:avoid}canvas{object-fit:contain;max-width:100%;max-height:100%;margin:0}}";
    output.head.append(style);
    const header = output.createElement("header");
    const label = output.createElement("span");
    label.textContent = "Preparing print preview… ";
    const print = output.createElement("button");
    print.textContent = "Print";
    print.disabled = true;
    print.onclick = () => popup.print();
    header.append(label, print);
    output.body.append(header);
    (async () => {
        try {
            for (let index = 1; index <= doc.numPages; index++) {
                if (popup.closed) return;
                label.textContent = "Preparing page " + index + " of " + doc.numPages + " ";
                const page = await doc.getPage(index);
                const natural = page.getViewport({ scale: 1 });
                const edge = doc.numPages <= 8 ? 1250 : 900;
                const view = page.getViewport({ scale: edge / Math.max(natural.width, natural.height) });
                const canvas = output.createElement("canvas");
                canvas.width = Math.max(1, Math.ceil(view.width));
                canvas.height = Math.max(1, Math.ceil(view.height));
                await page.render({ canvasContext: canvas.getContext("2d",{alpha:false}),viewport:view,background:"#ffffff",
                    intent: "print" }).promise;
                const section = output.createElement("section");
                section.append(canvas);
                output.body.append(section);
            }
            label.textContent = "Print preview ready. ";
            print.disabled = false;
        } catch { if (!popup.closed) label.textContent = "Could not prepare print preview. Open the original PDF to print."; }
    })();
}
