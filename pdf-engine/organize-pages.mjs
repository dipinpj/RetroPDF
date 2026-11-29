import { EncryptedPDFError, PDFArray, PDFDict, PDFDocument, PDFName, PDFNumber, PDFObjectCopier, PDFRef } from "./vendor/pdf-lib.mjs";

const limit = 2000;
const maxInput = 20 * 1024 * 1024;
const keys = Object.fromEntries(["Annots", "Subtype", "P", "A", "S", "Dest", "D"].map(key => [key, PDFName.of(key)]));

function fail(code) {
    throw Object.assign(new Error(code), { code });
}

export async function organizePages(inputs, sequence) {
    if (!Array.isArray(inputs) || inputs.length < 1 || inputs.length > 2 ||
        inputs.some(input => Object.prototype.toString.call(input) !== "[object ArrayBuffer]" || !input.byteLength)) fail("unreadable-input");
    if (inputs.reduce((size, input) => size + input.byteLength, 0) > maxInput) fail("limit-exceeded");
    if (!Array.isArray(sequence) || sequence.length < 1 || sequence.length > limit) fail("invalid-selection");
    const sources = await Promise.all(inputs.map(async input => {
        try {
            const doc = await PDFDocument.load(new Uint8Array(input), { updateMetadata: false });
            if (doc.getPageCount() < 1 || doc.getPageCount() > limit) fail("limit-exceeded");
            return doc;
        } catch (error) {
            if (error.code) throw error;
            fail(error instanceof EncryptedPDFError ? "protected-input" : "unreadable-input");
        }
    }));
    if (sequence.some(item => !Number.isInteger(item?.source) || !Number.isInteger(item?.page) ||
        (item.source === 2 || item.source === 3 ? item.page !== 0 :
            item.source < 0 || item.source > 1 || item.page < 1 || item.page > (sources[item.source]?.getPageCount() ?? 0)))) {
        fail("invalid-selection");
    }

    const output = await PDFDocument.create({ updateMetadata: false });
    const pages = sources.map(source => source.getPages());
    const refs = pages.map(group => new Map(group.map((page, index) => [page.ref.toString(), index + 1])));
    const notes = pages.map((group, slot) => group.map(page => {
        const annots = sources[slot].context.lookup(page.node.get(keys.Annots));
        page.node.delete(keys.Annots);
        return annots instanceof PDFArray ? annots.asArray() : [];
    }));
    const copies = await Promise.all(sources.map((source, slot) =>
        output.copyPages(source, sequence.filter(item => item.source === slot).map(item => item.page - 1))));
    const positions = sources.map(() => 0);
    const first = new Map();
    const finalPages = sequence.map(({ source, page }) => {
        if (source >= 2) return output.addPage(source === 2 ? [595.28, 841.89] : [612, 792]);
        const copied = output.addPage(copies[source][positions[source]++]);
        const key = `${source}:${page}`;
        if (!first.has(key)) first.set(key, copied.ref);
        return copied;
    });

    const copiers = sources.map(source => PDFObjectCopier.for(source.context, output.context));
    sequence.forEach(({ source, page }, index) => {
        if (source >= 2) return;
        const input = sources[source].context;
        const copy = copiers[source];
        for (const reference of notes[source][page - 1]) {
            const annotation = input.lookup(reference);
            const subtype = annotation instanceof PDFDict ? annotation.get(keys.Subtype)?.toString() : null;
            if (!subtype || subtype === "/Widget" || subtype === "/Popup") continue;
            const clone = annotation.clone(input);
            clone.delete(keys.P);
            let local;
            let direct = false;
            if (subtype === "/Link") {
                const action = input.lookup(annotation.get(keys.A));
                direct = annotation.has(keys.Dest);
                if (direct || action instanceof PDFDict && action.get(keys.S)?.toString() === "/GoTo") {
                    const destination = input.lookup(direct ? annotation.get(keys.Dest) : action.get(keys.D));
                    if (!(destination instanceof PDFArray) || destination.size() < 1) continue;
                    const reference = destination.get(0);
                    const pageNumber = reference instanceof PDFRef ? refs[source].get(reference.toString())
                        : reference instanceof PDFNumber ? reference.asNumber() + 1 : undefined;
                    const target = first.get(`${source}:${pageNumber}`);
                    if (!target) continue;
                    local = output.context.obj([target, ...destination.asArray().slice(1).map(item => copy.copy(item))]);
                    clone.delete(direct ? keys.Dest : keys.A);
                }
            }
            const exported = copy.copy(clone);
            if (local) {
                if (direct) exported.set(keys.Dest, local);
                else exported.set(keys.A, output.context.obj({ S: "GoTo", D: local }));
            }
            finalPages[index].node.addAnnot(output.context.register(exported));
        }
    });

    const bytes = await output.save({ addDefaultPage: false, updateFieldAppearances: false });
    if (bytes.byteLength > 40 * 1024 * 1024) fail("limit-exceeded");
    const reopened = await PDFDocument.load(bytes, { updateMetadata: false });
    if (reopened.getPageCount() !== sequence.length) fail("processing-failed");
    return bytes;
}
