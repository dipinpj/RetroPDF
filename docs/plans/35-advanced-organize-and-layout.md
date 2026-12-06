# Advanced organize and layout

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 2.

## Implementation

Extends Split, Merge, Organize, Page layout and Content editing with structure-aware options.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Split by bookmarks | Existing engines | Choose the bookmark level; preview resulting files with their titles | Use outline destinations to compute ranges; file names from bookmark titles | Nested outlines, missing destinations and duplicate titles handled |
| Split by file size | Existing engines | Target size per file, e.g. 10 MB for email | Greedy accumulation by measured page size, then verify each output | No output exceeds the target unless a single page does, which is reported |
| Split at separator pages | Existing engines | Blank or barcode separator; separators removed | Reuse blank-page detection | Works on batch scans |
| Merge with bookmarks | Existing engines | Switch in Merge: "Add a bookmark for each file" | Create a top-level outline item per input with the file name | Existing outlines nested under each file |
| Poster / tile printing | Existing engines | Choose sheet size, overlap and cut marks; preview the grid | Scale and clip the page into tiles with overlap margins | Reassembled tiles align within 1 mm |
| Page background and border | Existing engines | Colour or image background; border width and colour | Draw beneath (background) or above (border) page content | Text remains selectable; transparent PDFs handled |
| Letterhead overlay / underlay | Existing engines | Choose a one-page PDF; apply to all, first, or selected pages | Import the page as a form XObject and draw it below or above content | Mixed page sizes scale or centre per setting |
| Page labels | Existing engines | Ranges with styles: i, ii / 1, 2 / A, B and a prefix | Write `/PageLabels` number tree | Readers show the labels; Organize preserves them where possible |
| Auto-link URLs | Existing engines | Detect and preview links before applying | Text extraction with URL and email patterns, then link annotations over the glyph boxes | No duplicate links over existing ones |
| Table of contents page | Existing engines | From bookmarks; choose title and style; inserted at the start | Generate a page with linked entries and page numbers | Links resolve after insertion shifts page numbers |
| Embed attachments | Existing engines | Add files with descriptions | Write `EmbeddedFiles` name tree entries | Extract & compare lists them; size caps enforced |

## Android and web delivery

**Planned.** Shared logic in `commonMain`; Android uses PDFBox and web uses pdf-lib, with parity checked against shared fixtures.
