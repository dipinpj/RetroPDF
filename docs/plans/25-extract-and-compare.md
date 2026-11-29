# Extraction and comparison

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Implemented for Android and Kotlin/Wasm web within the limits below.

## Implementation

Expose extraction as a read-only operation. Use bounded decompression and link sanitation. Use independent text and visual compare modes so people understand what changed.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Extract embedded images | Local engine spike | Show image list and select formats | Export original streams where safe or decode to PNG/JPG | Test duplicates, masks and unsupported codecs |
| Extract file attachments | Local engine spike | List name, file type and size with explicit save | Resolve embedded-file references and export bytes | Sanitize filenames, cap expanded data, never auto-open attachments |
| Extract links, bookmarks and metadata | Existing engines | Show lists with optional JSON or CSV export | Walk page annotations, outline and metadata trees | Check broken links, duplicate names, nested data and safe CSV cells |
| Compare visually | Local engine spike | Side-by-side with changed-page overlay | Align pages by configurable policy and compare bounded rendered images | Test varying page sizes and font substitutions |
| Compare text | Local engine spike | Show added, removed and moved text | Normalize extracted text and diff by page/region | Verify page alignment; disclose OCR-dependent scanned content |
| Identify changed pages and report | Local engine spike | List changed pages and export report | Combine chosen compare modes into a reproducible summary | Cover inserted/deleted pages and avoid false precision |


## Delivered behavior

Open **Extract & compare** from Home. Select an unlocked PDF or reuse a PDF selected on Home. Extraction reads from the source and creates separate files or reports. All parsing, rendering, and exports run locally.

| Action | Behavior and limits |
|---|---|
| Embedded images | Lists image XObjects from the selected page resources, including nested form objects. Multiple references to one object are listed once. Choose PNG to keep supported transparency or JPG for white-background output. Android uses PDFBox for supported image objects. Web supports 8-bit RGB and grayscale images with raw, DCT, or supported Flate encoding, and supported grayscale soft masks. Inline images and unsupported codecs or masks are outside this export scope. |
| Attachments | Lists supported embedded-file name-tree entries and file-attachment annotations on the selected pages. Original bytes of unfiltered and single-Flate streams are saved without opening files. Export paths are stripped and repeated filenames are disambiguated. File sizes from the PDF are shown as declared values. The extractor also enforces byte limits on actual decoded output. |
| Document details | Reports link annotations, nested bookmarks, document information, and a bounded XMP text preview. Shows broken or unavailable destinations and suppresses unsafe URI and external action targets. Links display as plain text. Reports are available as JSON and spreadsheet-safe CSV. |
| Compare page appearance | Renders both pages with a maximum comparison edge of 640 pixels, aligns them from the top-left at a common scale, and highlights changed pixels. It reports page-size differences separately. Font substitutions, subtle shifts, and renderer differences can affect results. |
| Compare selectable text | Normalizes whitespace and compares text by aligned page. Review bounded excerpts of additions, removals, and possible moves. Text order comes from the renderer. Image-only pages need OCR for selectable text. |
| Changed pages and report | Choose selected page order or use identical, nonblank normalized text to anchor matching pages. Intervening pages are paired in selection order. Repeated anchors can be ambiguous. The JSON or CSV report records page pairings, inserted and deleted pages, change categories, chosen modes, and the render edge and threshold when visual comparison is used. |

PDF input is capped at 20 MiB per file. Inspection defaults to the first 30 pages. Choose other ranges of up to 30 pages. Comparison supports up to 30 selected pages per side and 240,000 characters of extracted text per side. Lists show up to 160 items. Exports support up to 20 chosen embedded files, 8 MiB per item and 24 MiB payload per export. Embedded images are limited to four megapixels and 4,096 pixels per side. Multiple files are packaged in ZIP.

Android uses PDFBox and PdfRenderer. Web uses PDF-lib for read-only object inspection, a worker for bounded stream expansion and image encoding, and PDF.js for rendering and selectable text. [PDFBox resources API](https://pdfbox.apache.org/docs/2.0.0/javadocs/org/apache/pdfbox/pdmodel/PDResources.html) · [PDF.js page API](https://mozilla.github.io/pdf.js/api/draft/module-pdfjsLib-PDFPageProxy.html)

## Verification

- Shared tests cover inserted and deleted pages, text alignment, possible text moves, page-size differences, filename sanitation, blocked URLs, and CSV formula handling.
- The web worker test covers duplicate image references, metadata and bookmark inventory, broken links, exact attachment bytes, and a stream that expands past its falsely declared size. Android Chrome verified that PNG extraction preserves a soft mask and that JPG export produces a JPEG.
- Android emulator tests verified image deduplication and transparency, duplicate attachment filenames, original embedded bytes, link and bookmark inventory, and a visible font change with unchanged selectable text.
- The production web app passed an Android Chrome test at a 390 px viewport. It aligned pages around an insertion, showed the visual overlay for a font-only change, exported comparison and details reports, and downloaded the selected attachment under its sanitized name. Both platform builds passed. Mobile Safari and physical devices remain release checks.
