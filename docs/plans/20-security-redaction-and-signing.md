# Security, redaction and signing

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery status** · Implemented locally for Android and Kotlin/Wasm web. Certificate signing is Android-only. Independent security review remains a release gate.

## Implementation

Treat encryption, permanent content removal and certificate trust as different domain commands. Redaction and signatures need independent review and adversarial fixtures before release. Keep secrets session-only.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Password-protect PDF | Shipped | Enter and confirm password; preview before encryption | Reuse encrypted output stage and verified reopen | Test wrong passwords and never persist the password |
| Remove PDF password | Existing engines | Enter known password and confirm unencrypted export | Authenticate, decrypt and write a new copy | Reject incorrect or absent passwords; confirm no encryption and preserve original |
| Set printing/copying permissions | Local engine spike | Permission toggles with explanation | Write supported encryption permission flags | Validate in independent viewers; permissions depend on viewer enforcement |
| Permanently redact text or images | Limited | Mark areas, review affected pages, then confirm | Remove underlying objects and hidden copies; offer an explicitly rasterized safe mode only after validation | Search, extract, inspect objects and try to recover marked data before release |
| Sanitize hidden data | Local engine spike | Show targets such as metadata, attachments, actions and hidden layers | Remove selected structures, rewrite without incremental history, and audit output | Verify agreed targets are gone; disclose vendor-specific content outside scope |
| Visible signature | Existing engines | Draw or import a signature and position it | Add visible ink or image with consent and local preview | Verify geometry and clearly label it as a visible signature |
| Certificate digital signing | External prerequisite | Choose certificate and review signing policy | Use platform-backed keys or supplied credentials; produce a compatible signature format | Verify intact signatures and key errors. Browser may need integration beyond local engine. |
| Verify digital signatures | External prerequisite | Show integrity, trust and timestamp separately | Verify byte ranges locally; optionally resolve revocation and timestamps | Show unknown trust when evidence is missing; test altered, revoked and expired cases |

## Delivered behavior

- **Protect PDF** writes AES-256 with independent printing and copying settings. For an encrypted source, **Remove password instead** authenticates with a known password and stages a separately reopened unencrypted copy. PDF readers enforce the printing and copying flags. [qpdf encryption options](https://qpdf.readthedocs.io/en/stable/cli.html)
- **Redact & sign → Redact areas** accepts drawn boxes or numeric coordinates. Review lists the marked pages before processing. The engines overwrite image pixels before JPEG encoding and build a new PDF from rendered pages. The new document carries no source content streams, font resources, links, forms, attachments, layers, metadata, or incremental history. Unmarked visible content remains as pixels. Check the staged preview before sharing.
- **Sanitize hidden data** can remove document Info and attached metadata streams, standard attachments and file associations, and standard document and annotation actions. It writes a full copy and checks the selected structures in the reopened file. XFA actions and rich-media attachments are outside the targeted structural pass. The image-only hidden-layer option renders the default view and discards the source object graph. Visible content can still contain sensitive information.
- **Add visible signature** applies a drawn stroke or a fitted PNG/JPEG after review. This is a visible page mark. **Certificate signing** on Android uses a local PKCS#12 file with one RSA or EC identity and writes a detached CMS signature for an unsigned PDF. The credential stays in memory. Certificate signing on web needs a supported local key integration. [Apache PDFBox signing reference](https://github.com/apache/pdfbox/blob/trunk/examples/src/main/java/org/apache/pdfbox/examples/signature/CreateSignature.java)
- **Verify digital signatures** reports byte-range integrity, coverage of the current file, trust, and timestamp separately. Android checks supported detached CMS signatures and can attempt an offline chain to the device trust store. The web build verifies supported SHA-256 detached CMS signatures with RSA PKCS#1 v1.5 or P-256 ECDSA. Web certificate trust, revocation and timestamp trust remain unknown. A verified earlier revision can have later bytes. [PDF byte-range requirements](https://pdf-issues.pdfa.org/32000-2-2020/clause12.html)

Image-only exports support up to 30 pages and render at an 1,800-pixel long edge. General PDF inputs are capped at 20 MiB and 2,000 pages. Staged outputs are capped at 40 MiB. Signature images are capped at 8 MiB and 12 megapixels, and PKCS#12 files at 1 MiB.

## Mobile web preview

The preview uses matching PDF.js 6.5.438 legacy main and worker bundles. Its compact path uses bounded canvases and avoids mobile worker acceleration paths. The dialog fits mobile viewports and offers an open or download fallback if rendering fails. After a successful initial load, the same bundles are available offline. [PDF.js compatibility guidance](https://github.com/mozilla/pdf.js/wiki/Frequently-Asked-Questions#faq-support)

## Verification and release gate

- Android debug and host tests, five emulator cases, and the web production build passed. Tests exercised wrong-password rejection, permission flags, decrypted output, raster-redaction structure and text extraction, targeted cleanup, default-hidden layer pixels, visible ink, wrong certificate credentials, and signature tampering.
- OpenSSL independently verified the synthetic Android signature and rejected altered bytes. The web verifier agreed on both inputs. Browser worker fixtures confirmed attachment and action removal, image-only PDF construction, and retained visible content in targeted cleanup.
- Poppler rendered the Android redaction fixture with the marked text covered and an unmarked label visible. In the browser, redaction exported and reopened after the origin server stopped. The updated preview rendered and navigated both pages at 390 × 844. Physical mobile hardware has not been tested.
- Before public release, independent security review must cover alternate ByteRange representations, incremental revisions, complex forms and layers, certificate expiration and revocation behavior, and additional synthetic recovery attempts. Timestamp trust and live revocation checks are outside the offline implementation.
