export const inputBytes = 20 * 1024 * 1024;
export const maxPixels = 16_000_000;
export const totalPixels = 48_000_000;
export const maxImages = 20;

const pngSignature = [137, 80, 78, 71, 13, 10, 26, 10];
const frameMarkers = new Set([0xc0, 0xc1, 0xc2, 0xc3, 0xc5, 0xc6, 0xc7, 0xc9, 0xca, 0xcb, 0xcd, 0xce, 0xcf]);

// Read dimensions before asking the browser to allocate decoded pixels.
export function inspectImageBytes(bytes) {
    if (bytes.length < 24) throw new Error("invalid-image");
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    let info;
    if (pngSignature.every((value, index) => bytes[index] === value) &&
        view.getUint32(8) === 13 && view.getUint32(12) === 0x49484452) {
        info = { type: "image/png", width: view.getUint32(16), height: view.getUint32(20) };
    } else if (bytes[0] === 0xff && bytes[1] === 0xd8) {
        info = jpegInfo(bytes, view);
    }
    if (!info || !info.width || !info.height) throw new Error("invalid-image");
    if (info.width * info.height > maxPixels) throw new Error("pixel-limit");
    return info;
}

function jpegInfo(bytes, view) {
    let frame;
    let hasApp1 = false;
    let offset = 2;
    while (offset < bytes.length && bytes[offset] === 0xff) {
        while (bytes[offset] === 0xff) offset++;
        const marker = bytes[offset++];
        if (marker === 0xda) return frame && { ...frame, direct: frame.direct && !hasApp1 };
        if (marker === 0xd9 || offset + 2 > bytes.length) break;
        const length = view.getUint16(offset);
        if (length < 2 || offset + length > bytes.length) break;
        if (marker === 0xe1) hasApp1 = true;
        if (frameMarkers.has(marker) && length >= 8) {
            frame = {
                type: "image/jpeg",
                height: view.getUint16(offset + 3),
                width: view.getUint16(offset + 5),
                direct: [0xc0, 0xc2].includes(marker) && [1, 3].includes(bytes[offset + 7]),
            };
        }
        offset += length;
    }
    return undefined;
}

export function checkedImageError(error) {
    return ["pixel-limit", "invalid-image", "byte-limit", "image-count", "total-pixels", "output-limit"].includes(error?.message)
        ? error.message : "processing-failed";
}
