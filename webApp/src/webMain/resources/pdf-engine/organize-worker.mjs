import { organizePages } from "./organize-pages.mjs";

self.onmessage = async ({ data }) => {
    try {
        const bytes = await organizePages(data.inputs, data.sequence);
        const file = bytes.slice().buffer;
        self.postMessage({ files: [{ name: "organized.pdf", bytes: file }] }, [file]);
    } catch (error) {
        self.postMessage({ error: error.code ?? "processing-failed" });
    } finally {
        self.close();
    }
};
