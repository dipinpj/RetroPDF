# More conversions

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 1 for HEIC and PDF to long image; Priority 2 for the rest.

## Implementation

Adds formats to Convert to PDF, Image to PDF and Convert from PDF. Parsers run on device; anything a format feature can't support is listed in the result note.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| HEIC/HEIF to PDF | Platform APIs | Accepted directly in Image to PDF | Android: `ImageDecoder` (API 28+), with EXIF rotation applied. Web: a bundled WASM decoder only if under about 1 MB, otherwise a clear unsupported message | iPhone photos keep orientation; 16 MP cap still applies |
| Multi-page TIFF to PDF | Existing engines | Each TIFF page becomes a PDF page | Android: decode TIFF frames (Apache Commons Imaging or a small reader); web: UTIF.js | CCITT and LZW TIFFs; page sizes from DPI tags |
| SVG to PDF | Existing engines | Single SVG per page | Render to vector with a constrained SVG subset (paths, text, gradients); rasterise unsupported effects at 300 dpi | No external resources are fetched |
| CSV to PDF | Existing engines | Table preview, header row switch, landscape default | Reuse the spreadsheet layout from Excel to PDF | Delimiter and encoding detected; very wide tables scale to fit or split across pages |
| ODT / RTF to PDF | Existing engines | Same as Word to PDF | Parse the ODF XML or the RTF control words into the shared document model | Headings, lists, tables and images; unsupported features listed |
| PDF to long image | Existing engines | Choose pages, width (1080/1440/2048), gap and background; preview of the stitched strip | Render pages at the chosen width and stack into one PNG/JPG; split into several images above 16,000 px | Fits chat-app limits; memory stays bounded by streaming rows |
| PDF to SVG | Existing engines | One SVG per page in a ZIP | Convert vector content and embedded images; text as text where fonts allow | Opens in browsers and design tools; scans become embedded images |

## Android and web delivery

**Planned.** HEIC and long image ship first on Android. Web adds each format only when its decoder fits the offline bundle budget.
