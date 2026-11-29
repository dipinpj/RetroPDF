# Stamps and annotations

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery status** · Implemented for Android and Kotlin/Wasm web.

## Implementation

Reuse the watermark placement model and page coordinate conversion. Separate baked-in overlays from editable PDF annotations. Generate appearance streams where supported and verify in independent viewers.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Text watermark | Shipped | Select text, position and style | Reuse Watermark with supported embedded fonts | Check rotated and cropped pages and legibility |
| Image watermark | Existing engines | Pick PNG or JPEG and adjust placement/opacity | Embed reusable image and alpha mask as appropriate | Check transparency, file limits and selected pages |
| Page numbers | Existing engines | Start at, format, position and page range | Generate per-page text overlays using shared placement | Test skipped front matter, inherited rotation and adding numbers twice |
| Headers and footers | Existing engines | Enter text and choose page range | Add anchored text overlays with safe margins | Validate wrapping, positioning and font coverage |
| Dates, stamps and labels | Existing engines | Pick template and confirm exact stamp text | Place styled overlays or stamp annotations explicitly | Check timezone formatting, repeated stamps and final appearance |
| Barcodes | Local engine spike | Choose barcode type, value and position | Generate locally with a suitable encoder and embed vectors | Verify scanner readability at intended print size and reject unsupported payloads |
| Bates numbering | Existing engines | Set prefix, start and padding | Allocate a continuous sequence across a batch | Verify no duplicates, overflow or gaps and batch order is explicit |
| Highlight, underline and strike through | Local engine spike | Select text or drag over a region | Map PDF text quads into editable markup annotations | Test rotated text, mixed scripts and results opened elsewhere |
| Draw and add shapes | Local engine spike | Show drawing tools and undo | Write ink or shape annotations with appearance streams | Check paths, colors, undo and dimensions |
| Comments | Local engine spike | Select location and enter a local note | Write text annotations and allow edit/remove | Check author display, Unicode and ensure no collaboration request is implied |

## Delivered behavior

Open **Stamps & annotations** from Home. The existing text watermark still has its own entry. This tool adds PNG/JPEG watermarks with opacity and proportional sizing, selectable page-number formats, multiline headers and footers, editable date and label templates, vector Code 39 barcodes, and Bates numbering.

- Bates numbering follows the selected pages in document order with a configurable prefix, starting number and padding. For multiple PDFs, use **Merge PDF** to set the file order, then pass the result to Stamps & annotations for a continuous sequence in one output PDF.
- Dates use UTC for the automatic template and show the exact editable date before export. Headers and footers support explicit line breaks with up to six lines total. Text overlay glyph coverage follows the existing Noto Sans watermark rules.
- Highlight, underline and strike-through use user-selected regions on the page preview. Freehand ink, rectangles, ellipses and Unicode comments use editable PDF annotations with appearance streams. Users can place marks with touch, mouse or coordinate fields, edit draft comments, remove a draft, or undo the last mark. Existing annotations are carried through on the page. In-app editing applies to the current draft.
- Code 39 uses the basic uppercase alphabet, a 32-character limit, start and stop symbols, quiet zones and vector bars. Payloads that will not fit at the intended size are rejected. The character patterns were cross-checked against the [ZXing Code 39 reader](https://github.com/zxing/zxing/blob/master/core/src/main/java/com/google/zxing/oned/Code39Reader.java).
- Images are capped at 8 MiB and 12 megapixels. Combined inputs are capped at 20 MiB and output at 40 MiB. Each input PDF supports up to 2,000 pages and each draft supports up to 100 marks. Encrypted PDFs and unsupported page geometry are rejected. Both platforms reopen the result before staging it for preview and export.

## Verification

Android debug and host tests, three Android emulator fixtures, and the web production build passed. Fixtures checked rotation, cropped geometry, alpha masks, a Bates text layer, untouched pages, vector barcode output, Unicode comment contents, and all seven annotation appearances. Browser UI testing staged a numbered PDF and rendered an editable highlight. Poppler independently rendered all seven annotation types from the Android output.
 Pixel-run decoding recovered the expected Code 39 payload from a 300 dpi Poppler render. A physical scanner was outside this verification.
