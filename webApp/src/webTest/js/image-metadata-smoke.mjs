import assert from "node:assert/strict";
import { inspectImageBytes } from "../../webMain/resources/pdf-engine/image-metadata.mjs";

function pngHeader(width, height) {
    const bytes = Uint8Array.of(137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 0, 0, 0, 0, 0);
    const view = new DataView(bytes.buffer);
    view.setUint32(16, width);
    view.setUint32(20, height);
    return bytes;
}

function jpegHeader(withApp1) {
    return Uint8Array.of(
        0xff, 0xd8,
        ...withApp1 ? [0xff, 0xe1, 0x00, 0x06, 0x45, 0x78, 0x69, 0x66] : [],
        0xff, 0xc0, 0x00, 0x11, 0x08, 0, 30, 0, 60, 3, 1, 0x11, 0, 2, 0x11, 0, 3, 0x11, 0,
        0xff, 0xda, 0, 0, 0,
    );
}

assert.deepEqual(inspectImageBytes(pngHeader(40, 40)), { type: "image/png", width: 40, height: 40 });
assert.throws(() => inspectImageBytes(pngHeader(5000, 4000)), /pixel-limit/);
assert.throws(() => inspectImageBytes(new Uint8Array(50)), /invalid-image/);
assert.deepEqual(inspectImageBytes(jpegHeader(false)), { type: "image/jpeg", width: 60, height: 30, direct: true });
assert.equal(inspectImageBytes(jpegHeader(true)).direct, false);
console.log("Image bounds, format sniffing, and JPEG passthrough checks passed.");
