# Optimization and inspection

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery status** · Implemented for Android and web. Fast web viewing is available on web.

## Implementation

Reuse qpdf and PDFBox for structural work and PDF.js or Android rendering for visual checks. Report before and after measurements and validate reopened output. Preserve cross-reference integrity and warn before rewrites that break signatures.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Compress PDF | Shipped | Presets, custom quality and size comparison | Reuse current lossless and image compression adapters | Keep original if candidate is larger and verify pages and searchable text |
| Remove unused objects | Existing engines | Optimize storage option | Rewrite from reachable object graph or documented engine rewrite behavior | Verify selected entries vanish and attachments/forms that are intentionally retained survive |
| Remove metadata | Existing engines | Clear document info and XMP toggles | Remove selected metadata stores and reopen | Check info dictionary, XMP and limits; distinguish from full sanitization |
| Downsample images | Existing engines | Choose target detail and page scope | Apply bounded image substitutions and preserve unsupported streams | Test alpha, color, oversized images and unchanged vector text |
| Convert to grayscale | Local engine spike | Choose image-only or whole page, with preview | Transform supported color spaces or offer explicitly rasterized output | Check ICC, transparency and searchable text behavior |
| Fast web viewing | Local engine spike | Show compatibility and transfer benefit | Prototype qpdf linearization on both adapters | Validate the result with a linearization checker; normal offline use gains little |
| Repair recoverable PDFs | Local engine spike | Show recovered pages and warnings before export | Use parser recovery, rewrite and verify | Corrupt fixtures must either reopen with disclosed losses or fail cleanly |
| Inspect page sizes, fonts and images | Existing engines | Read-only inventory with page filters | Enumerate inherited boxes and resource dictionaries without executing document actions | Test nested resources, missing names and consistent units |


## Delivered behavior

Open **Optimize & inspect** from Home. **Compress PDF** remains a separate tool with its existing presets. Inspection shows a paged, read-only inventory of visible page dimensions in PDF points, rotation and declared font and image resources, including nested form resources. Inline or undeclared images are outside that inventory. The original PDF stays available for preview.

- Structural rewrites retain reachable objects. Android uses PDFBox and the browser uses bundled qpdf. Metadata removal independently controls document Info and catalog XMP. Verification checks that selected stores are absent. This operation leaves nested and embedded metadata in place.
- Downsampling targets a longest image edge of 800, 1,200, or 1,600 pixels. Image-only grayscale keeps selectable vector text and changes supported opaque 8-bit DeviceRGB or DeviceGray resources. Web supports JPEG and raw or simple Flate images. Android uses PDFBox image decoders. Both skip masks, transparency, unsupported encodings, images above 6 million pixels, and resource dictionaries also used by unselected pages. Each job budgets 36 million decoded image pixels.
- Whole-page grayscale rasterizes at a 1,200-pixel long edge, up to 30 selected pages. Selected pages lose searchable text and interactive links. The app refuses interactive forms for this operation. Unselected pages retain their existing content.
- Repair uses PDFBox recovery on Android. Web attempts qpdf first and can fall back to rebuilding cross-references with the bundled PDF-lib parser. A damaged PDF can be selected directly from the web optimization tool. Exports must reopen with the recovered page count. Content losses can still occur, so the tool prompts users to review the output.
- Fast web viewing uses qpdf linearization and its dedicated checker. Progressive loading needs hosting that supports byte-range requests. Android's current PDFBox engine has no linearization writer, so the action shows its web-only availability there.
- Jobs accept PDFs up to 20 MiB and 2,000 pages and stage outputs up to 40 MiB. Rewrite reports include original and result sizes. All operations run locally using the existing bundled engines.

## Verification

Browser worker fixtures cover broken cross-reference recovery, checked linearization, nested font inspection, independent Info/XMP removal, and compaction that retains an attachment and form while dropping an unreachable object. Android emulator fixtures cover metadata toggles, recoverable cross-references, form retention, scoped downsampling and grayscale, and searchable text on unselected pages.

In the browser, re-inspecting a downsampled two-page fixture showed an 800 × 291 px image on the selected page and the original 1,100 × 400 px image on the other page. The browser rendered a whole-page grayscale export and repaired and previewed a two-page damaged PDF after its local server stopped. Android debug and host tests, the three optimization emulator fixtures, and the web production build passed.
