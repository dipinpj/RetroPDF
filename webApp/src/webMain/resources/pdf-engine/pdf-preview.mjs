import { viewerUrl, viewerSpread, viewerTarget, viewerBookmarks, viewerAnnotations, viewerPageText, searchViewer, printViewer } from "./viewer-navigation.mjs";
// Use the matching PDF.js legacy main and worker bundles for WebKit and older mobile browsers.
const vendor = new URL("./vendor/pdfjs/", import.meta.url);

export function showPdfPreview(bytes, name, initialPage = 1) {
    const blob = bytes instanceof Blob ? bytes : new Blob([bytes], { type: "application/pdf" });
    const pdfFile = new File([blob], name, { type: "application/pdf" });
    const url = URL.createObjectURL(new Blob([blob], { type: "application/pdf" }));
    const dialog = document.createElement("dialog");
    dialog.className = "pdf-result-preview";
    dialog.setAttribute("aria-label", "PDF preview");
    const element = (tag, css, value) => {
        const node = document.createElement(tag);
        if (css) node.className = css;
        if (value) node.textContent = value;
        return node;
    };
    const header = element("header");
    header.append(element("strong", "", name), makeButton("Close", dismiss));
    const sheet = element("div", "pdf-preview-sheet");
    const pages = element("div", "pdf-viewer-pages");
    sheet.append(pages);
    const controls = element("div", "pdf-preview-controls");
    const status = element("span", "", "Loading preview…");
    status.setAttribute("role", "status");
    const options = makeButton("Viewer options", () => togglePanel("options"));
    controls.append(options, status);
    sheet.tabIndex = 0;
    sheet.setAttribute("aria-label", "Scrollable PDF pages");
    const panels = element("div", "pdf-viewer-panel");
    panels.hidden = true;
    const download = element("a", "", "Download PDF");
    download.href = url;
    download.download = name;
    const fallback = element("a", "", "Open PDF in a new tab");
    fallback.href = url;
    fallback.target = "_blank";
    fallback.rel = "noopener";
    const protectedActions = element("div", "pdf-preview-controls");
    const retry = makeButton("Retry", () => initialize());
    protectedActions.append(retry, fallback.cloneNode(true), download.cloneNode(true));
    protectedActions.hidden = true;
    let documentPdf, load, closed = false, current = 1, zoom = 1, spread = false, cover = true, rtl = false;
    let renderVersion = 0, panelVersion = 0, activePanel = "", searchController, panelController, results, match = 0, pendingUrl;
    let displayed = [];
    let pageObserver, pageSlots = new Map();
    const running = new Set();
    const activeThumbnails = new Set();
    const resize = window.matchMedia("(min-width: 760px)");
    const compact = isCompactPreview();
    const sequence = () => viewerSpread(current, documentPdf?.numPages || 1, spread && resize.matches, cover);
    const cleanupPageElements = () => {
        pageObserver?.disconnect();
        pageSlots.clear();
        for (const task of running) task.cancel();
        running.clear();
        for (const entry of displayed) entry.page.cleanup();
        for (const canvas of pages.querySelectorAll("canvas")) canvas.width = canvas.height = 1;
        pages.replaceChildren();
        displayed = [];
    };

    function dispose() {
        if (closed) return;
        closed = true;
        window.removeEventListener("resize", onResize);
        searchController?.abort();
        panelController?.abort();
        for (const id of activeThumbnails) cancelPdfThumbnail(id);
        cleanupPageElements();
        load?.destroy().catch(() => {});
        dialog.remove();
        setTimeout(() => URL.revokeObjectURL(url), 30_000);
    }
    function dismiss() {
        if (typeof dialog.close === "function") dialog.close();
        dispose();
    }
    function setZoom(factor, x, y) {
        const next = Math.min(2.5, Math.max(1, zoom * factor));
        if (next === zoom) return;
        const anchor = pageSlots.get(current);
        const before = anchor?.getBoundingClientRect();
        const ratio = next / zoom;
        const origin = sheet.getBoundingClientRect();
        zoom = next;
        sizePageSlots();
        const after = anchor?.getBoundingClientRect();
        if (before && after) {
            sheet.scrollTop += after.top - before.top + (y - before.top) * (ratio - 1);
        }
        sheet.scrollLeft = zoom === 1 ? 0 : (sheet.scrollLeft + x - origin.left) * ratio - x + origin.left;
    }
    sheet.addEventListener("wheel", event => {
        if (!event.ctrlKey) return;
        event.preventDefault();
        setZoom(Math.exp(-event.deltaY * .01), event.clientX, event.clientY);
    }, { passive: false });
    let pinch = 0;
    const distance = touches => Math.hypot(touches[0].clientX - touches[1].clientX, touches[0].clientY - touches[1].clientY);
    sheet.addEventListener("touchstart", event => { if (event.touches.length === 2) pinch = distance(event.touches); }, { passive: true });
    sheet.addEventListener("touchmove", event => {
        if (event.touches.length !== 2 || !pinch) return;
        event.preventDefault();
        const [a, b] = event.touches;
        const next = distance(event.touches);
        setZoom(next / pinch, (a.clientX + b.clientX) / 2, (a.clientY + b.clientY) / 2);
        pinch = next;
    }, { passive: false });
    for (const type of ["touchend", "touchcancel"]) sheet.addEventListener(type, () => { pinch = 0; });
    sheet.addEventListener("scroll", () => {
        const at = sheet.getBoundingClientRect().top + 12;
        const top = document.elementFromPoint(sheet.getBoundingClientRect().left + sheet.clientWidth / 2, at);
        const number = Number(top?.closest(".pdf-viewer-row")?.dataset.page);
        if (number && number !== current) {
            current = number;
            updatePageStatus();
        }
    }, { passive: true });
    function updatePageStatus() {
        status.textContent = "Page " + current + " of " + documentPdf.numPages;
    }
    function go(number) {
        if (!documentPdf || number < 1 || number > documentPdf.numPages) return;
        if (activePanel && activePanel !== "search") hidePanel();
        current = number;
        const row = pageSlots.get(number)?.parentElement;
        if (row) sheet.scrollTop += row.getBoundingClientRect().top - sheet.getBoundingClientRect().top - 8;
        updatePageStatus();
        showHighlights();
    }
    async function navigate(item) {
        if (item.url) {
            pendingUrl = viewerUrl(item.url);
            if (pendingUrl) togglePanel("external", true);
            return;
        }
        const page = await viewerTarget(documentPdf, item.dest);
        if (closed) return;
        if (page !== null) {
            hidePanel();
            go(page);
        } else status.textContent = "This destination is unavailable.";
    }
    function hidePanel() {
        panelVersion++;
        panelController?.abort();
        if (activePanel === "search") searchController?.abort();
        activePanel = "";
        for (const id of activeThumbnails) cancelPdfThumbnail(id);
        activeThumbnails.clear();
        panels.replaceChildren();
        panels.hidden = true;
        options.focus();
    }
    async function togglePanel(panel, force = false) {
        if (!force && activePanel === panel) { hidePanel(); return; }
        hidePanel();
        activePanel = panel;
        const generation = ++panelVersion;
        const prepared = () => !closed && panelVersion === generation;
        panels.hidden = false;
        const close = makeButton("Back to pages", hidePanel);
        panels.append(close);
        if (panel === "options") {
            const toggle = (label, value, change) => {
                const button = makeButton(label, () => { change(); togglePanel("options", true); renderPages(); });
                button.setAttribute("aria-pressed", String(value));
                return button;
            };
            for (const [label, target] of [["Find text", "search"], ["Go to page", "jump"], ["Bookmarks", "bookmarks"],
                ["Links", "links"], ["Thumbnails", "thumbnails"], ["Selectable page text", "text"]]) {
                panels.append(makeButton(label, () => togglePanel(target)));
            }
            panels.append(toggle("Two-page view", spread, () => spread = !spread));
            if (spread) panels.append(toggle("Keep cover separate", cover, () => cover = !cover),
                toggle("Right-to-left", rtl, () => rtl = !rtl));
            if (spread && !resize.matches) panels.append(element("p", "", "Single-page view on this screen size."));
            panels.append(makeButton("Print PDF", () => printViewer(documentPdf, name, text => status.textContent = text)),
                makeButton("Share PDF", share), download, fallback);
        } else if (panel === "jump" || panel === "search") {
            const form = element("form", "pdf-preview-controls");
            const input = document.createElement("input");
            input.maxLength = panel === "jump" ? 8 : 140;
            input.setAttribute("aria-label", panel === "jump" ? "Page number" : "Search selectable text");
            input.placeholder = panel === "jump" ? String(current) : "Search selectable text";
            input.inputMode = panel === "jump" ? "numeric" : "search";
            const submit = element("button", "", panel === "jump" ? "Go" : "Find");
            submit.type = "submit";
            const info = element("div", "pdf-viewer-find-status");
            info.setAttribute("role", "status");
            if (panel === "search") input.value = results?.query || "";
            form.append(input, submit);
            panels.append(form, info);
            if (panel === "search") showSearch(info);
            form.onsubmit = async event => {
                event.preventDefault();
                if (panel === "jump") {
                    const number = /^\d+$/.test(input.value.trim()) ? Number(input.value) : 0;
                    if (!number || number > documentPdf.numPages) { info.textContent = "Enter a page from 1 to " + documentPdf.numPages + "."; return; }
                    hidePanel();
                    go(number);
                    return;
                }
                if (!input.value.trim()) return;
                searchController?.abort();
                const controller = new AbortController();
                searchController = controller;
                results = null;
                info.replaceChildren(element("span", "", "Searching…"), makeButton("Cancel search", () => {
                    controller.abort();
                    if (prepared()) info.textContent = "Search canceled.";
                }));
                showHighlights();
                try {
                    const query = input.value.trim();
                    const found = await searchViewer(documentPdf, query, controller.signal);
                    if (closed || controller.signal.aborted) return;
                    results = { ...found, query };
                    match = 0;
                    if (found.hits.length) go(found.hits[0].page);
                    if (prepared()) showSearch(info);
                } catch {
                    if (prepared() && !controller.signal.aborted) info.textContent = "Could not search this PDF.";
                }
            };
            input.focus();
        } else if (panel === "external") {
            panels.append(element("p", "", "Open this external address?"), element("p", "pdf-viewer-address", pendingUrl),
                makeButton("Open link", () => { if (pendingUrl) window.open(pendingUrl, "_blank", "noopener,noreferrer"); hidePanel(); }));
        } else if (panel === "thumbnails") {
            const list = element("div", "pdf-viewer-thumbnails");
            panels.append(list);
            for (let number = Math.max(1, current - 2); number <= Math.min(documentPdf.numPages, current + 2); number++) {
                const button = makeButton("Page " + number, () => { hidePanel(); go(number); });
                list.append(button);
                const id = "viewer:" + url + ":" + generation + ":" + number;
                activeThumbnails.add(id);
                requestPdfThumbnail(id, blob, encoded => {
                    activeThumbnails.delete(id);
                    if (!encoded || !prepared()) return;
                    const image = element("img");
                    image.alt = "";
                    image.src = "data:image/png;base64," + encoded;
                    button.prepend(image);
                }, number);
            }
        } else {
            panels.append(element("p", "", "Loading…"));
            try {
                let items;
                if (panel === "bookmarks") items = await viewerBookmarks(documentPdf);
                else {
                    const page = await documentPdf.getPage(current);
                    if (panel === "text") {
                        panelController = new AbortController();
                        const content = await viewerPageText(page, panelController.signal);
                        if (!prepared()) return;
                        const pre = element("pre", "", content);
                        panels.replaceChildren(close, pre.textContent.trim() ? pre : element("p", "", "No selectable text on this page."));
                        return;
                    }
                    items = await viewerAnnotations(page);
                }
                if (!prepared()) return;
                panels.replaceChildren(close);
                if (!items.length) panels.append(element("p", "", panel === "links" ? "No supported links on this page." : "No usable bookmarks."));
                for (const [index, item] of items.entries()) {
                    const title = item.title || item.url || "Internal link " + (index + 1);
                    const button = makeButton(title, () => navigate(item));
                    button.style.marginInlineStart = Math.min(6, item.depth || 0) * 10 + "px";
                    panels.append(button);
                }
            } catch { if (prepared()) panels.replaceChildren(close, element("p", "", "Could not read this PDF information.")); }
        }
    }

    function showSearch(info) {
        info.replaceChildren();
        if (!results) return;
        const count = results.hits.length;
        if (!count) {
            info.textContent = !results.hasText ? "No selectable text in the searched pages. Scans may need OCR."
                : results.limited ? "No matches within the search limit." : "No matches.";
            return;
        }
        const refresh = index => {
            match = (index + count) % count;
            go(results.hits[match].page);
            showSearch(info);
        };
        const hit = results.hits[match];
        info.append(element("p", "", "Match " + (match + 1) + " of " + count + (results.limited ? " (search limit reached)" : "")),
            element("p", "", hit.excerpt), makeButton("Previous match", () => refresh(match - 1)),
            makeButton("Next match", () => refresh(match + 1)), makeButton("Show highlighted page", hidePanel));
    }

    async function share() {
        const data = { files: [pdfFile] };
        try {
            if (typeof navigator.share === "function" && navigator.canShare?.(data)) { await navigator.share(data); return; }
        } catch (error) { if (error?.name === "AbortError") return; }
        download.click();
        status.textContent = "Download started.";
    }

    function onResize() { if (!closed && documentPdf) renderPages(); }
    window.addEventListener("resize", onResize);
    dialog.addEventListener("close", dispose, { once: true });
    dialog.addEventListener("keydown", event => {
        if (event.key === "Escape") { if (activePanel) { event.preventDefault(); hidePanel(); } else dismiss(); }
        else if (event.target.matches("input, textarea") || activePanel) return;
        else if (event.key === "ArrowLeft") { event.preventDefault(); go(rtl ? sequence().at(-1) + 1 : sequence()[0] - 1); }
        else if (event.key === "ArrowRight") { event.preventDefault(); go(rtl ? sequence()[0] - 1 : sequence().at(-1) + 1); }
    });
    dialog.append(header, controls, panels, sheet, protectedActions);
    document.body.append(dialog);
    if (typeof dialog.showModal === "function") dialog.showModal();
    else {
        dialog.setAttribute("open", "");
        dialog.setAttribute("role", "dialog");
        dialog.setAttribute("aria-modal", "true");
        dialog.classList.add("pdf-preview-fallback-dialog");
    }
    options.disabled = true;
    header.querySelector("button").focus();
    initialize();
    async function initialize() {
        protectedActions.hidden = true;
        documentPdf = undefined;
        status.textContent = "Loading preview…";
        try {
            await load?.destroy().catch(() => {});
            const pdfjs = await getRenderer();
            if (closed) return;
            if (blob.size > 40 * 1024 * 1024) throw new Error("The viewer supports PDFs up to 40 MiB.");
            load = await openPdf(pdfjs, blob, compact);
            if (closed) { await load.destroy(); return; }
            documentPdf = await load.promise;
            if (closed) return;
            current = Math.min(Math.max(1, initialPage), documentPdf.numPages);
            options.disabled = false;
            await renderPages();
        } catch (error) {
            if (closed) return;
            const protectedPdf = error?.name === "PasswordException";
            retry.hidden = protectedPdf || blob.size > 40 * 1024 * 1024;
            status.textContent = protectedPdf ? "This PDF is protected. Unlock it before previewing." : blob.size > 40 * 1024 * 1024 ?
                "The viewer supports PDFs up to 40 MiB." : "Preview unavailable. Open or download the PDF.";
            protectedActions.hidden = false;
        }
    }

    function position(node, box) {
        const [x,y,w,h] = box;
        node.style.left = x * 100 + "%";
        node.style.top = y * 100 + "%";
        node.style.width = w * 100 + "%";
        node.style.height = h * 100 + "%";
    }
    function showHighlights() {
        for (const { number, slot } of displayed) {
            for (const child of slot.querySelectorAll(".pdf-viewer-highlight")) child.remove();
            const hit = results?.hits?.[match];
            if (hit?.page !== number) continue;
            for (const box of hit.boxes) {
                const layer = element("span", "pdf-viewer-highlight");
                layer.setAttribute("aria-hidden", "true");
                position(layer, box);
                slot.append(layer);
            }
        }
    }

    function sizePageSlots() {
        for (const slot of pageSlots.values()) {
            const columns = slot.parentElement.childElementCount;
            slot.style.width = Math.max(100, (sheet.clientWidth - 24 - (columns - 1) * 10) / columns) * zoom + "px";
        }
    }

    function renderPages() {
        if (!documentPdf || closed) return;
        const generation = ++renderVersion;
        const focusedPage = current;
        cleanupPageElements();
        for (let number = 1; number <= documentPdf.numPages;) {
            const group = viewerSpread(number, documentPdf.numPages, spread && resize.matches, cover);
            const row = element("div", "pdf-viewer-row");
            row.dataset.page = String(group[0]);
            for (const index of rtl ? [...group].reverse() : group) {
                const slot = element("div", "pdf-viewer-page");
                slot.dataset.page = String(index);
                slot.style.aspectRatio = "0.707";
                pageSlots.set(index, slot);
                row.append(slot);
            }
            pages.append(row);
            number = group.at(-1) + 1;
        }
        sizePageSlots();
        const active = new Map();
        pageObserver = new IntersectionObserver(records => {
            for (const record of records) {
                const slot = record.target;
                if (record.isIntersecting) {
                    if (!active.has(slot)) {
                        const job = {};
                        active.set(slot, job);
                        renderSlot(slot, job, () => !closed && generation === renderVersion && active.get(slot) === job);
                    }
                } else {
                    const job = active.get(slot);
                    if (!job) continue;
                    active.delete(slot);
                    job.task?.cancel();
                    displayed = displayed.filter(entry => entry.slot !== slot);
                    for (const canvas of slot.querySelectorAll("canvas")) canvas.width = canvas.height = 1;
                    slot.replaceChildren();
                    job.page?.cleanup();
                }
            }
        }, { root: sheet, rootMargin: "220px 1000px" });
        for (const slot of pageSlots.values()) pageObserver.observe(slot);
        const row = pageSlots.get(focusedPage)?.parentElement;
        if (row) sheet.scrollTop += row.getBoundingClientRect().top - sheet.getBoundingClientRect().top - 8;
        updatePageStatus();
    }

    async function renderSlot(slot, job, live) {
        const number = Number(slot.dataset.page);
        try {
            const page = job.page = await documentPdf.getPage(number);
            if (!live()) return;
            const natural = page.getViewport({ scale: 1 });
            slot.style.aspectRatio = natural.width + " / " + natural.height;
            const view = page.getViewport({ scale: (compact ? 1450 : 1900) / Math.max(natural.width, natural.height) });
            const canvas = element("canvas");
            canvas.setAttribute("role", "img");
            canvas.setAttribute("aria-label", "Page " + number + " of " + documentPdf.numPages);
            canvas.width = Math.ceil(view.width);
            canvas.height = Math.ceil(view.height);
            const task = job.task = page.render({ canvasContext: canvas.getContext("2d", { alpha: false }), viewport: view, background: "#ffffff" });
            running.add(task);
            try { await task.promise; } finally { running.delete(task); }
            if (!live()) { canvas.width = canvas.height = 1; return; }
            slot.append(canvas);
            displayed.push({ number, slot, page });
            showHighlights();
            const items = await viewerAnnotations(page);
            if (!live()) return;
            for (const [index, item] of items.entries()) {
                if (!item.box) continue;
                const link = makeButton("", () => navigate(item));
                link.className = "pdf-viewer-link";
                link.setAttribute("aria-label", item.url ? "External link " + item.url : "Internal link " + (index + 1));
                position(link, item.box);
                slot.append(link);
            }
        } catch {
            if (!live()) return;
            if (!slot.querySelector("canvas")) {
                slot.append(element("p", "", "Page " + number + " could not be previewed."));
                protectedActions.hidden = false;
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

export async function getRenderer() {
    const pdfjs = await import("./vendor/pdfjs/build/pdf.min.mjs");
    pdfjs.GlobalWorkerOptions.workerSrc = new URL("build/pdf.worker.min.mjs", vendor).href;
    return pdfjs;
}

function isCompactPreview() {
    return typeof window !== "undefined" && window.matchMedia("(max-width: 600px), (pointer: coarse)").matches;
}

export async function openPdf(pdfjs, blob, compact = isCompactPreview()) {
    return pdfjs.getDocument({
        data: new Uint8Array(await blob.arrayBuffer()),
        cMapUrl: new URL("cmaps/", vendor).href,
        cMapPacked: true,
        standardFontDataUrl: new URL("standard_fonts/", vendor).href,
        wasmUrl: new URL("wasm/", vendor).href,
        iccUrl: new URL("iccs/", vendor).href,
        enableXfa: false,
        isEvalSupported: false,
        ...(compact ? { isOffscreenCanvasSupported: false, isImageDecoderSupported: false } : {}),
    });
}

const thumbnailJobs = new Map();
let thumbnailQueue = Promise.resolve();

export function cancelPdfThumbnail(id) {
    thumbnailJobs.get(id)?.abort();
}

const pdfThumbnailCache = new WeakMap();

export function requestPdfThumbnail(id, bytes, done, pageNumber = 1) {
    if (!bytes) { done(""); return; }
    let cached = pdfThumbnailCache.get(bytes);
    if (!cached) pdfThumbnailCache.set(bytes, cached = new Map());
    if (cached.has(pageNumber)) { done(cached.get(pageNumber)); return; }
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
            const canvasContext = canvas.getContext("2d", { alpha: false });
            if (!canvasContext) throw new Error("Thumbnail canvas unavailable");
            render = page.render({ canvasContext, viewport, background: "#ffffff" });
            await render.promise;
            if (!signal.aborted) {
                const encoded = canvas.toDataURL("image/png").split(",")[1];
                cached.set(pageNumber, encoded);
                if (cached.size > 18) cached.delete(cached.keys().next().value);
                done(encoded);
            }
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
