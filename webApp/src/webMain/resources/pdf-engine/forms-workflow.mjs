import { adoptWorkspacePdf, downloadBytes, scanWorkspaceInput, showPdfPreview } from "./browser-workflow.mjs";
import { requestPdfThumbnail } from "./pdf-preview.mjs";

const inputLimit = 20 * 1024 * 1024;
const formDataLimit = 512 * 1024;
let input;
let output;
let cancel;
let revision = 0;

export function cancelForms() {
    const stop = cancel;
    cancel = undefined;
    stop?.();
}
export function clearForms() { output = undefined; }
export function closeForms() { cancelForms(); input = output = undefined; }

function choose(accept, selected, canceled, fail) {
    cancelForms();
    const picker = document.createElement("input");
    picker.type = "file";
    picker.accept = accept;
    picker.hidden = true;
    const stop = () => picker.remove();
    cancel = stop;
    const finish = callback => {
        if (cancel !== stop) return;
        cancelForms();
        callback();
    };
    picker.addEventListener("cancel", () => finish(canceled), { once: true });
    picker.addEventListener("change", () => {
        const file = picker.files[0];
        finish(() => file ? selected(file) : canceled());
    }, { once: true });
    try { document.body.append(picker); picker.click(); }
    catch { finish(() => fail("Could not open the file picker.")); }
}

function workerJob(file, plan, action, fail) {
    cancelForms();
    let worker;
    try {
        worker = new Worker(new URL("forms-worker.mjs", import.meta.url), { type: "module" });
        const stop = () => worker.terminate();
        cancel = stop;
        const finish = callback => {
            if (cancel !== stop) return;
            cancelForms();
            callback();
        };
        worker.onmessage = ({ data }) => finish(() => data.error ? fail(data.error) : action(data));
        worker.onerror = worker.onmessageerror = () => finish(() => fail("Could not run the form engine."));
        file.arrayBuffer().then(bytes => {
            if (cancel === stop) worker.postMessage({ bytes, plan }, [bytes]);
        }).catch(() => finish(() => fail("Could not read this PDF.")));
    } catch {
        cancelForms();
        fail("Could not start the form engine.");
    }
}

function encode(bytes) {
    const parts = [];
    for (let i = 0; i < bytes.length; i += 8192) parts.push(String.fromCharCode(...bytes.subarray(i, i + 8192)));
    return btoa(parts.join(""));
}

const utf8 = new TextEncoder();
const text = value => encode(utf8.encode(value));

function inventory(rows) {
    return rows.map(field => [
        text(field.name), text(field.label), field.kind, field.required ? 1 : 0, field.readOnly ? 1 : 0,
        field.multiline ? 1 : 0, field.max, text(field.value),
        field.options.map(text).join(","), field.labels.map(text).join(","), field.exportable ? 1 : 0,
    ].join("\t")).join("\n");
}

export function openForms(workspace, ready, fail, canceled) {
    const open = file => {
        if (!file) { canceled(); return; }
        if (file.size < 1 || file.size > inputLimit) { fail("Choose a PDF of 20 MiB or less."); return; }
        workerJob(file, null, ({ inventory: result }) => {
            input = file;
            ready(file.name, result.pages, String(++revision), inventory(result.fields));
        }, fail);
    };
    if (workspace) open(scanWorkspaceInput());
    else choose("application/pdf,.pdf", open, canceled, fail);
}

export function prepareForms(encoded, done, fail) {
    if (!input) { fail("Choose a PDF first."); return; }
    try {
        workerJob(input, JSON.parse(encoded), ({ bytes }) => { output = bytes; done(); }, fail);
    } catch { fail("The form changes are invalid."); }
}

export function readFormData(done, fail, canceled) {
    choose(".pdfform,text/plain,application/octet-stream", file => {
        if (file.size > formDataLimit) { fail("Choose a form-data file of up to 512 KiB."); return; }
        const stop = () => {};
        cancel = stop;
        file.arrayBuffer().then(bytes => {
            if (cancel !== stop) return;
            cancelForms();
            done(encode(new Uint8Array(bytes)));
        }).catch(() => {
            if (cancel !== stop) return;
            cancelForms();
            fail("Could not read the form-data file.");
        });
    }, canceled, fail);
}

export function stageFormData(encoded) {
    const binary = atob(encoded);
    output = Uint8Array.from(binary, character => character.charCodeAt(0));
}

export function saveForms(name, pdf) {
    if (!output) return false;
    try { downloadBytes(output, name, pdf ? "application/pdf" : "text/plain;charset=utf-8"); return true; }
    catch { return false; }
}

export function thumbnailForm(id, page, source, done) { requestPdfThumbnail(id, source ? input : output, done, page); }
export function previewForm(name, page, source) {
    const bytes = source ? input : output;
    if (bytes) showPdfPreview(bytes, name, page);
}
export function useForm(name, done, fail) { adoptWorkspacePdf(output, name, done, fail); }
