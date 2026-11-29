# Convert to PDF

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Implemented for Android and Kotlin/Wasm web with the format limits below.

## Implementation

Support each input through an isolated adapter with explicit fidelity. Use embedded local fonts and no background fetching of linked resources. Raster sources use the existing Image to PDF pipeline.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Images to PDF | Shipped | Order images, choose paper and preview fit | Reuse JPEG and PNG pipeline | Test EXIF, alpha and mixed aspect ratios |
| Scans and camera photos to PDF | Local engine spike | Capture or select images, review pages | Use platform camera permissions and route images into existing pipeline | Verify permission denial, rotation and multi-page capture |
| Plain text to PDF | Existing engines | Text file or text input with page options | Lay out text locally and embed fonts | Validate Unicode, wrapping, long lines and pagination |
| HTML to PDF | Local engine spike | Accept local HTML and preview a restricted subset | Render sanitized, self-contained HTML with print styles or platform renderer | Block document scripts and external fetches; check page breaks and fonts |
| Markdown to PDF | Local engine spike | Select Markdown and choose simple style | Parse locally to restricted HTML or direct PDF layout | Verify tables, lists, code blocks, and untrusted links |
| Word to PDF | Limited | Choose DOCX and review fidelity warning | Research a local document renderer and fonts with compatible distribution terms | Use layout fixtures for sections, fields and tables; no exact Office parity promise |
| Excel to PDF | Limited | Select sheets and print area | Prototype local workbook render with explicit formula/value and print rules | Test merged cells, chart limits, formulas and pagination |
| PowerPoint to PDF | Limited | Select slides and review supported objects | Prototype a slide renderer with supported fonts and media handling | Test vector shapes, charts, images and unsupported animations |
| Ebooks to PDF | Limited | Start with DRM-free EPUB selection | Parse chapters and render a supported reflow layout | Reject DRM-protected inputs; test Unicode, styles and pagination |


## Implementation record

Open **Convert to PDF** for documents or **Image to PDF → Take photo** for scans and camera photos. Choose A4 or Letter and portrait or landscape. Review the staged PDF, then save it or send it to another tool. Android delegates capture to the installed camera app. Web requests the rear camera through the file input when the browser supports capture and otherwise uses its picker. Each capture can be added to a multi-page document using the existing JPEG/PNG workflow.

The shared Kotlin parser and layout produce a page plan for Android PDFBox and the browser PDF-lib worker. Both use the existing local Noto Sans asset and report unsupported glyphs. Browser archive decoding uses the bundled fflate package. Document content stays on the device. HTML and EPUB processing reads local markup without a browser DOM, scripts, stylesheets, image requests, or link navigation. HTML supports explicit inline page breaks and limited print formatting. Markdown uses a direct text layout for headings, lists, tables, and fenced code.

- **Word** supports body text, headings, and simple tables with horizontal spans. Section layout, fields, and rich objects can differ from Word.
- **Excel** supports sheet selection, one optional print area shared by selected sheets, cached formula values, and horizontal merges. The area supports up to 1,000 rows and 12 columns. Workbook styles, charts, vertical merges, saved print settings, and formula recalculation are outside this renderer.
- **PowerPoint** supports slide selection, basic text and outlined rectangular and elliptical shapes. Slide masters, exact styling, charts, images, animations, and transformed objects are outside this renderer.
- **EPUB** supports selection of local HTML chapters in the spine’s reading order. EPUBs declaring encryption, rights data, or obfuscated resources are rejected. Fixed layouts and embedded media are outside this renderer.

Text inputs use UTF-8 and the renderer supports characters present in bundled Noto Sans. Limits are 8 MiB input, 12 MiB expanded archive, 256 ZIP entries, 2 MiB per parsed archive part, 120 supported sections, 240,000 characters of laid-out text, 200 PDF pages, and 40 MiB PDF output. Scan conversion uses the Image to PDF limits. Cleanup, de-skew, and OCR are addressed in [Plan 23](23-scan-and-ocr.md).

## Verification

- Shared tests cover Unicode wrapping, page breaks, restricted HTML, Markdown, Word paragraphs, Excel cached values and merges, slide shapes, EPUB reading order, and protected EPUB rejection.
- The browser worker smoke test covers UTF-8 and ZIP decoding, invalid archive paths and limits, missing glyphs, and rendering text and shapes. The production web build was exercised in Android Chrome at a phone-sized viewport with a text-file fixture and the staged PDF preview.
- Android emulator tests verified the embedded Unicode text, native PDF preview, JPEG orientation, and PNG transparency. The Android debug APK and production web bundle both built successfully.
- Physical-device camera capture and mobile Safari remain release QA checks.
