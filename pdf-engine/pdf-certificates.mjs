import { PDFArray, PDFDict, PDFHexString, PDFName, PDFNumber, PDFSignature } from "./vendor/pdf-lib.mjs";

const key = PDFName.of;
const decoder = new TextDecoder();
const signedDataOid = "2a864886f70d010702";
const dataOid = "2a864886f70d010701";
const digestOid = "2a864886f70d010904";
const typeOid = "2a864886f70d010903";
const timeOid = "2a864886f70d010910020e";
const sha256Oid = "608648016503040201";
const rsaOid = "2a864886f70d010101";
const rsaSha256Oid = "2a864886f70d01010b";
const ecdsa256Oid = "2a8648ce3d040302";
const p256Oid = "2a8648ce3d030107";

function tlv(bytes, start, limit = bytes.length) {
    if (start + 2 > limit || (bytes[start] & 31) === 31) throw new Error("Unsupported DER tag");
    let from = start + 2, length = bytes[start + 1];
    if (length & 128) {
        const size = length & 127;
        if (size < 1 || size > 3 || from + size > limit || bytes[from] === 0) throw new Error("Unsupported DER length");
        length = 0;
        for (let i = 0; i < size; i++) length = length * 256 + bytes[from++];
        if (length < 128) throw new Error("Noncanonical DER length");
    }
    const end = from + length;
    if (end > limit) throw new Error("Incomplete DER");
    return { bytes, start, from, end, tag: bytes[start] };
}
const payload = node => node.bytes.subarray(node.from, node.end);
const encoded = node => node.bytes.subarray(node.start, node.end);
const hex = bytes => Array.from(bytes, byte => byte.toString(16).padStart(2, "0")).join("");
const oid = node => node?.tag === 6 ? hex(payload(node)) : "";
const equal = (a, b) => a.length === b.length && a.every((byte, i) => byte === b[i]);

function children(node) {
    const list = [];
    for (let index = node.from; index < node.end;) {
        if (list.length >= 256) throw new Error("Too many ASN.1 values");
        const item = tlv(node.bytes, index, node.end);
        list.push(item);
        index = item.end;
    }
    return list;
}

function signerCertificate(certificates, identifier) {
    if (identifier.tag !== 0x30) return;
    const [issuer, serial] = children(identifier);
    if (!issuer || serial?.tag !== 2) return;
    for (const cert of children(certificates)) {
        if (cert.tag !== 0x30) continue;
        const [body] = children(cert);
        if (!body) continue;
        const fields = children(body);
        const index = fields[0]?.tag === 0xa0 ? 1 : 0;
        if (fields.length >= index + 6 && equal(encoded(fields[index]), encoded(serial)) &&
            equal(encoded(fields[index + 2]), encoded(issuer))) return fields[index + 5];
    }
}

function signedAttribute(node, expected) {
    const found = children(node).filter(item => item.tag === 0x30 && oid(children(item)[0]) === expected);
    if (found.length !== 1) return;
    const values = children(found[0])[1];
    return values?.tag === 0x31 && children(values).length === 1 ? children(values)[0] : undefined;
}

function ecSignature(signature) {
    const sequence = tlv(signature, 0);
    const values = children(sequence);
    if (sequence.tag !== 0x30 || sequence.end !== signature.length || values.length !== 2) throw new Error("Invalid ECDSA signature");
    const result = new Uint8Array(64);
    values.forEach((part, index) => {
        let bytes = payload(part);
        if (part.tag !== 2 || !bytes.length || bytes[0] & 128) throw new Error("Invalid ECDSA integer");
        if (bytes.length > 1 && bytes[0] === 0) bytes = bytes.subarray(1);
        if (bytes.length > 32) throw new Error("Unsupported ECDSA size");
        result.set(bytes, 32 * (index + 1) - bytes.length);
    });
    return result;
}

async function verifyCms(der, data) {
    const root = tlv(der, 0);
    if (root.tag !== 0x30 || der.subarray(root.end).some(byte => byte !== 0)) throw new Error("Invalid CMS wrapper");
    const [type, outer] = children(root);
    if (oid(type) !== signedDataOid || outer?.tag !== 0xa0) throw new Error("Not CMS SignedData");
    const [signed] = children(outer);
    if (signed?.tag !== 0x30) throw new Error("Invalid SignedData");
    const parts = children(signed);
    if (parts.length < 5 || parts[2]?.tag !== 0x30) throw new Error("No signer certificate");
    const encapsulated = children(parts[2]);
    if (encapsulated.length !== 1 || oid(encapsulated[0]) !== dataOid) throw new Error("Unsupported encapsulated data");
    const certificateSet = parts.slice(3, -1).find(node => node.tag === 0xa0);
    const signers = parts.at(-1);
    if (!certificateSet || signers?.tag !== 0x31) throw new Error("Missing signer");
    const infos = children(signers);
    if (infos.length !== 1 || infos[0].tag !== 0x30) throw new Error("Unsupported signer count");
    const fields = children(infos[0]);
    const [, identifier, digest] = fields;
    if (!identifier || digest?.tag !== 0x30 || oid(children(digest)[0]) !== sha256Oid) throw new Error("Unsupported digest");
    const attrs = fields[3]?.tag === 0xa0 ? fields[3] : undefined;
    const index = attrs ? 4 : 3;
    const algorithm = oid(children(fields[index])[0]);
    const signature = fields[index + 1];
    const unsigned = fields[index + 2];
    if (signature?.tag !== 4) throw new Error("Missing signature");
    const spki = signerCertificate(certificateSet, identifier);
    if (!spki || !globalThis.crypto?.subtle) throw new Error("Verification unavailable");
    let signedBytes = data;
    if (attrs) {
        const digestValue = signedAttribute(attrs, digestOid);
        const contentType = signedAttribute(attrs, typeOid);
        if (digestValue?.tag !== 4 || oid(contentType) !== dataOid) throw new Error("Invalid signed attributes");
        const actual = new Uint8Array(await crypto.subtle.digest("SHA-256", data));
        if (!equal(actual, payload(digestValue))) return { integrity: false };
        signedBytes = encoded(attrs).slice();
        signedBytes[0] = 0x31;
    }
    let keyOptions, verifyOptions, value = payload(signature);
    if ([rsaOid, rsaSha256Oid].includes(algorithm)) {
        keyOptions = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
        verifyOptions = { name: "RSASSA-PKCS1-v1_5" };
    } else if (algorithm === ecdsa256Oid && oid(children(children(spki)[0])[1]) === p256Oid) {
        keyOptions = { name: "ECDSA", namedCurve: "P-256" };
        verifyOptions = { name: "ECDSA", hash: "SHA-256" };
        value = ecSignature(value);
    } else throw new Error("Unsupported signing algorithm");
    const publicKey = await crypto.subtle.importKey("spki", encoded(spki), keyOptions, false, ["verify"]);
    return {
        integrity: await crypto.subtle.verify(verifyOptions, publicKey, value, signedBytes),
        timestamp: unsigned?.tag === 0xa1 &&
            children(unsigned).some(item => item.tag === 0x30 && oid(children(item)[0]) === timeOid),
    };
}

async function checkSignature(node, bytes) {
    const format = node.get(key("SubFilter"))?.decodeText?.();
    if (!["adbe.pkcs7.detached", "ETSI.CAdES.detached"].includes(format)) return { integrity: null };
    const raw = node.lookup(key("ByteRange"));
    const range = raw instanceof PDFArray ? raw.asArray().map(value => value instanceof PDFNumber ? value.asNumber() : NaN) : [];
    const [zero, first, second, size] = range;
    const end = second + size;
    if (range.length !== 4 || range.some(value => !Number.isSafeInteger(value)) || zero !== 0 ||
        first < 6 || second <= first || size <= 0 || end > bytes.length || second - first > 128 * 1024) return { integrity: false };
    const tail = decoder.decode(bytes.subarray(Math.max(second, end - 32), end)).trimEnd();
    if (!tail.endsWith("%%EOF")) return { integrity: false };
    const gap = decoder.decode(bytes.subarray(first, second));
    if (!/^<(?:[0-9a-f]{2})+>$/i.test(gap) ||
        !decoder.decode(bytes.subarray(Math.max(0, first - 32), first)).trimEnd().endsWith("/Contents")) return { integrity: false };
    const value = node.lookup(key("Contents"));
    if (!(value instanceof PDFHexString) || value.asString().toLowerCase() !== gap.slice(1, -1).toLowerCase()) return { integrity: false };
    const der = value.asBytes();
    const content = new Uint8Array(first + size);
    content.set(bytes.subarray(0, first));
    content.set(bytes.subarray(second, end), first);
    try {
        return { ...await verifyCms(der, content), coversFile: end === bytes.length };
    } catch {
        return { integrity: null };
    }
}

export async function verifyPdfSignatures(document, bytes) {
    const { context } = document;
    const entries = new Set(document.getForm().getFields().flatMap(field => {
        if (!(field instanceof PDFSignature)) return [];
        const dict = context.lookup(field.acroField.dict.get(key("V")));
        return dict instanceof PDFDict ? [dict] : [];
    }));
    const permissions = document.catalog.lookup(key("Perms"));
    if (permissions instanceof PDFDict) {
        const cert = permissions.lookup(key("DocMDP"));
        if (cert instanceof PDFDict) entries.add(cert);
    }
    if (!entries.size) return ["No digital signatures found."];
    const report = [];
    for (const [index, signature] of [...entries].slice(0, 10).entries()) {
        const { integrity, coversFile, timestamp } = await checkSignature(signature, bytes);
        const status = integrity === false ? "Failed" : integrity !== true ? "Unknown or unsupported" :
            coversFile ? "Valid for this file" : "Valid for an earlier revision. Later bytes are present";
        report.push(`Signature ${index + 1}\nIntegrity: ${status}\nTrust: Unknown. Browser verification checks signed bytes only\nTimestamp: ${timestamp ? "Token present, unverified" : "Unknown or absent"}`);
    }
    if (entries.size > 10) report.push("Showing the first 10 signatures.");
    return report;
}
