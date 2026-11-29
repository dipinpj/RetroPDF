import { EncryptedPDFError, PDFDocument } from "./vendor/pdf-lib.mjs";
import { secureRasterDocument, sanitizePdf, visibleSignature } from "./pdf-security.mjs";
import { verifyPdfSignatures } from "./pdf-certificates.mjs";

const failures = new Set(["protected-input", "unreadable-input", "limit-exceeded", "security-raster-limit",
    "unsupported-security", "invalid-selection"]);

export async function processSecurity({ input, options, image, rasters }) {
    if (rasters) return { bytes: await secureRasterDocument(rasters) };
    if (!input?.byteLength || input.byteLength + (image?.byteLength ?? 0) > 20 * 1024 * 1024) throw new Error("limit-exceeded");
    const bytes = new Uint8Array(input);
    let document;
    try {
        document = await PDFDocument.load(bytes, { updateMetadata: false });
    } catch (error) {
        throw new Error(error instanceof EncryptedPDFError ? "protected-input" : "unreadable-input");
    }
    if (document.getPageCount() < 1 || document.getPageCount() > 2000) throw new Error("limit-exceeded");
    if (options.action === "Verify") return { report: await verifyPdfSignatures(document, bytes) };
    if (options.action === "Sanitize") return { bytes: await sanitizePdf(document, options) };
    if (options.action === "Visible") return { bytes: await visibleSignature(document, options, image) };
    throw new Error("unsupported-security");
}

if (typeof self !== "undefined") self.onmessage = async ({ data }) => {
    try {
        const { bytes, report } = await processSecurity(data);
        if (report) { self.postMessage({ files: [], report }); return; }
        const file = bytes.slice().buffer;
        self.postMessage({ files: [{ name: "secured.pdf", bytes: file }] }, [file]);
    } catch (error) {
        self.postMessage({ error: failures.has(error.message) ? error.message : "processing-failed" });
    } finally {
        self.close();
    }
};
