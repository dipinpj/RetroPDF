# Convert from PDF

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Implemented for Android and Kotlin/Wasm web within the supported modes below.

## Implementation

Reuse local page renderers. Stream output with bounded DPI/pixel count, and use ZIP for multiple artifacts. Keep rendered pages separate from editable document reconstruction.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| PDF to JPG or PNG | Existing engines | Select pages, format, quality and resolution | Render with Android PdfRenderer and web PDF.js | Validate output dimensions, order, colors and ZIP filenames |
| PDF to WebP or TIFF | Local engine spike | Offer formats the platform supports, with settings | Use local encoding adapters and spike portable TIFF and multipage support | Verify metadata, alpha, and supported offline codecs; hide unavailable formats |
| PDF to plain text | Local engine spike | Select pages and preview extracted text | Use local text extraction from the content layer | Detect scans, test Unicode and reading order limitations |
| PDF to Markdown or HTML | Limited | Choose text structure and export mode | Infer headings and reading order; offer page images for visual fidelity | Sanitize HTML and verify mixed columns; report heuristics |
| PDF to Word | Limited | Choose editable text or page-image fidelity mode | Reconstruct supported content as DOCX or embed rendered pages | Check columns, fonts, forms and tables; disclose uneditable image mode |
| PDF to PowerPoint | Limited | Choose image slides or supported editable objects | Create one slide per page with explicit size | Check mixed aspect ratios and output opens independently |
| Extract tables to CSV or Excel | Local engine spike | Select table region, review inferred rows and columns | Detect positions and export CSV/XLSX locally | Check multiline cells, merged columns and spreadsheet formula injection |


## Delivered behavior

Open **Convert from PDF** from Home. Choose a PDF or reuse the PDF selected on Home. Select an output format and pages, then prepare the export. The result panel shows the output filename, an image or text sample when available, and the save or download action. Table extraction adds an editable review before creating the export.

| Format | Behavior and limits |
|---|---|
| JPG, PNG, WebP | 96, 144, 216, or 288 DPI. JPG and WebP include a quality setting. WebP appears only if the browser encoder supports it. Images render onto a white background. Multiple pages are bundled in one ZIP in selection order with names based on the original page numbers. |
| TIFF | Uncompressed, baseline RGB TIFF with the requested DPI recorded in the file. Exports one image per page and packages multiple images in ZIP. [TIFF 6.0 specification](https://www.itu.int/itudoc/itu-t/com16/tiff-fx/docs/tiff6.pdf) |
| Plain text | UTF-8 text from the PDF content layer. An all-scan selection reports that there is no selectable text. Mixed selections warn when pages have no text. Reading order can vary for columns and forms. |
| Markdown, HTML | Text mode uses page headings and recognizes short uppercase heading candidates. HTML escapes source text and has no scripts or remote resources. Image mode packages the document and local page images together in ZIP. |
| Word | Editable reflowed text or a DOCX containing fitted page images. Columns, forms, fonts, and tables are represented only as extracted text or as part of the rendered image. |
| PowerPoint | One 16:9 slide per selected page. Image mode fits each page to the slide while preserving its aspect ratio. Text mode uses an editable text box per slide. [Microsoft PresentationML structure](https://learn.microsoft.com/en-us/office/open-xml/presentation/structure-of-a-presentationml-document) |
| CSV, Excel | Select one page and enter a region as percentages of the visible page. The app groups text by position and offers editable inferred cells. Multiline cells and merged columns may require correction. CSV quotes each cell and prefixes formula-like inputs. XLSX writes literal string cells. |

Android uses PdfRenderer and PDFBox. Web uses the bundled PDF.js renderer and the browser’s image encoders. Document generation, table inference, and TIFF encoding share Kotlin code. Web can run offline after the site assets are cached. The converter does not upload source PDFs or exported files.

Input limits are 20 MiB and up to 30 selected pages. A rendered page can be up to 4,096 pixels per side and 12 megapixels. Export payloads are capped at 32 MiB and extracted text at 240,000 characters. The PDF must be unlocked before exporting. Scanned text recognition is covered by [Plan 23](23-scan-and-ocr.md).

## Verification

- Shared tests cover range order and limits, table geometry and formula-like cells, escaping, slide image placement, and TIFF directory metadata.
- Android emulator tests cover real PDF text positions, Unicode, scan-only pages, raster dimensions, ZIP order, and TIFF staging.
- LibreOffice opened and re-exported the generated Word, Excel, and PowerPoint packages. libtiff read the generated TIFF dimensions, resolution, and RGB metadata.
- The production web tool opened its PDF preview and exported JPG, PNG, WebP, TIFF, and plain text in Android Chrome at a phone-sized viewport.
- The Android debug build and production web build both passed. Mobile Safari and physical-device validation remain release checks.
