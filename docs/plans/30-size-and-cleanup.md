# Size targets and cleanup

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 1 for Compress to a target size; Priority 2 for the rest.

## Implementation

Extends Compress and Optimize. Every action produces a new copy and reports what changed (bytes saved, pages removed) using `SizeComparison` and mono labels.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Compress to a target size | Existing engines | Compress gets a "Target size" mode: chips for 100 KB, 200 KB, 500 KB, 1 MB, plus Custom. Shows the achieved size, or the smallest possible with a clear note | Binary search over image quality (35–92) and downsampling resolution (300→96 dpi), up to 8 passes; stop at the first output under the target | Hits common targets on scanned forms; never upscales; reports when only structural compression was possible; a cancel mid-search keeps the best result so far |
| Remove blank pages | Existing engines | Scan the file, then show candidates in `PageGrid`, pre-selected; the user confirms | Render pages at low resolution; count non-white pixels above a threshold, ignoring a 3% margin; text-layer length as a second signal | False positives on light-text pages are reviewable; a slider adjusts sensitivity; at least one page is always kept |
| Remove duplicate pages | Existing engines | Duplicates shown in pairs; the later copy is pre-selected for removal | Perceptual hash of the low-resolution render plus a text hash; flag pairs above 0.97 similarity | Near-duplicates with different signatures or stamps are not auto-selected |
| Flatten everything | Existing engines | One toggle list: annotations, form fields, layers | Merge appearance streams into page content; drop the AcroForm; set all optional content visible and remove the OCG configuration | Visual diff against the source shows identical rendering; fields no longer editable; signatures are removed with a warning |
| Remove annotations | Existing engines | Choose types: comments, highlights, ink, links, stamps | Filter `/Annots` by subtype on the selected pages | Links can be kept separately; form widgets untouched |
| Invert colours | Existing engines | Preview of the first page; apply to selected pages | Rasterise at 150–200 dpi and invert, or apply a colour-inversion transparency group for vector pages | Text remains selectable in vector mode; raster mode warns that text becomes an image |
| Black-and-white scan | Existing engines | Threshold slider with a live preview | Adaptive threshold (Sauvola) then 1-bit CCITT G4 or JBIG2-generic encoding | Significant size reduction on scans; thin strokes preserved |
| Remove restrictions | Existing engines | A separate action from Remove password: "Remove print and copy limits" | Re-save without the owner password when no open password is set; requires a confirmation that the user owns the rights | Encrypted-for-open files route to Remove password instead |

## Android and web delivery

**Planned.** All run on device on both platforms. Target-size compression ships first on Android, where PDFBox gives finer image control; web uses the same search with pdf-lib image re-encoding.
