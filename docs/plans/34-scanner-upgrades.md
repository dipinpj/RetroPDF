# Scanner upgrades

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 1 for multi-page capture and ID card mode.

## Implementation

Extends Scan & OCR from cleaning existing images to capturing documents with the camera.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Multi-page capture | Platform APIs | Full-screen camera with live edge overlay; auto-capture when edges are steady for 0.8 s; a thumbnail tray to reorder (`ReorderableColumn`) or retake | Android: CameraX with frame analysis reusing `findCorners`. Web: `getUserMedia` where available | Works in low light with a torch toggle; captures stay on device; an interrupted session keeps captured pages |
| ID card mode | Existing engines | Capture front, then back; both placed on one A4 page at true size | Card aspect 85.6 × 54 mm; perspective-correct then place at actual size | Prints at true scale; both sides upright |
| Scan filters | Existing engines | Original, Magic colour, Greyscale, B&W as `SegmentedControl` with live preview | Shared filter functions on the corrected bitmap | Preview and export match |
| Auto-rotate by text direction | Existing engines | Automatic, with an undo chip | OCR orientation detection (ML Kit on Android; Tesseract OSD on web) | Upside-down and sideways pages corrected; ambiguous pages unchanged |
| QR and barcode reading | Platform APIs | Detected codes listed under the scan with a Copy button | ML Kit barcode scanning (Android); a WASM decoder on web | Codes are only shown and copied, never opened automatically |

## Android and web delivery

**Planned.** The camera flow ships on Android first; web offers multi-page capture where the browser grants camera access.
