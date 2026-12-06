# Platform integration

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 1. Affects every tool, so build before the next feature wave.

## Implementation

These are app-level capabilities rather than PDF operations. They live in the shell (`AppShell.kt`) and the platform workspaces (`AndroidPdfWorkspace`, `BrowserWorkspace`), and every tool benefits without changes.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Open with / Share to app | Platform APIs | The app appears in Android's "Open with" and Share sheets. An incoming file opens Home with the file in the dock | Android: `VIEW` and `SEND`/`SEND_MULTIPLE` intent filters for `application/pdf` and `image/*`; `MainActivity` hands the URI to the workspace. Web: File Handling API (`launchQueue`) and Web Share Target in the manifest where supported | Cold and warm starts; multiple images go to Image to PDF; files from Gmail, Drive and WhatsApp; revoked URI permissions show a clear error |
| Recent files | Platform APIs | A "Recent" row of up to 10 small book previews under the Home dock; long-press to remove | Android: persist URI permissions with `takePersistableUriPermission`; store name, URI and last-opened time locally. Web: names and times only; reopening asks for the file again | Removed or moved files show "No longer available" and drop out; clearing recents clears everything; nothing is uploaded |
| Batch mode | Existing engines | "Apply to several files" in Compress, Rotate, Watermark, Protect, Stamps and Convert. Choose files, then one settings panel, then one run | Shared `BatchRunner` loops the existing use case per file with cancellation between files. Output is a ZIP (web) or a chosen folder (Android) | Partial failures list the failed files and keep the successful outputs; caps of 30 files and 2,000 pages total; cancel stops after the current file |
| Undo after an action | Existing engines | After a result, the bar offers Done and a secondary "Undo" that restores the previous file in the dock | The workspace keeps the previous `WorkspacePdf` until the next action or 10 minutes | Undo after "Continue with another tool" restores the original; no temp files leak |
| Saved workflows | New UI on existing engines | "Save as workflow" after a result, e.g. Scan → OCR → Compress. Workflows appear as bento tiles | Serialize the tool chain and settings; run sequentially, passing results through the workspace | A changed tool version invalidates a step with a clear message; workflows can be renamed and deleted |

## Android and web delivery

**Planned.** Android ships Open with/Share and Recent files first; web follows with File Handling where the browser supports it and falls back to the picker elsewhere.
