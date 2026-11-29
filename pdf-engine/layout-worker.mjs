import { applyPageLayout } from "./page-layout.mjs";

self.onmessage = async ({ data: { input } }) => {
    try {
        const bytes = await applyPageLayout(input, geometry => new Promise(resolve => {
            self.onmessage = ({ data }) => resolve(data.plan);
            self.postMessage({ geometry });
        }));
        const file = bytes.slice().buffer;
        self.postMessage({ files: [{ name: "layout.pdf", bytes: file }] }, [file]);
    } catch (error) {
        self.postMessage({ error: error.code ?? "processing-failed" });
    } finally {
        self.close();
    }
};
