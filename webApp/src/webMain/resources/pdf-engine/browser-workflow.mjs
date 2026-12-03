import { detectTrim, securityRasters, grayscaleRasters, showPdfPreview, requestPdfThumbnail } from "./pdf-preview.mjs";
import { zipSync } from "./vendor/fflate.mjs";
import { runContentInventory, runPdfCompression, runPdfLayout, runPdfMerge, runPdfOptimization, runPdfOrganize, runPdfProtection, runPdfSecurity, runPdfSplit, runPdfStamps, runPdfWatermark } from "./split-client.mjs";

const splitSessions = {
    home: {},
    organize: {},
    layout: {},
    stamps: {},
    security: {},
    optimize: {},
    donor: {},
    split: {},
    extract: {},
    export: {},
    rotate: {},
    watermark: {},
    protect: {},
    compress: {},
};

export function pickPdf(mode, opened, fail, canceled) {
    const session = splitSessions[mode];
    const picker = document.createElement("input");
    picker.type = "file";
    picker.accept = "application/pdf,.pdf";
    picker.hidden = true;
    document.body.append(picker);

    const controller = new AbortController();
    const stop = () => {
        controller.abort();
        picker.remove();
    };
    session.active = stop;
    picker.addEventListener("cancel", () => {
        if (session.active !== stop) return;
        session.active = undefined;
        stop();
        canceled();
    }, { once: true });
    picker.addEventListener("change", async () => {
        const file = picker.files[0];
        picker.remove();
        if (!file) {
            if (session.active === stop) {
                session.active = undefined;
                canceled();
            }
            return;
        }
        try {
            if (file.size > 20 * 1024 * 1024) {
                if (session.active === stop) fail("limit-exceeded");
                return;
            }
            const response = await runPdfSplit(await file.arrayBuffer(), undefined, controller.signal, false, mode === "rotate" ? 0 : undefined, mode === "optimize");
            if (session.active !== stop) return;
            const locked = (mode === "protect" || mode === "home") && response.error === "protected-input";
            if (response.error && !locked) {
                fail(response.error);
                return;
            }
            session.selectedFile = file;
            if (mode === "stamps" || mode === "security") session.stampImage = undefined;
            session.stagedFiles = undefined;
            opened(file.name, locked ? 0 : response.pageCount, response.repairOnly ? "repair-only" : response.rotations?.join(",") ?? "");
        } catch {
            if (session.active === stop) fail("unreadable-input");
        } finally {
            if (session.active === stop) session.active = undefined;
        }
    }, { once: true });
    try {
        picker.click();
    } catch {
        session.active = undefined;
        stop();
        fail("processing-failed");
    }
}

export async function openWorkspacePdf(mode, opened, fail) {
    const file = splitSessions.home.selectedFile;
    const session = splitSessions[mode];
    if (!file) { fail("unreadable-input"); return; }
    const controller = new AbortController();
    const stop = () => controller.abort();
    session.active = stop;
    try {
        const result = await runPdfSplit(await file.arrayBuffer(), undefined, controller.signal, false, mode === "rotate" ? 0 : undefined, mode === "optimize");
        if (session.active !== stop) return;
        const locked = mode === "protect" && result.error === "protected-input";
        if (result.error && !locked) { fail(result.error); return; }
        session.selectedFile = file;
        if (mode === "stamps" || mode === "security") session.stampImage = undefined;
        session.stagedFiles = undefined;
        opened(file.name, locked ? 0 : result.pageCount, result.repairOnly ? "repair-only" : result.rotations?.join(",") ?? "");
    } catch {
        if (session.active === stop) fail("unreadable-input");
    } finally {
        if (session.active === stop) session.active = undefined;
    }
}

export function scanWorkspaceInput() { return splitSessions.home.selectedFile; }

export function pdfExportInput() { return splitSessions.export.selectedFile; }

export function clearWorkspacePdf() {
    splitSessions.home.selectedFile = undefined;
}

export function adoptWorkspacePdf(bytes, name, ready, fail) {
    if (!bytes?.byteLength) { fail("unreadable-input"); return; }
    if (bytes.byteLength > 20 * 1024 * 1024) { fail("limit-exceeded"); return; }
    splitSessions.home.selectedFile = new File([bytes], name, { type: "application/pdf" });
    ready(name);
}

export function useStagedPdf(mode, index, name, ready, fail) {
    adoptWorkspacePdf(outputRecord(mode, index)?.bytes, name, ready, fail);
}

function outputRecord(mode, index) {
    return mode === "merge" ? mergeOutput : splitSessions[mode]?.stagedFiles?.[index];
}

export function previewStagedPdf(mode, index, name, page = 1) {
    const source = index < 0 ? splitSessions[mode]?.selectedFile : outputRecord(mode, index)?.bytes;
    if (source) showPdfPreview(source, name, page);
}

export { cancelPdfThumbnail, showPdfPreview } from "./pdf-preview.mjs";

export function thumbnailPdf(request, mode, index, inputId, page, done) {
    const source = mode === "merge-input" ? mergeFiles.get(inputId)
        : index < 0 ? splitSessions[mode]?.selectedFile : outputRecord(mode, index)?.bytes;
    requestPdfThumbnail(request, source, done, page);
}

export function previewMergeInput(id, name) {
    const file = mergeFiles.get(id);
    if (file) showPdfPreview(file, name);
}

export function pickStampImage(mode, ready, fail, canceled) {
    const session = splitSessions[mode];
    const picker = document.createElement("input");
    picker.type = "file";
    picker.accept = "image/png,image/jpeg";
    picker.hidden = true;
    document.body.append(picker);
    const stop = () => picker.remove();
    session.active = stop;
    const done = () => {
        if (session.active !== stop) return false;
        session.active = undefined;
        stop();
        return true;
    };
    picker.addEventListener("cancel", () => { if (done()) canceled(); }, { once: true });
    picker.addEventListener("change", async () => {
        const file = picker.files[0];
        if (!file) { if (done()) canceled(); return; }
        try {
            if (file.size > 8 * 1024 * 1024) throw new Error("Image byte limit");
            const { inspectImageBytes } = await import("./image-metadata.mjs");
            const { width, height } = inspectImageBytes(new Uint8Array(await file.arrayBuffer()));
            if (width * height > 12_000_000) throw new Error("Image pixel limit");
            if (done()) {
                session.stampImage = file;
                session.stagedFiles = undefined;
                ready(file.name);
            }
        } catch {
            if (done()) fail("stamp-image");
        }
    }, { once: true });
    try { picker.click(); } catch { if (done()) fail("stamp-image"); }
}

export function inspectContentStructure(ready, fail) {
    const session = splitSessions.stamps;
    if (!session.selectedFile) { fail("unreadable-input"); return; }
    const controller = new AbortController();
    const stop = () => controller.abort();
    session.active = stop;
    const clean = value => String(value ?? "").replace(/[\u001e\u001f]/g, " ");
    const separator = "\u001f";
    session.selectedFile.arrayBuffer().then(input => runContentInventory(input, controller.signal)).then(response => {
        if (session.active !== stop) return;
        if (response.error) { fail(response.error); return; }
        const { inventory } = response;
        const rows = [[inventory.xmp ? 1 : 0, ...inventory.metadata]];
        for (const key of ["links", "bookmarks", "layers", "blocks"]) {
            inventory[key].forEach(item => rows.push([key, item.id, item.page ?? 0, item.depth ?? 0, item.value, item.label]));
        }
        ready(rows.map(row => row.map(clean).join(separator)).join("\u001e"));
    }).catch(() => {
        if (session.active === stop) fail("processing-failed");
    }).finally(() => {
        if (session.active === stop) session.active = undefined;
    });
}

export function applyPdfSecurity(encoded, ready, fail) {
    const options = JSON.parse(encoded);
    const session = splitSessions.security;
    const image = options.image ? session.stampImage : undefined;
    if (options.image && !image) { fail("stamp-image"); return; }
    return processPdf("security", "", async (input, _, signal) => {
        if (input.byteLength > 20 * 1024 * 1024) return { error: "limit-exceeded" };
        const raster = options.action === "Redact" || options.action === "Sanitize" && options.layers;
        if (raster) {
            try {
                const areas = options.action === "Redact"
                    ? options.marks.map(([page, coords]) => [page, ...coords.flat()]) : [];
                const rasters = await securityRasters(input, areas, signal);
                return await runPdfSecurity(options, undefined, undefined, rasters, signal);
            } catch (error) {
                return { error: ["security-raster-limit", "unsupported-security", "limit-exceeded"].includes(error.message)
                    ? error.message : "processing-failed" };
            }
        }
        return runPdfSecurity(options, input, await image?.arrayBuffer(), undefined, signal);
    }, response => ready(response.report?.join("\u001e") ?? "", response.files.length > 0), fail);
}

export function applyStamps(imageNeeded, plan, ready, fail) {
    const image = imageNeeded ? splitSessions.stamps.stampImage : undefined;
    if (imageNeeded && !image) { fail("stamp-image"); return; }
    return processPdf("stamps", "", async (input, _, signal) =>
        runPdfStamps(input, await image?.arrayBuffer(), signal, plan), ready, fail);
}

export function optimizePdf(ranges, action, edge, info, xmp, ready, fail) {
    return processPdf("optimize", ranges, async (input, spans, signal) => {
        if (input.byteLength > 20 * 1024 * 1024) return { error: "limit-exceeded" };
        let rasters;
        if (action === "GrayPages") {
            const indices = spans.flatMap(({ first, last }) => Array.from({ length: last - first + 1 }, (_, i) => first - 1 + i)).sort((a, b) => a - b);
            if (indices.length > 30) return { error: "optimization-pages" };
            rasters = await grayscaleRasters(input, indices, signal);
        }
        return runPdfOptimization(input, spans, { action, edge, info, xmp }, rasters, signal);
    }, ({ report, files }) => ready(report.original, report.result ?? -1, report.notes.join("\u001e"), files.length > 0), fail);
}

export function layoutPdf(indices, trim, plan, ready, fail) {
    return processPdf("layout", "", async (input, _, signal) => {
        if (input.byteLength > 20 * 1024 * 1024) return { error: "limit-exceeded" };
        const bounds = trim ? await detectTrim(input, indices.split(",").map(Number), signal) : "";
        return runPdfLayout(input, signal, geometry => plan(geometry, bounds));
    }, ready, fail);
}

export function organizePdf(encoded, ready, fail) {
    const donor = splitSessions.donor.selectedFile;
    return processPdf("organize", "", async (input, _, signal) => {
        const sequence = encoded.split(",").map(entry => {
            const [source, page] = entry.split(":").map(Number);
            return { source, page };
        });
        const inputs = [input];
        if (sequence.some(page => page.source === 1)) {
            if (!donor) return { error: "invalid-selection" };
            if (donor.size + input.byteLength > 20 * 1024 * 1024) return { error: "limit-exceeded" };
            inputs.push(await donor.arrayBuffer());
        }
        return runPdfOrganize(inputs, sequence, signal);
    }, ready, fail);
}

export function cancelOrganizerJobs() {
    cancelPdfJob("organize");
    cancelPdfJob("donor");
}

export function clearOrganizerDonor() {
    cancelPdfJob("donor");
    splitSessions.donor.selectedFile = undefined;
}

export function splitPdf(mode, ranges, degrees, ready, fail) {
    return processPdf(mode, ranges, (input, spans, signal) =>
        runPdfSplit(input, spans, signal, mode === "extract", mode === "rotate" ? degrees : undefined),
    ready, fail);
}

export function watermarkPdf(ranges, text, position, size, opacity, angle, ready, fail) {
    return processPdf("watermark", ranges, (input, spans, signal) =>
        runPdfWatermark(input, spans, { text, position, size, opacity, angle }, signal),
    ready, fail);
}

export function protectPdf(password, currentPassword, unlock, canPrint, canCopy, ready, fail) {
    return processPdf("protect", "", (input, _spans, signal) =>
        runPdfProtection(input, { password, currentPassword, unlock, canPrint, canCopy }, signal),
    ready, fail);
}

export function compressPdf(quality, ready, fail) {
    return processPdf("compress", "", (input, _spans, signal) =>
        runPdfCompression(input, quality, signal),
    ({ compression }) => ready(compression.original, compression.candidate, compression.scanApplied), fail);
}

async function processPdf(mode, ranges, run, ready, fail) {
    const session = splitSessions[mode];
    if (!session.selectedFile) {
        fail("unreadable-input");
        return;
    }
    const controller = new AbortController();
    const stop = () => controller.abort();
    session.active = stop;
    try {
        const spans = ranges.split(",").map(range => {
            const [first, last] = range.split("-").map(Number);
            return { first, last };
        });
        const response = await run(await session.selectedFile.arrayBuffer(), spans, controller.signal);
        if (session.active !== stop) return;
        if (response.error) {
            fail(response.error);
            return;
        }
        session.stagedFiles = response.files;
        ready(response);
    } catch {
        if (session.active === stop) fail("processing-failed");
    } finally {
        if (session.active === stop) session.active = undefined;
    }
}

export function cancelPdfJob(mode) {
    const session = splitSessions[mode];
    const stop = session.active;
    session.active = undefined;
    stop?.();
}

export function downloadSplit(mode, outputNames, archiveName, saved, fail) {
    const session = splitSessions[mode];
    if (!session.stagedFiles?.length) {
        fail("processing-failed");
        return;
    }
    try {
        const names = outputNames.split("\n");
        if (names.length !== session.stagedFiles.length) throw new Error("Output selection changed");
        const files = session.stagedFiles.map((file, index) => ({ ...file, name: names[index] }));
        const single = files.length === 1;
        const bytes = single ? files[0].bytes : makeSplitZip(files);
        const filename = single ? names[0] : archiveName;
        downloadBytes(bytes, filename, single ? "application/pdf" : "application/zip");
        saved();
    } catch {
        fail("processing-failed");
    }
}

export function downloadBytes(bytes, filename, type) {
    const url = URL.createObjectURL(new Blob([bytes], { type }));
    const link = document.createElement("a");
    link.href = url;
    link.download = filename;
    link.hidden = true;
    try {
        document.body.append(link);
        link.click();
    } finally {
        link.remove();
        setTimeout(() => URL.revokeObjectURL(url), 30_000);
    }
}

export function makeSplitZip(files) {
    return zipSync(
        Object.fromEntries(files.map(({ name, bytes }) => [name, new Uint8Array(bytes)])),
        { level: 0 },
    );
}

const mergeFiles = new Map();
let mergeOutput;
let mergeJob;
let nextMergeFile = 0;

export function pickMergePdf(opened, fail, canceled) {
    const picker = document.createElement("input");
    picker.type = "file";
    picker.accept = "application/pdf,.pdf";
    picker.hidden = true;
    const controller = new AbortController();
    const stop = () => { controller.abort(); picker.remove(); };
    mergeJob = stop;
    picker.addEventListener("cancel", () => {
        if (mergeJob !== stop) return;
        mergeJob = undefined;
        stop();
        canceled();
    }, { once: true });
    picker.addEventListener("change", async () => {
        const file = picker.files[0];
        picker.remove();
        try {
            if (mergeJob !== stop) return;
            if (!file) { canceled(); return; }
            if (file.size > 20 * 1024 * 1024) { fail("limit-exceeded"); return; }
            const result = await runPdfSplit(await file.arrayBuffer(), undefined, controller.signal);
            if (mergeJob !== stop) return;
            if (result.error) { fail(result.error); return; }
            const id = String(++nextMergeFile);
            mergeFiles.set(id, file);
            opened(id, file.name, result.pageCount, file.size);
        } catch {
            if (mergeJob === stop) fail("unreadable-input");
        } finally {
            if (mergeJob === stop) mergeJob = undefined;
        }
    }, { once: true });
    try {
        document.body.append(picker);
        picker.click();
    } catch {
        mergeJob = undefined;
        stop();
        fail("processing-failed");
    }
}

export async function inspectWorkspaceForMerge(opened, fail) {
    const file = splitSessions.home.selectedFile;
    if (!file) { fail("unreadable-input"); return; }
    const controller = new AbortController();
    const stop = () => controller.abort();
    mergeJob = stop;
    try {
        const result = await runPdfSplit(await file.arrayBuffer(), undefined, controller.signal);
        if (mergeJob !== stop) return;
        if (result.error) { fail(result.error); return; }
        const id = String(++nextMergeFile);
        mergeFiles.set(id, file);
        opened(id, file.name, result.pageCount, file.size);
    } catch {
        if (mergeJob === stop) fail("unreadable-input");
    } finally {
        if (mergeJob === stop) mergeJob = undefined;
    }
}

export async function mergePdfs(ids, ready, fail) {
    const controller = new AbortController();
    const stop = () => controller.abort();
    mergeJob = stop;
    try {
        const files = ids.split(",").map(id => mergeFiles.get(id));
        if (files.some(file => !file)) { fail("unreadable-input"); return; }
        const buffers = await Promise.all(files.map(file => file.arrayBuffer()));
        const result = await runPdfMerge(buffers, controller.signal);
        if (mergeJob !== stop) return;
        if (result.error) { fail(result.error); return; }
        mergeOutput = result.files[0];
        ready();
    } catch {
        if (mergeJob === stop) fail("processing-failed");
    } finally {
        if (mergeJob === stop) mergeJob = undefined;
    }
}

export function downloadMergePdf(name, saved, fail) {
    try {
        if (!mergeOutput) throw new Error("Missing output");
        downloadBytes(mergeOutput.bytes, name, "application/pdf");
        saved();
    } catch {
        fail("processing-failed");
    }
}

export function removeMergePdf(id) { mergeFiles.delete(id); }
export function clearMergeOutput() { mergeOutput = undefined; }
export function cancelMergeJob() {
    const stop = mergeJob;
    mergeJob = undefined;
    stop?.();
}
export function closeMerge() {
    cancelMergeJob();
    mergeFiles.clear();
    clearMergeOutput();
}

export async function importHomePdf(link, ready, fail) {
    const limit = 20 * 1024 * 1024;
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 30_000);
    try {
        const url = new URL(link);
        if (url.protocol !== "https:" || url.username || url.password) throw new Error();
        const response = await fetch(url, {
            credentials: "omit", redirect: "error", referrerPolicy: "no-referrer", signal: controller.signal,
        });
        if (!response.ok || !response.body || Number(response.headers.get("Content-Length")) > limit) throw new Error();
        const reader = response.body.getReader();
        const chunks = [];
        let total = 0;
        while (true) {
            const { value, done } = await reader.read();
            if (done) break;
            total += value.byteLength;
            if (total > limit) throw new Error();
            chunks.push(value);
        }
        const tail = url.pathname.split("/").pop();
        const name = tail?.length <= 180 && /\.pdf$/i.test(tail) ? tail : "Downloaded.pdf";
        const file = new File(chunks, name, { type: "application/pdf" });
        const bytes = await file.arrayBuffer();
        if (new TextDecoder().decode(bytes.slice(0, 5)) !== "%PDF-") throw new Error();
        const result = await runPdfSplit(bytes, undefined, controller.signal);
        const encrypted = result.error === "protected-input";
        if (result.error && !encrypted) throw new Error();
        splitSessions.home.selectedFile = file;
        ready(name, encrypted);
    } catch {
        fail("Could not import the link. Use a direct HTTPS PDF link of 20 MiB or less. The website must allow browser downloads from this app.");
    } finally {
        clearTimeout(timeout);
        controller.abort();
    }
}
