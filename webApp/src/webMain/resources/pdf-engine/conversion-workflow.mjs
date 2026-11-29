import { adoptWorkspacePdf, downloadBytes, showPdfPreview } from "./browser-workflow.mjs";
import { requestPdfThumbnail } from "./pdf-preview.mjs";

let active;
let output;

export function cancelConversion() {
    active?.();
    active = undefined;
}
export function clearConversion() { output = undefined; }

function run(data, done, fail) {
    cancelConversion();
    let worker;
    try {
        worker = new Worker(new URL("./conversion-worker.mjs", import.meta.url), { type: "module" });
        const stop = () => worker.terminate();
        active = stop;
        const finish = action => {
            if (active !== stop) return;
            cancelConversion();
            action();
        };
        worker.onmessage = event => finish(() => event.data.error ? fail(event.data.error) : done(event.data));
        worker.onerror = worker.onmessageerror = () => finish(() => fail("Could not process the document in this browser."));
        worker.postMessage(data);
    } catch {
        cancelConversion();
        fail("Could not start the local conversion worker.");
    }
}

export function pickConversion(accept, archive, done, fail) {
    cancelConversion();
    const input = document.createElement("input");
    input.type = "file";
    input.accept = accept;
    input.hidden = true;
    const stop = () => input.remove();
    active = stop;
    input.addEventListener("cancel", () => {
        if (active !== stop) return;
        cancelConversion();
        done("", "");
    }, { once: true });
    input.addEventListener("change", () => {
        if (active !== stop) return;
        const file = input.files[0];
        cancelConversion();
        if (!file) { done("", ""); return; }
        if (!accept.split(",").some(ext => file.name.toLowerCase().endsWith(ext))) {
            fail("Choose a file with an extension listed for this format.");
            return;
        }
        if (file.size > 8 * 1024 * 1024) { fail("Choose a document of 8 MiB or less."); return; }
        run({ file, archive }, result => done(file.name, result.value), fail);
    }, { once: true });
    try { document.body.append(input); input.click(); }
    catch { cancelConversion(); fail("Could not open the file picker."); }
}

export function createConversion(plan, done, fail) {
    run({ plan }, result => { output = result.bytes; done(); }, fail);
}
export function saveConversion(name) {
    if (!output) return false;
    try { downloadBytes(output, name, "application/pdf"); return true; }
    catch { return false; }
}
export function useConversion(name, done, fail) { adoptWorkspacePdf(output, name, done, fail); }
export function previewConversion(name) { if (output) showPdfPreview(output, name); }
export function thumbnailConversion(id, done) { requestPdfThumbnail(id, output, done); }
