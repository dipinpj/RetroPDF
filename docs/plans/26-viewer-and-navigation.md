# Viewing and navigation

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Next. Existing shipped rows are regression coverage and may be reused.

## Implementation

Extend the current paged viewer. Keep rendering lazy, navigation accessible, and external destinations explicit. Use platform pickers, native intents or browser download fallbacks as appropriate.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| PDF preview and page thumbnails | Shipped | Tap a file card to open the paged preview | Reuse current renderers and thumbnails | Check closed preview cleanup, zoom and protected placeholders |
| Search inside PDF | Local engine spike | Text query and next/previous match | Index extracted page text and map matches to coordinates | Test selection, accents and image-only pages |
| Jump to page and use bookmarks | Existing engines | Page field and bookmark list | Resolve page index or known destination and scroll into view | Validate range, nested bookmark targets and keyboard access |
| Open PDF links | Local engine spike | Tap a link and confirm external destination | Allow safe HTTP(S) links and internal page destinations | Reject executable actions and keep offline navigation functional |
| Two-page view | Existing engines | Toggle single and spread layouts | Show lazy page pairs with optional cover alignment | Test right-to-left order and narrow-screen fallback |
| Print PDF | External prerequisite | Use system/browser print with preview | Use Android print adapter or browser print flow | Check unavailable print services and scaling; printer is outside the app |
| Share finished PDF | External prerequisite | Native Share or Download button | Use Android URI grants or supported Web Share with download fallback | Check share cancellation, browser capability and no exposed private temp paths |
