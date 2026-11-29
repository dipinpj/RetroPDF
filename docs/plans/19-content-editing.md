# Content editing

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery status** · Implemented for Android and Kotlin/Wasm web, with limited existing-object and XMP support.

## Implementation

Start with append-only editor operations. Keep edits in a reversible command list until output is staged. Prototype object identity, fonts and preserving non-edited streams before exposing in-place editing.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Add text and images | Existing engines | Place objects with drag, keyboard and undo | Append overlays with embedded font or image resources | Test selections, clipping, alpha and Unicode coverage |
| Replace or move existing content | Limited | Select supported text/image blocks and show restrictions | Parse graphics state and edit only objects the engine can safely identify | Reject unsupported fonts, shared objects and unsupported drawing operations |
| Change existing styles | Limited | Show available edits for a selected object | Adjust explicit colors or supported text operators in context | Verify subset fonts, transparency, and layout stays intact |
| Add or edit links | Local engine spike | Set hotspot and destination | Write or update link annotations and named destinations | Validate target pages and safe URL schemes; avoid activating document actions |
| Edit bookmarks | Existing engines | Show tree, rename and reorder entries | Update outline dictionaries and destination references | Check nested entries, moved targets and duplicate names |
| Edit document metadata | Existing engines | Fields for title, author, subject and keywords | Update Info and supported XMP fields consistently | Verify Unicode, clearing fields and metadata read in other viewers |
| Manage layers | Local engine spike | Show layer names and visibility toggles | Read and update Optional Content Groups and visibility defaults | Check alternate configurations and disclose hidden content remains in the file |

## Delivered behavior

Open **Home → Stamps & annotations → Open content editor**. Drag a placement box on a page preview or enter its coordinates. Queue edits, adjust placements, remove individual edits, or undo the last edit before applying. The app previews a new copy and retains the source PDF.

- Add text in an embedded Noto Sans font or place a proportionally fitted PNG or JPEG. Fonts and page geometry must support the requested placement. Text that exceeds the box is rejected.
- **Edit existing block** lists single, uncompressed page streams that contain a recognized, isolated text or image block. It supports moving those blocks, replacing ASCII text or the image, and changing eligible text to blue or black. Shared streams, subset or embedded fonts, clipping, unsupported graphics operators, and composite streams are outside this scope. An image replacement updates the rendered block. Original resources may remain in the file.
- Link hotspots accept HTTP(S), an internal page like **#2**, or an existing named destination like **@Section1**. The tool lists simple links, preserves their hotspot when changing the destination, and leaves chained or executable actions outside the editor. Inspection does not activate document actions.
- Bookmark edits use tree position, so duplicate titles are supported. Rename entries or move them among siblings. Nested entries and destinations move with the bookmark.
- Edit title, author, subject, and keywords together. Blank fields clear the corresponding values in document Info and supported XMP. When XMP is absent, the editor creates a synchronized packet. It preserves unsupported third-party XMP by rejecting that metadata edit.
- Layer edits set the default visibility of supported Optional Content Groups. Alternate configurations stay intact. Locked, mutually exclusive, and automatic-state groups are outside the editor. Hidden content remains in the file.

The editor uses the existing PDFBox and PDF-lib engines, with no new service or dependency. It accepts up to 100 queued edits, 2,000 PDF pages, and 20 MiB combined input. Images are capped at 8 MiB and 12 megapixels. A staged copy is capped at 40 MiB and reopened before export.

## Verification

Android debug build, host tests, two Android emulator tests and the web production build passed. Web worker fixtures checked shared-stream rejection, isolated text and image replacement, rotated crop boxes, existing and named links, nested bookmark reordering, Unicode Info and XMP, and default layer visibility with alternate configurations preserved. Browser UI testing queued page text and metadata, then exported and previewed the edited PDF after the local server stopped.
