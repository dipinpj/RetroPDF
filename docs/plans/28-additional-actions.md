# Additional PDF actions

[PDF actions catalog](14-pdf-actions-catalog.md) · [UI design brief](13-ui-design-brief.md)

These actions fill gaps found in the December 2026 review. Each group has a full implementation plan:

| Plan | Covers |
|---|---|
| [29 · Platform integration](29-platform-integration.md) | Open with / Share to app, Recent files, Batch mode, Undo, Saved workflows |
| [30 · Size targets and cleanup](30-size-and-cleanup.md) | Compress to a target size, remove blank or duplicate pages, flatten, remove annotations, invert, B&W, remove restrictions |
| [31 · Fill & Sign](31-fill-and-sign.md) | One-canvas fill, ticks, dates, saved signatures and initials |
| [32 · Web pages and links](32-web-pages-and-links.md) | URL to PDF, Open PDF from link |
| [33 · More conversions](33-more-conversions.md) | HEIC, TIFF, SVG, CSV, ODT/RTF to PDF; PDF to long image and SVG |
| [34 · Scanner upgrades](34-scanner-upgrades.md) | Multi-page capture, ID card, filters, auto-rotate, QR reading |
| [35 · Advanced organize and layout](35-advanced-organize-and-layout.md) | Split by bookmarks/size/separator, merge bookmarks, poster, backgrounds, letterhead, page labels, auto-links, TOC, attachments |
| [36 · Reading experience](36-reading-experience.md) | Read aloud, night/sepia, remember page, quick highlight |

All new screens follow the [UI system](../design/UI-SYSTEM.md). All run on the device unless marked **Network**. Priority 1 items are the ones people search for most on mobile.

## Priority 1

| Action | Category | Notes |
|---|---|---|
| Open with / Share to app | Platform | Register Android `VIEW` and `SEND` intent filters for `application/pdf` and images. Web: File Handling API and Web Share Target where supported. The incoming file becomes the Home selection. |
| Recent files | Platform | Last 10 files on Home, stored locally. Android keeps persisted URI permissions. Web keeps names only; reopening asks for the file again. |
| Compress to a target size | Optimize | "Under 100 KB / 200 KB / 500 KB / 1 MB / custom". Iterate image quality and resolution until the output fits, or report the smallest achievable size. Common for exam and government portals. |
| Fill & Sign | Edit | One quick flow: text, tick, cross, date, initials, and a saved signature (drawn, typed, or photographed). Signatures are stored on the device only. |
| HEIC/HEIF to PDF | Convert | Android decodes with `ImageDecoder` (API 28+). Web needs a bundled decoder; ship only if size is acceptable. |
| PDF to long image | Convert | Stitch pages into one tall JPG/PNG with a width cap and optional gap. For sharing in chat apps. |
| Batch mode | Platform | Apply one action with the same settings to many files. Output is a ZIP or a folder. |
| Scanner: multi-page capture, ID card mode | Scan | Auto-capture when edges are stable. ID card places front and back on one A4 page. |
| URL to PDF | Convert · **Network** | Render a public web page to PDF. Android: offscreen `WebView` with `createPrintDocumentAdapter`. Web: same-origin and CORS limits make this unreliable, so it is Android-first. Fetches only the page the user typed; no third-party service. |
| Open PDF from link | Convert · **Network** | Implemented. Moved from Home to its own catalog entry. |

## Priority 2

| Action | Category | Notes |
|---|---|---|
| Remove blank pages | Organize | Detect near-empty pages by rendering at low resolution with an ink threshold; review before removal. |
| Remove duplicate pages | Organize | Hash rendered pages and text; review before removal. |
| Split by bookmarks, file size, or separator page | Organize | File-size split targets email limits. |
| Merge with one bookmark per file | Organize | Option inside Merge. |
| Flatten everything | Optimize | Annotations, form fields, and layers in one action. |
| Remove all annotations | Optimize | |
| Invert colours / black-and-white scan | Optimize | |
| Remove restrictions | Protect | Owner-password removal, named separately from "Remove password". |
| Poster / tile printing | Layout | Split one large page across several sheets with overlap marks. |
| Page background, border, letterhead overlay | Layout | Overlay or underlay another PDF page. |
| Page labels | Content | i, ii, iii then 1, 2, 3. |
| Auto-link URLs, table of contents page, embed attachments | Content | |
| Multi-page TIFF, SVG, CSV, ODT/RTF to PDF | Convert | |
| PDF to SVG | Convert | |
| Scan filters, auto-rotate by text direction, QR/barcode reading | Scan | |
| Viewer: read aloud, night/sepia mode, remember last page, quick highlight | View | Read aloud uses platform text-to-speech offline. |

## Out of scope

Anything that sends documents to a server: cloud OCR, e-signature requests, cloud storage sync, AI summaries through an API. URL to PDF and Open from link are the only network actions, and both start only when the user types a link.
