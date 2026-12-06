# Fill & Sign

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 1.

## Implementation

A single quick flow for the most common real-world job: fill a non-interactive form, tick boxes, add a date and sign. It reuses the content editor and stamps engine but presents one canvas.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Fill & Sign canvas | Existing engines | Full-bleed page with a floating toolbar: Text, ✓, ✕, Date, Initials, Signature. Tap to place; drag to move; pinch to resize | Overlay model in `commonMain` (`FillMark`: kind, page, rect, value); written as page content on export | Placement survives rotation and different page sizes; export matches the preview within 1 pt |
| Saved signatures and initials | Platform storage | Draw (with smoothing), type (three script styles), or photograph a signature. Up to three saved; manage from Settings | Stored as vector paths or PNG with transparency in local app storage only; never synced | Photographed signatures get automatic background removal; deleting removes all copies |
| Text, ticks and dates | Existing engines | Font size follows the box you draw; date format from the device locale | Embedded subset font (Noto Sans) for text | Non-Latin input either renders or shows the unsupported-glyph message |
| Interactive form shortcut | Existing engines | If the PDF has AcroForm fields, offer "Fill fields" (opens PDF forms) alongside the free canvas | Detect fields on open | Both paths produce the same final appearance |

## Android and web delivery

**Planned.** Android and web share the overlay model and UI. Certificate signing remains in Redact & sign (Android only).
