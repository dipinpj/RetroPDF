# Web pages and links

[Action catalog](14-pdf-actions-catalog.md) · [Additional actions](28-additional-actions.md) · [Architecture](01-architecture-and-libraries.md) · [UI system](../design/UI-SYSTEM.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Priority 1 for URL to PDF on Android.

## Implementation

The only network actions in the app. Both start only when the user types or pastes a link, fetch that single address directly from the device, and never use a third-party conversion service.

- **UI** · Follow the [UI system](../design/UI-SYSTEM.md): one `ToolkitWorkspace` with a single `ToolActionBar`, `PageGrid` for page choice, `ReorderableColumn` for ordering, `SegmentedControl` or `ChoiceChips` for options, at most one `Hint`. Results scroll into view and the bar ends at Done.
- **Logic** · Validate in a shared use case in `commonMain` before calling the injected platform port. Unsupported inputs return a typed result with a one-line reason shown in the UI.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) plus the checks below. Record tested formats, limits and Android/web decisions before marking an action ready.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Open PDF from link | Shipped | Catalog entry under Convert; URL field and Open PDF; returns Home with the file open | HTTPS only; up to 5 redirects, each HTTPS; 20 MiB cap; checks the `%PDF-` header | Redirect chains, non-PDF responses, oversized files and HTTP links all fail with one clear message |
| URL to PDF (web page) | Platform APIs | URL field, paper size and orientation, "Include background graphics" switch; page preview before saving | Android: an off-screen `WebView` loads the page, waits for load plus network idle, then prints through `createPrintDocumentAdapter` into a file. JavaScript stays on for layout; storage is cleared after each run | Long pages paginate; lazy images load before printing; a 30 s timeout; sites that block embedding show the reason |
| URL to PDF on the web | Limited | Shown with a one-line limitation, or hidden | Browsers block cross-origin page capture. Offer only same-origin pages, or open the page and suggest the browser's own Print to PDF | Never proxies through a server |

## Android and web delivery

**Planned.** URL to PDF ships on Android. Web keeps Open PDF from link (subject to CORS) and explains the browser limit for web pages.
