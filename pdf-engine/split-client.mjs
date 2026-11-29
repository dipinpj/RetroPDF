/**
 * Inspect when spans is omitted, or extract inclusive one-based spans.
 * The input buffer is transferred to the worker. Use a fresh buffer for each job.
 */
export function runPdfSplit(input, spans, signal, extracting = false, rotation, recoveryProbe = false) {
    return runPdfJob({ input, spans, extracting, rotation, recoveryProbe }, [input], signal);
}

export function runPdfOptimization(input, spans, optimization, rasters, signal) {
    return runPdfJob({ input, spans, optimization, rasters }, [input, ...(rasters ?? []).map(page => page.jpeg)], signal);
}

export function runPdfCompression(input, quality, signal) {
    return runPdfJob({ input, compression: quality }, [input], signal);
}

export function runPdfOrganize(inputs, sequence, signal) {
    return runPdfJob({ inputs, sequence }, inputs, signal, "./organize-worker.mjs", { type: "module" });
}

export function runContentInventory(input, signal) {
    return runPdfJob({ input, inventory: true }, [input], signal, "./stamp-worker.mjs", { type: "module" });
}

export function runPdfSecurity(options, input, image, rasters, signal) {
    const transfer = [input, image, ...(rasters ?? []).map(page => page.jpeg)].filter(Boolean);
    return runPdfJob({ options, input, image, rasters }, transfer, signal, "./security-worker.mjs", { type: "module" });
}

export function runPdfStamps(input, image, signal, plan) {
    return runPdfJob({ input, image }, image ? [input, image] : [input], signal, "./stamp-worker.mjs", { type: "module" }, plan);
}

export function runPdfLayout(input, signal, plan) {
    return runPdfJob({ input }, [input], signal, "./layout-worker.mjs", { type: "module" }, plan);
}

export function runPdfMerge(inputs, signal) {
    return runPdfJob({ inputs }, inputs, signal);
}

export function runPdfWatermark(input, spans, style, signal) {
    return runPdfJob({ input, spans, style }, [input], signal, "./watermark-worker.mjs", { type: "module" });
}

export function runPdfProtection(input, protection, signal) {
    return runPdfJob({ input, protection }, [input], signal);
}

function runPdfJob(payload, transfer, signal, script = "./split-worker.js", options, plan) {
    return new Promise((resolve, reject) => {
        if (signal?.aborted) {
            reject(signal.reason);
            return;
        }
        const worker = new Worker(new URL(script, import.meta.url), options);
        const stop = () => {
            worker.terminate();
            signal?.removeEventListener("abort", abort);
        };
        const abort = () => {
            stop();
            reject(signal.reason);
        };
        worker.onmessage = ({ data }) => {
            if (plan && typeof data.geometry === "string") {
                try {
                    worker.postMessage({ plan: plan(data.geometry) });
                } catch (error) {
                    stop();
                    reject(error);
                }
                return;
            }
            stop();
            resolve(data);
        };
        worker.onerror = () => {
            stop();
            reject(new Error("PDF worker failed"));
        };
        worker.onmessageerror = () => {
            stop();
            reject(new Error("PDF worker returned unreadable data"));
        };
        signal?.addEventListener("abort", abort, { once: true });
        try {
            worker.postMessage(payload, transfer);
        } catch (error) {
            stop();
            reject(error);
        }
    });
}
