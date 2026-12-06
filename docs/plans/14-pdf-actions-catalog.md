# PDF actions catalog and execution order

[Project roadmap](00-read-me.md) · [Architecture](01-architecture-and-libraries.md) · [UI brief](13-ui-design-brief.md)

This catalog covers the actions discussed for the toolkit. Use each numbered plan for UI, engine work, validation and acceptance. Android and Kotlin/Wasm web are the launch platforms. New functionality defaults to local processing.

## How to read feasibility

| Status | Meaning |
|---|---|
| Shipped | A working Android and web feature already exists. Its original plan remains the implementation record. |
| Existing engines | A local implementation appears feasible with current dependencies. Platform parity still needs fixtures. |
| Local engine spike | Prototype API support, correctness, licensing, package size and memory before committing to both platforms. |
| Limited | Ship only a documented subset that passes fidelity or safety checks. |
| External prerequisite | Requires an additional validator, OS capability, credential, trust input, or external verification for part of the advertised outcome. |

## What can’t be promised

- **Unknown password recovery.** Open or decrypt protected files only with a valid password and supported encryption. Also, encryption permission flags depend on the reader enforcing them.
- **Perfect Office, ebook or content conversion.** The present engines are PDF engines. Office input needs a separate renderer and fonts. Some PDFs lack logical reading order, editable text, or reconstructible tables. DRM-protected ebook conversion is outside scope.
- **Guaranteed redaction or sanitization for arbitrary PDFs.** Crop, cover, and layer hiding can leave content recoverable. Restrict permanent redaction to supported cases and inspect exports for hidden copies before releasing it.
- **Current signature trust while offline.** Local verification can establish byte integrity. Certificate trust, fresh revocation status and trusted timestamps depend on available evidence and may require network services. A valid signature requires suitable credentials. [PDF Association signature validation](https://pdfa.org/long-term-validation-of-signatures/)
- **Guaranteed OCR or accessibility from automation.** Image-only PDFs need OCR models. Benchmark supported languages and device limits. Accessible reading order, alt text and assistive-technology behavior still require human review. Bundled Android OCR is one option. Web requires its own local model and runtime. [Android text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)
- **Uniform browser printing and sharing.** Browser and OS capabilities vary. Offer downloads when native sharing is unavailable. Service worker caching requires a successful initial load and browser storage may be cleared. [Web Share support](https://developer.mozilla.org/en-US/docs/Web/API/Navigator/share)
- **Automatic PDF/A, PDF/X or PDF/UA compliance.** Support only named profiles backed by validated fixtures and suitable tooling. Machine validation does not establish human accessibility or printer-specific suitability.

## Execution order

1. **First (implemented)** — Page organization and shared visual page selection.
2. **Next** — Page layout, optimization, inspection, stamps, and annotations are implemented. Continue with PDF to JPG/PNG and preview enhancements.
3. **Later** — Expand after the engine spikes and release review. Start with fillable AcroForms and visible signatures. Schedule OCR, Office conversion, redaction, and standards tooling only after proving the supported scope.

## Shared engineering acceptance

Use Kotlin domain commands, shared Compose/MVVM UI, and Koin-bound Android and web adapters. Preserve source bytes, stage new output, verify it before allowing export, and reuse previews, names and **Use in another tool** where applicable. Apply existing limits and a per-job memory/output budget. Unsupported inputs get an actionable message, canceled jobs clean up staging, and a failed save keeps the staged result available for retry. Release evidence includes host tests, Android runtime checks, browser tests with the origin unavailable after caching, and fixture properties verified in an independent reader. Add no external upload path without a separate decision.

## Category and possible actions

| Category plan | Possible actions |
|---|---|
| [Organize pages](15-organize-pages.md) | ✓ Split PDF, ✓ Merge PDFs, ✓ Extract pages, ✓ Rotate pages, ✓ Reorder pages, ✓ Delete pages, ✓ Duplicate pages, ✓ Replace pages, ✓ Insert pages, ✓ Add blank pages, ✓ Reverse page order, ✓ Extract odd or even pages, ✓ Interleave two PDFs, ✓ Split into individual pages |
| [Page layout](16-page-layout.md) | ✓ Crop pages, ✓ Trim white borders, ✓ Resize to A4 or Letter, ✓ Scale content, ✓ Add margins, ✓ Make page sizes consistent, ✓ Several pages per sheet, ✓ Split a two-page spread, ✓ Booklet printing order |
| [Optimization and inspection](17-optimization-and-inspection.md) | ✓ Compress PDF, ✓ Remove unused objects, ✓ Remove metadata, ✓ Downsample images, ✓ Convert to grayscale, ✓ Fast web viewing (web), ✓ Repair recoverable PDFs, ✓ Inspect page sizes, ✓ fonts and images |
| [Stamps and annotations](18-stamps-and-annotations.md) | ✓ Text watermark, ✓ Image watermark, ✓ Page numbers, ✓ Headers and footers, ✓ Dates, stamps and labels, ✓ Barcodes, ✓ Bates numbering, ✓ Highlight, underline and strike through, ✓ Draw and add shapes, ✓ Comments |
| [Content editing](19-content-editing.md) | ✓ Add text and images, ✓ Replace or move isolated content, ✓ Recolor supported text, ✓ Add or edit links, ✓ Edit bookmarks, ✓ Edit document metadata, ✓ Manage default layer visibility |
| [Security, redaction and signing](20-security-redaction-and-signing.md) | ✓ Password-protect PDF, ✓ Remove PDF password, ✓ Set printing and copying permissions, ✓ Image-only redaction, ✓ Sanitize supported structures, ✓ Visible signature, ✓ Certificate signing (Android), ✓ Verify supported digital signatures |
| [Convert to PDF](21-convert-to-pdf.md) | ✓ Images to PDF, ✓ Scans and camera photos to PDF, ✓ Plain text to PDF, ✓ HTML to PDF (restricted), ✓ Markdown to PDF (restricted), ✓ Word to PDF (DOCX subset), ✓ Excel to PDF (XLSX subset), ✓ PowerPoint to PDF (PPTX subset), ✓ DRM-free EPUB to PDF (chapter reflow) |
| [Convert from PDF](22-convert-from-pdf.md) | ✓ PDF to JPG or PNG, ✓ PDF to WebP where supported, ✓ PDF to TIFF, ✓ PDF to plain text, ✓ PDF to Markdown or HTML, ✓ PDF to Word, ✓ PDF to PowerPoint, ✓ Extract tables to CSV or Excel (review required) |
| [Scanning and OCR](23-scan-and-ocr.md) | ✓ Detect page edges, ✓ Straighten scans, ✓ Correct perspective, ✓ Improve contrast, ✓ Extract and review printed Latin text, ✓ Make searchable PDFs from scan-only pages |
| [PDF forms](24-forms.md) | ✓ Fill supported AcroForm fields, ✓ Create text fields and checkboxes, ✓ Add dropdowns and unsigned signature fields, ✓ Import and export local form data, ✓ Flatten supported forms |
| [Extraction and comparison](25-extract-and-compare.md) | ✓ Extract supported embedded images, ✓ Extract file attachments, ✓ Extract links, bookmarks and metadata, ✓ Compare visually, ✓ Compare selectable text, ✓ Identify changed pages and export reports |
| [Viewing and navigation](26-viewer-and-navigation.md) | ✓ PDF preview and page thumbnails, ✓ Search selectable text, ✓ Jump to page and use bookmarks, ✓ Open supported PDF links, ✓ Two-page view, ✓ Print PDF where supported, ✓ Share or download PDF |
| [Accessibility and publishing](27-accessibility-and-publishing.md) | ✓ Set document language/title · Limited: page-level tags, sibling reading order, existing Figure descriptions, PDF/UA screening, raster PDF/A-2b export, PDF/X-4 screening |
| [Platform integration](29-platform-integration.md) | Planned: Open with / Share to app, Recent files, Batch mode, Undo after an action, Saved workflows |
| [Size targets and cleanup](30-size-and-cleanup.md) | Planned: Compress to a target size, Remove blank pages, Remove duplicate pages, Flatten everything, Remove annotations, Invert colours, Black-and-white scan, Remove restrictions |
| [Fill & Sign](31-fill-and-sign.md) | Planned: Fill & Sign canvas, Saved signatures and initials, Text, ticks and dates |
| [Web pages and links](32-web-pages-and-links.md) | ✓ Open PDF from link · Planned: URL to PDF (Android) |
| [More conversions](33-more-conversions.md) | Planned: HEIC/HEIF, multi-page TIFF, SVG, CSV, ODT/RTF to PDF; PDF to long image; PDF to SVG |
| [Scanner upgrades](34-scanner-upgrades.md) | Planned: Multi-page capture, ID card mode, Scan filters, Auto-rotate, QR and barcode reading |
| [Advanced organize and layout](35-advanced-organize-and-layout.md) | Planned: Split by bookmarks, size or separator; Merge with bookmarks; Poster printing; Background and border; Letterhead; Page labels; Auto-link URLs; Table of contents; Embed attachments |
| [Reading experience](36-reading-experience.md) | Planned: Read aloud, Night and sepia, Remember last page, Quick highlight |

✓ indicates a shipped action. [PDF Association feature reference](https://pdfa.org/product/adobe-pdf-library/)
