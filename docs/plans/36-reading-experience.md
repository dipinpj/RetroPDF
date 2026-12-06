# Reading experience

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 2.

## Implementation

Improves the viewer so people can open, read and lightly mark up a document without leaving the app.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Read aloud | Platform APIs | Play/pause in the viewer; the current sentence highlights; speed 0.75–2× | Android `TextToSpeech` (offline voices); web `speechSynthesis`; text from the selectable layer | Works offline where voices are installed; scanned pages suggest OCR first |
| Night and sepia reading | Existing engines | Segmented Normal / Sepia / Night in the viewer | Colour matrix on rendered page bitmaps; images can be excluded | Smooth switching; export unaffected |
| Remember last page | Platform storage | Reopening a recent file returns to the last page | Store page index with the recent-file entry | Changed files reset to page 1 |
| Quick highlight | Existing engines | Long-press text, then Highlight / Underline / Copy | Text selection maps to glyph quads; writes standard highlight annotations on save | Highlights open correctly in other readers |

## Android and web delivery

**Planned.** Android first, using the existing viewer; web follows with the same controls.
