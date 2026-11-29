importScripts("vendor/qpdf.js");

const maxInputBytes = 20 * 1024 * 1024;
const maxOutputs = 30;
const maxOutputBytes = 40 * 1024 * 1024;
const maxPages = 2000;

self.onmessage = async ({ data }) => {
    const { input, spans, inputs, extracting, rotation, protection, compression, optimization, rasters, recoveryProbe } = data ?? {};
    const merging = inputs !== undefined;
    const sources = merging ? inputs : [input];
    if (!Array.isArray(sources) || sources.some(source => !(source instanceof ArrayBuffer) || source.byteLength === 0)) {
        self.postMessage({ error: "unreadable-input" });
        return;
    }
    if (merging && (sources.length < 2 || sources.length > maxOutputs)) {
        self.postMessage({ error: "invalid-selection" });
        return;
    }
    if (sources.reduce((sum, source) => sum + source.byteLength, 0) > maxInputBytes) {
        self.postMessage({ error: "limit-exceeded" });
        return;
    }

    let unreadable = false;
    try {
        const log = [];
        const diagnostics = [];
        // This Emscripten build binds console methods when its module is created.
        // Capture stdout for metadata queries without exposing document diagnostics.
        const writeLog = console.log;
        const writeWarning = console.warn;
        let engine;
        try {
            console.log = message => log.push(message);
            console.warn = message => diagnostics.push(message);
            engine = await Module({
                noInitialRun: true,
                locateFile: name => new URL(`vendor/${name}`, self.location.href).href,
            });
        } finally {
            console.log = writeLog;
            console.warn = writeWarning;
        }
        let status;
        const invoke = args => {
            log.length = 0;
            diagnostics.length = 0;
            status = engine.callMain(args);
            return log.join("\n").trim();
        };

        if (protection !== undefined) {
            const protectedResult = protectPdf(engine, invoke, input, protection);
            const transfer = protectedResult.files?.map(file => file.bytes) ?? [];
            self.postMessage(protectedResult, transfer);
            return;
        }
        unreadable = true;
        const paths = [];
        let count = 0;
        for (const [index, source] of sources.entries()) {
            const path = `/source-${index}.pdf`;
            paths.push(path);
            engine.FS.writeFile(path, new Uint8Array(source));
            let activePath = path;
            let encryption = invoke(["--show-encryption", activePath]);
            const locked = (Boolean(encryption) && !encryption.endsWith("File is not encrypted")) ||
                diagnostics.some(message => /invalid password|incorrect password/i.test(message));
            let pages = encryption.endsWith("File is not encrypted") ? Number(invoke(["--show-npages", activePath])) : NaN;
            const canRecover = !locked && !merging && (recoveryProbe || optimization?.action === "Repair");
            if (canRecover && (!Number.isSafeInteger(pages) || pages < 1)) {
                try {
                    const { recoverPdf } = await import("./pdf-optimization.mjs");
                    activePath = "/reconstructed-source.pdf";
                    const rebuilt = await recoverPdf(new Uint8Array(source));
                    if (rebuilt.byteLength > maxOutputBytes) throw new Error("Recovered file exceeds limit");
                    engine.FS.writeFile(activePath, rebuilt);
                    encryption = invoke(["--show-encryption", activePath]);
                    if (status !== 0 || !encryption.endsWith("File is not encrypted")) throw new Error("Invalid recovered PDF");
                    pages = Number(invoke(["--show-npages", activePath]));
                    if (status !== 0) throw new Error("Invalid recovered page count");
                    if (recoveryProbe && pages >= 1 && pages <= maxPages) {
                        self.postMessage({ pageCount: pages, repairOnly: true });
                        return;
                    }
                } catch {
                    self.postMessage({ error: "unreadable-input" });
                    return;
                }
            }
            if (locked) {
                self.postMessage({ error: "protected-input" });
                return;
            }
            paths[index] = activePath;
            if (!Number.isSafeInteger(pages) || pages < 1) {
                self.postMessage({ error: "unreadable-input" });
                return;
            }
            count += pages;
            if (count > maxPages) {
                self.postMessage({ error: "limit-exceeded" });
                return;
            }
        }
        unreadable = false;
        if (merging) {
            const target = "/merged.pdf";
            invoke(["--empty", "--pages", ...paths.flatMap(path => [path, "1-z"]), "--", target]);
            if (Number(invoke(["--show-npages", target])) !== count) {
                throw new Error("Unexpected merged page count");
            }
            const bytes = engine.FS.readFile(target);
            if (bytes.byteLength > maxOutputBytes) {
                self.postMessage({ error: "limit-exceeded" });
                return;
            }
            const result = bytes.slice().buffer;
            self.postMessage({ pageCount: count, files: [{ name: "merged.pdf", bytes: result }] }, [result]);
            return;
        }
        if (optimization) {
            const report = await runOptimization(engine, invoke, () => status, diagnostics, paths[0], count, input.byteLength, spans, optimization, rasters);
            self.postMessage(report, report.files?.map(file => file.bytes) ?? []);
            return;
        }
        if (compression !== undefined) {
            const result = await compressPdf(engine, invoke, paths[0], input.byteLength, count, compression);
            self.postMessage(result, result.files.map(file => file.bytes));
            return;
        }
        if (spans === undefined) {
            const rotations = rotation === undefined ? undefined : inspectRotations(invoke, paths[0], count);
            self.postMessage({ pageCount: count, rotations });
            return;
        }
        if (!validSpans(spans, count, extracting || rotation !== undefined ? maxPages : maxOutputs)) {
            self.postMessage({ error: "invalid-selection" });
            return;
        }

        if (rotation !== undefined) {
            if (![90, 180, 270].includes(rotation)) {
                self.postMessage({ error: "invalid-selection" });
                return;
            }
            const name = "rotated.pdf";
            const target = `/${name}`;
            const original = inspectRotations(invoke, paths[0], count);
            const expected = original.slice();
            for (const { first, last } of spans) {
                for (let index = first - 1; index < last; index++) expected[index] = (expected[index] + rotation) % 360;
            }
            const range = spans.map(({ first, last }) => `${first}-${last}`).join(",");
            invoke([paths[0], `--rotate=+${rotation}:${range}`, target]);
            const result = inspectRotations(invoke, target, count);
            if (result.some((degrees, index) => degrees !== expected[index])) {
                throw new Error("Unexpected page rotations");
            }
            const bytes = engine.FS.readFile(target);
            if (bytes.byteLength > maxOutputBytes) {
                self.postMessage({ error: "limit-exceeded" });
                return;
            }
            const buffer = bytes.slice().buffer;
            self.postMessage({ pageCount: count, files: [{ name, bytes: buffer }] }, [buffer]);
            return;
        }

        if (extracting) {
            const name = "extracted-pages.pdf";
            const target = `/${name}`;
            const order = spans.map(({ first, last }) => `${first}-${last}`).join(",");
            const selectedPages = spans.reduce((total, { first, last }) => total + last - first + 1, 0);
            invoke(["--empty", "--pages", paths[0], order, "--", target]);
            if (Number(invoke(["--show-npages", target])) !== selectedPages) {
                throw new Error("Unexpected extracted page count");
            }
            const bytes = engine.FS.readFile(target);
            if (bytes.byteLength > maxOutputBytes) {
                self.postMessage({ error: "limit-exceeded" });
                return;
            }
            const result = bytes.slice().buffer;
            self.postMessage({ pageCount: count, files: [{ name, bytes: result }] }, [result]);
            return;
        }

        const files = [];
        let outputBytes = 0;
        for (const [index, { first, last }] of spans.entries()) {
            const name = `split-${String(index + 1).padStart(3, "0")}.pdf`;
            const path = `/${name}`;
            invoke(["--empty", "--pages", paths[0], `${first}-${last}`, "--", path]);
            if (Number(invoke(["--show-npages", path])) !== last - first + 1) {
                throw new Error("Unexpected output page count");
            }
            const bytes = engine.FS.readFile(path);
            outputBytes += bytes.byteLength;
            if (outputBytes > maxOutputBytes) {
                self.postMessage({ error: "limit-exceeded" });
                return;
            }
            files.push({ name, bytes: bytes.slice().buffer });
        }
        self.postMessage({ pageCount: count, files }, files.map(file => file.bytes));
    } catch {
        self.postMessage({ error: unreadable ? "unreadable-input" : "processing-failed" });
    } finally {
        self.close();
    }
};

async function runOptimization(engine, invoke, exitStatus, diagnostics, source, count, original, spans, options, rasters) {
    if (!validSpans(spans, count, maxPages)) return { error: "invalid-selection" };
    const { action } = options;
    if (!["Inspect", "Compact", "Metadata", "Downsample", "GrayImages", "GrayPages", "Linearize", "Repair"].includes(action) ||
        (action === "Metadata" && !options.info && !options.xmp) ||
        (action === "Downsample" && ![800, 1200, 1600].includes(options.edge))) return { error: "invalid-selection" };
    const indices = spans.flatMap(({ first, last }) => Array.from({ length: last - first + 1 }, (_, i) => first - 1 + i)).sort((a, b) => a - b);
    const normalized = "/optimization-normalized.pdf";
    let intermediate = source;
    let notes = [];
    let editor;
    if (["Inspect", "Metadata", "Downsample", "GrayImages", "GrayPages"].includes(action)) {
        // Present a qpdf-normalized graph to PDF-lib, including files recovered from damaged cross-references.
        invoke(["--warning-exit-0", source, normalized]);
        editor = await import("./pdf-optimization.mjs");
        const edited = await editor.editOptimization(engine.FS.readFile(normalized), options, indices, rasters);
        if (edited.error) return { error: edited.error };
        notes = edited.notes;
        if (!edited.bytes) return { files: [], report: { original, result: action === "Inspect" ? null : original, notes } };
        intermediate = "/optimization-edited.pdf";
        engine.FS.writeFile(intermediate, edited.bytes);
    }
    const target = "/optimized.pdf";
    const settings = action === "Linearize" ? ["--linearize"] :
        action === "Compact" ? ["--object-streams=generate"] : [];
    invoke(["--warning-exit-0", ...settings, intermediate, target]);
    if (Number(invoke(["--show-npages", target])) !== count) return { error: "processing-failed" };
    invoke(["--check", target]);
    if (exitStatus() !== 0 || diagnostics.length) return { error: "processing-failed" };
    if (action === "Linearize") {
        const report = invoke(["--check-linearization", target]);
        if (exitStatus() !== 0 || diagnostics.length || !/no linearization errors/i.test(report)) return { error: "processing-failed" };
        notes.push("Verified linearized PDF for progressive loading.");
    } else if (action === "Repair") {
        notes.push(`Recovered and rewrote ${count} pages. Review for missing content.`);
    } else if (action === "Compact") notes.push("Rewrote the reachable PDF object graph.");
    const bytes = engine.FS.readFile(target);
    if (bytes.byteLength > maxOutputBytes) return { error: "limit-exceeded" };
    if (action === "Metadata" && !await editor.verifyMetadata(bytes, options)) return { error: "processing-failed" };
    const result = bytes.slice().buffer;
    return { files: [{ name: "optimized.pdf", bytes: result }], report: { original, result: result.byteLength, notes } };
}

async function compressPdf(engine, invoke, source, original, pageCount, quality) {
    if (!Number.isInteger(quality) || quality < 35 || quality > 100) return { error: "invalid-selection", files: [] };
    const target = "/compressed.pdf";
    const settings = ["--recompress-flate", "--compression-level=9", "--object-streams=generate"];
    invoke([source, ...settings, target]);
    const valid = path => Number(invoke(["--show-npages", path])) === pageCount &&
        invoke(["--show-encryption", path]) === "File is not encrypted";
    if (!valid(target)) throw new Error("Invalid compressed PDF");
    let output = target;
    if (quality < 100 && typeof OffscreenCanvas !== "undefined") {
        try {
            const { compressImages } = await import("./compress-images.mjs");
            const optimized = await compressImages(engine.FS.readFile(source), quality);
            if (optimized) {
                const edited = "/image-optimized.pdf";
                const candidate = "/image-compressed.pdf";
                engine.FS.writeFile(edited, optimized);
                invoke([edited, ...settings, candidate]);
                if (valid(candidate) && engine.FS.stat(candidate).size < engine.FS.stat(target).size) output = candidate;
            }
        } catch {
            // A browser that cannot re-encode these images can still optimize the PDF losslessly.
        }
    }
    const candidate = engine.FS.stat(output).size;
    const files = candidate < original
        ? [{ name: "compressed.pdf", bytes: engine.FS.readFile(output).buffer }]
        : [];
    return { files, pageCount, compression: { original, candidate, scanApplied: output !== target } };
}

function validSpans(spans, count, limit) {
    if (!Array.isArray(spans) || spans.length < 1 || spans.length > limit) {
        return false;
    }
    const used = new Set();
    for (const span of spans) {
        if (!span || !Number.isSafeInteger(span.first) || !Number.isSafeInteger(span.last) ||
            span.first < 1 || span.last < span.first || span.last > count) {
            return false;
        }
        for (let page = span.first; page <= span.last; page++) {
            if (used.has(page)) return false;
            used.add(page);
        }
    }
    return true;
}

function inspectRotations(invoke, filename, pageCount) {
    const metadata = JSON.parse(invoke(["--json", "--json-key=pages", "--json-key=objects", filename]));
    if (!Array.isArray(metadata.pages) || metadata.pages.length !== pageCount) {
        throw new Error("Unexpected page metadata");
    }
    const object = ref => metadata.objects[`obj:${ref}`]?.value;
    return metadata.pages.map(page => {
        const visited = new Set();
        let ref = page.object;
        while (ref && !visited.has(ref)) {
            visited.add(ref);
            const dictionary = object(ref);
            if (!dictionary) break;
            if (Object.hasOwn(dictionary, "/Rotate")) {
                const raw = dictionary["/Rotate"];
                const degrees = typeof raw === "string" ? object(raw) : raw;
                return Number.isInteger(degrees) && degrees % 90 === 0
                    ? ((degrees % 360) + 360) % 360 : 0;
            }
            ref = dictionary["/Parent"];
        }
        return 0;
    });
}

function protectPdf(engine, invoke, input, { password, currentPassword, unlock = false, canPrint = true, canCopy = true }) {
    if (unlock ? typeof currentPassword !== "string" || !currentPassword.length || currentPassword.length > 127
        : typeof password !== "string" || !password.trim() || !/^[ -~]{1,127}$/.test(password)) {
        return { error: "invalid-password" };
    }
    const path = "/source.pdf";
    const target = "/protected.pdf";
    engine.FS.writeFile(path, new Uint8Array(input));
    const job = settings => {
        // qpdf reads secrets through a private in-memory file. Never put them in
        // CLI arguments, console diagnostics, browser caches, or recovery state.
        engine.FS.writeFile("/job.json", JSON.stringify(settings));
        try {
            return invoke(["--job-json-file=/job.json"]);
        } finally {
            engine.FS.unlink("/job.json");
        }
    };

    const countPages = (inputFile, password) => Number(job({
        inputFile, ...(password === undefined ? {} : { password }), showNpages: "",
    }));
    const original = countPages(path, currentPassword ?? undefined);
    if (!Number.isInteger(original) || original < 1) {
        return { error: currentPassword == null ? "unreadable-input" : "incorrect-password" };
    }
    if (original > maxPages) return { error: "limit-exceeded" };

    if (unlock) {
        const metadata = JSON.parse(job({ inputFile: path, password: currentPassword, json: "", jsonKey: ["encrypt"] }));
        if (!metadata.encrypt.encrypted) return { error: "invalid-selection" };
        job({ inputFile: path, outputFile: target, password: currentPassword, decrypt: "" });
        const result = JSON.parse(job({ inputFile: target, json: "", jsonKey: ["encrypt"] }));
        if (result.encrypt.encrypted || countPages(target, undefined) !== original) throw new Error("Unexpected decryption result");
        const bytes = engine.FS.readFile(target);
        if (bytes.byteLength > maxOutputBytes) return { error: "limit-exceeded" };
        return { pageCount: original, files: [{ name: "unlocked.pdf", bytes: bytes.slice().buffer }] };
    }

    const owner = randomPassword([password]);
    const wrong = randomPassword([password, owner]);
    job({
        inputFile: path,
        outputFile: target,
        ...(currentPassword == null ? {} : { password: currentPassword }),
        encrypt: { userPassword: password, ownerPassword: owner, "256bit": { print: canPrint ? "full" : "none", extract: canCopy ? "y" : "n" } },
    });

    if (countPages(target, undefined) !== 0 || countPages(target, wrong) !== 0 ||
        countPages(target, password) !== original) {
        throw new Error("Unexpected password verification result");
    }
    const metadata = JSON.parse(job({ inputFile: target, password, json: "", jsonKey: ["encrypt"] }));
    const encryption = metadata.encrypt;
    if (!encryption.encrypted || encryption.parameters.R !== 6 || encryption.parameters.bits !== 256) {
        throw new Error("Unexpected encryption");
    }
    if (Boolean(encryption.capabilities.printlow) !== canPrint ||
        Boolean(encryption.capabilities.printhigh) !== canPrint ||
        Boolean(encryption.capabilities.extract) !== canCopy) {
        throw new Error("Unexpected encryption permissions");
    }
    const bytes = engine.FS.readFile(target);
    if (bytes.byteLength > maxOutputBytes) return { error: "limit-exceeded" };
    return { pageCount: original, files: [{ name: "protected.pdf", bytes: bytes.slice().buffer }] };
}

function randomPassword(excluded) {
    const bytes = new Uint8Array(32);
    try {
        while (true) {
            crypto.getRandomValues(bytes);
            const value = Array.from(bytes, byte => byte.toString(16).padStart(2, "0")).join("");
            if (!excluded.includes(value)) return value;
        }
    } finally {
        bytes.fill(0);
    }
}
