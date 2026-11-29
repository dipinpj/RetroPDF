# Viewing and navigation

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Implemented for Android and Kotlin/Wasm web within the limits below.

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


## Delivered behavior

Tap a PDF card on Home or a generated PDF result to open the viewer. Use **Previous**, **Next**, or zoom, then open **Viewer options** for page navigation, nearby thumbnails, search, links, bookmarks, printing, and sharing. The viewer renders the active page or spread and releases page images and pending work when closed. Protected PDFs show an unlock message.

- **Find text** matches case and accent variations in the PDF's selectable text and highlights approximate glyph or text-run positions. Navigate between matches and select the text excerpt or open **Selectable page text**. Scanned images need a searchable text layer before text search can find them.
- **Go to page** validates the displayed page range. **Bookmarks** includes nested destinations, and **Links** offers a keyboard-accessible alternative to tapping a link on the page. Internal destinations stay in the viewer. External links must use HTTP(S), and the viewer asks before handing the displayed address to the browser.
- **Two-page view** supports an optional separate cover and right-to-left ordering. Narrow screens automatically show one page at a time.
- **Print PDF** opens the Android system print adapter, using the original page sizes and honoring selected print ranges. Web builds a raster print preview for PDFs of up to 30 pages. For larger documents or blocked popups, open the original PDF in a new tab and use the browser's PDF print control. Physical output and scaling depend on the browser, print service, and printer. [Android printing API](https://developer.android.com/reference/android/print/PrintDocumentAdapter.html)
- **Share PDF** uses a temporary Android content URI with read permission. Web uses file sharing when supported and falls back to downloading the PDF. Canceling Web Share leaves the viewer open without starting a download. [Web Share API](https://developer.mozilla.org/en-US/docs/Web/API/Navigator/share)

The viewer accepts PDFs up to 40 MiB. Search checks up to 300 pages, 24,000 characters or glyphs per page, 600,000 normalized characters overall, and 200 matches. Reading order and highlight placement can be approximate in rotated, multi-column, or stylized text. Printing and sharing use local files. Android uses PdfRenderer and PDFBox. Web uses the bundled PDF.js renderer. [PDF.js page API](https://mozilla.github.io/pdf.js/api/draft/module-pdfjsLib-PDFPageProxy.html)

## Verification

- The Android emulator verified case- and accent-insensitive search, highlight boxes, selectable text, nested bookmarks, blocked non-HTTP(S) links, cover alignment, and print-range PDF generation with original page geometry.
- Android Chrome exercised the production viewer at 390 px and 1,000 px. The fixture verified page jumps, nested bookmarks, annotations, external-link confirmation, match navigation and highlights, selectable text, thumbnails, zoom, the narrow-screen fallback, right-to-left spread ordering, protected and invalid PDF states, and print preview rendering. The test simulated the share capability and cancellation responses and checked that unsupported sharing downloaded the PDF.
- The Android debug APK and production web build passed. Physical printers, native share targets, physical devices, and mobile Safari remain release checks.
