---
name: Offline PDF Toolkit
description: A minimal, warm print-inspired PDF workspace for Android and responsive web.
colors:
  primary: "#8F392B"
  on-primary: "#FFFCF6"
  ink: "#24242C"
  muted: "#59534F"
  canvas: "#F8F2E7"
  surface: "#FFFCF6"
  outline: "#81766B"
  peach: "#F4D7C9"
  mint: "#DDE9D8"
  lavender: "#E8E0F2"
  gold: "#F3E5B7"
  focus: "#245F91"
  success: "#286247"
  error: "#A52D29"
typography:
  display:
    fontFamily: DM Serif Display
    fontSize: 2.75rem
    lineHeight: 1.1
  heading:
    fontFamily: DM Serif Display
    fontSize: 2rem
    lineHeight: 1.15
  body:
    fontFamily: DM Sans
    fontSize: 1rem
    lineHeight: 1.5
  metadata:
    fontFamily: IBM Plex Mono
    fontSize: 0.875rem
    lineHeight: 1.4
rounded:
  control: 10px
  card: 14px
  dialog: 18px
spacing:
  xxs: 4px
  xs: 8px
  sm: 12px
  md: 16px
  lg: 24px
  xl: 32px
  xxl: 48px
---

# Offline PDF Toolkit

## Overview

Design a calm, beautiful workspace for people who rarely edit PDFs. Use a warm paper palette, editorial serif headings, fine ink outlines, and small offset shadows. Let the document preview carry the visual weight. Every screen has one obvious next action and plain-language labels.

The full product runs in Kotlin and Compose Multiplatform on Android and responsive web. People can start immediately without an app account. PDF processing stays on the device. Use this design system across the entire toolkit, with Android and web variants where platform behavior differs.

## Colors

Use canvas for the page background, surface for cards, and ink for text and icons. Reserve brick red for the primary action. Give tool icons small pastel backing tiles, with ink icons and text. Use a matching icon and label for success, error, active, and selected states. Give focused controls a clearly visible blue outline. Use application colors around thumbnails and keep document content in its original colors.

## Typography

Use DM Serif Display for screen headings and important result titles. Use DM Sans for instructions, labels, and controls. Use IBM Plex Mono sparingly for file sizes, page counts, and page numbers. Set the body at 16 by default and let labels wrap with increased text size. Keep full filenames available to assistive technology and in file details when they truncate in compact cards.

## Layout

| Frame | Design behavior |
|---|---|
| Android phone, 390 × 844 dp | Single-column tool screens, two-column Home tiles where labels fit, system insets, and native pickers. Keep the primary action reachable above the keyboard. |
| Mobile web, 390 px, with a 320 px stress frame | Same file-first hierarchy, single-column workspace, browser picker and download. Preview stays inside the viewport with reachable close and page controls. |
| Tablet and narrow desktop, 768 px | Two-column Home where comfortable. Keep tool workspaces stacked when either preview or controls would become cramped. |
| Desktop web, 1440 px | Centered 1120 px workspace, up to four Home columns, preview and controls side-by-side for tools. Support drop, keyboard, and pointer. |

Use 16 px phone gutters and 24–32 px desktop gutters. Keep surfaces flat by default. The active document gets a crisp 2 × 3 px offset shadow and a fine outline. Reserve soft elevation for dialogs and sheets. Use a 48 dp Android tap area and 44 CSS px web tap area. Put labels under headings only when they explain a decision or required step.

## Components

| Component | Anatomy and behavior |
|---|---|
| App bar | Toolkit wordmark and Settings on Home. Tool title and Back inside a workflow. Web may show a compact Home link. |
| Add PDF | Large file entry card with one primary button. Desktop adds a drop target and visible keyboard equivalent. |
| PDF file card | First-page thumbnail, filename, and available page count or size. Thumbnail and filename open preview. Home has independent **Replace PDF** and **Remove PDF** icon buttons with accessible labels. Reuse the card for tool inputs, merge lists, and PDF outputs. |
| Tool tile | Icon, action name, optional one-line explanation. Standard, focused, pressed, and unavailable variants. Group specialized tools under **All tools**. |
| Tool workspace | Source card, operation settings, preview as needed, one primary action. Put optional settings in **Advanced options**. |
| Page strip or grid | Lazy thumbnails, page numbers, selection state, current page, and keyboard controls. Selection supports taps and direct page-range entry. Reordering also offers buttons so dragging is optional. |
| Viewer | Page canvas, page count, next/previous, zoom, and close. Show page thumbnails, page jump, search, bookmarks, two-page layout, links, print, or share on supported platforms and documents. |
| Job status | Current step and cancellation where supported. Use determinate progress only when available. Preserve input and settings on failure. |
| Result | File cards, one primary **Save PDF** or **Download PDF**, and **Use in another tool** for eligible PDF outputs. For multi-file jobs, choose an output to preview or reuse and offer **Save all as ZIP** or **Download ZIP**. |
| Report or data result | Compact summary, detailed findings on demand, and the appropriate JSON, CSV, ZIP, or other download action. |

## Motion

Use short, purposeful transitions with immediate feedback. Loading animations stop once the document is ready, the job is canceled, or the surface leaves the screen.

| Trigger | Motion direction | Timing |
|---|---|---|
| Splash | Two paper sheets align and a scan line passes once. Continue when ready. | Up to 450 ms for the decorative motion |
| Intro slide | A paper card moves a few pixels as Next or Previous changes the slide. Keep Skip visible. | 200 ms |
| Button or tool tile press | Move down 1–2 px and shorten the offset shadow. Release with a small spring. | 90 ms press, about 160 ms release |
| PDF selected | A paper silhouette appears immediately. One scan sweep plays while the thumbnail loads. The real page fades in within the same bounds. | 180–240 ms reveal |
| Split point or page reorder | The divider snaps to a page gap or the moved page settles into its new slot. Update the range label immediately. | 180–220 ms |
| Result ready | The output card rises about 8 px and fades in without shifting the surrounding workspace. | 220 ms |

With reduced motion, use immediate state changes or a brief opacity transition. Keep focus stable during motion. Reuse cached thumbnails, limit live previews to visible pages, and preserve the preview bounds during loading.

## Screens and navigation

| Screen | Composition |
|---|---|
| Splash and intro | Splash then three skippable slides about choosing a tool, on-device processing, and saving or reusing a result. Show Back, Next, Skip, and **Get started** as needed. Returning users open Home directly. |
| Home, empty | **Add PDF** first. Show Split, Merge, Compress, Extract, Rotate, Watermark, Protect, and Image to PDF. Allow a tool to open its picker directly. Image to PDF starts with images, independently of Home selection. |
| Home, selected | The active PDF card replaces the empty picker. Keep tools in the same positions. The selected file prepopulates compatible actions. Merge still prompts for additional inputs. |
| All tools | Use clear category headings and a simple list or grid. Show each action under its group, with brief capability text where it matters. |
| Tool configuration | Back, source previews, controls for the selected action, and a descriptive primary button such as **Split PDF** or **Compress PDF**. Show exact validation beside the relevant control. |
| Processing and result | Use one consistent surface with actual job state, preview, save or download, and reuse. Chaining returns to Home with the output selected. Canceling save keeps a prepared result available. |
| Settings and help | Android includes **Remove ads**, **Restore purchases**, privacy, and help. Web keeps privacy, help, and app information. Put platform or format limits alongside the affected action. |

## Full tool inventory

Generate all groups using shared templates. Specialized controls appear inside the relevant tool, so Home stays short.

| Tool group | Actions and design details |
|---|---|
| Split, Merge, Extract, Rotate | Split by ranges or individual pages, with visible boundaries and page counts. Merge shows a sortable file list. Extract highlights retained pages and offers odd/even selection. Rotate offers page selection and direction with an updated preview. |
| Organize pages | Reorder, delete, duplicate, replace, insert, add blank pages, reverse order, and interleave two PDFs. Use a page grid and show the resulting order. Confirm destructive selections before creating the new copy. |
| Page layout | Crop and trim borders, A4/Letter resize, scaling, margins, uniform page sizes, multiple pages per sheet, spread splitting, and booklet order. Show the page box or sheet preview and label units. |
| Compress and optimize | Presets **Recommended**, **High quality**, **Medium**, **Smallest file**, and **Custom**. Put supported quality and resolution options under Custom. Compare actual before/after sizes. Include grayscale, downsampling, cleanup, metadata removal, recovery where supported, fast web viewing where supported, and page/font/image inspection. |
| Stamps and annotations | Text/image watermark, page numbers, headers/footers, dates, stamps, labels, barcodes, Bates numbering, highlights, underlines, strike-through, drawing, shapes, and comments. Preview placement with a visible page scope. |
| Content editor | Add text and images, edit supported isolated content, recolor supported text, edit links and bookmarks, set document title/language, and adjust default layer visibility. Edit one focused property or item at a time. |
| Protect, redact and sign | Password protection and removal with valid credentials, printing/copying permissions, supported image-only redaction and sanitization, visible signatures, Android certificate signing, and signature verification. Use a lock placeholder for encrypted previews until a supported unlock path is available. Show what was verified, including any unavailable trust information. |
| Convert to PDF | Images and camera imports use a sortable strip. Other supported inputs include plain text, restricted HTML/Markdown, supported DOCX/XLSX/PPTX subsets, and DRM-free EPUB. Announce relevant fidelity limits before conversion. |
| Convert from PDF | Export JPG, PNG, supported WebP, TIFF, text, Markdown, HTML, Word, PowerPoint, and table data to CSV or Excel. Switch controls by output format. Show a table review step where extraction requires it. |
| Scan and OCR | Show edge detection, straighten/perspective, and contrast controls over the source image. Provide confidence feedback and editable review for supported printed text, with searchable PDF output where available. |
| PDF forms | Fill supported AcroForms, add text fields, checkboxes, dropdowns and unsigned signature fields, import/export form data, and flatten. Show a focused field editor and the effect of flattening before export. |
| Extract and compare | Inventory supported images, attachments, links, bookmarks and metadata. Compare visually or by selectable text, navigate changed pages, and export reports. Stack compared pages on narrow screens, with clear Before and After labels. |
| View and navigate | Paged preview with thumbnails, search, jump-to-page, bookmarks, links, optional two-page view, print, share, and download where supported. Keep touch controls accessible in mobile web. |
| Accessibility and publishing | Display structure tags, sibling ordering, and alternative text for existing Figure tags. Show accessibility and PDF/X-4 screening reports and an image-only PDF/A-2b archive action. Explain the loss of selectable text and interactive features before export. Label screening and independent validation separately. |

## Ads, purchases and privacy

- Android PDF tools stay usable offline and available for users on the free tier. Represent the optional one-time **Remove ads** purchase and **Restore purchases** in Settings. Show Play-provided price, pending, unavailable, canceled, restored, and owned states. Represent Google Play checkout as a system transition.
- Web remains free. On eligible pages, place a labeled ad slot away from the PDF workspace and its controls. Reserve its space only when needed so ads never shift the editing area.
- Model an eligible Android ad after a successful export at a natural transition. Keep selection, preview, processing, validation, result reuse, and checkout free of interruptions. When an ad is unavailable, the workflow continues.
- Show a useful offline state. Local PDF use continues where installed or cached assets are ready. Explain when a first web visit needs connectivity.

## States and accessibility

Design empty, loading, ready, invalid range, unsupported format, protected file, processing, canceled, failed export, completed result, and offline variants. Keep a generic file card if a thumbnail fails, with a retry action where supported. Example inline feedback is **Enter pages from 1 to 12**. Show useful counts and real values in result summaries.

Use predictable focus order, named icon buttons, visible focus indicators, high-contrast text, and 200% text scaling. Announce meaningful job state changes. After opening a viewer or dialog, move focus to its heading and restore focus to the trigger on close. Provide tap and keyboard alternatives for dragging, swiping, and zoom gestures. Use file names such as `invoice-extracted-20261127-093001Z.pdf` in prototype examples.

## Stitch prototype and handoff

Generate reusable components with loading, error, selected, disabled and reduced-motion variants. Create separate mobile and wide frames from the same tokens. Start with the connected path **Home → Add PDF → Split PDF → Preview result → Save or Use in another tool**. Add a mobile preview loading and retry path, an invalid range path, and a second linked flow **Compress → Compare sizes → Reuse in Rotate**. Include all tool families and Settings using the shared workspace layout.

Use neutral mock documents like invoices and manuals. Represent native file picking and Google Play checkout as platform transitions. Annotate motion triggers and reduced-motion behavior in the prototype. Handoff should include screen images, reusable tokens, and connected flows. The implementation target is Compose Multiplatform with shared components and existing ViewModels for Kotlin Android and web.

## References

- [Existing Google Stitch project](https://stitch.google.com/projects/7534272753852550354)
- [Existing UI plan and implementation notes](docs/plans/13-ui-design-brief.md)
- [Full PDF actions catalog](docs/plans/14-pdf-actions-catalog.md)
- [Play billing launch plan](docs/plans/11-google-play-billing.md)
- [Publishing tools and limitations](docs/plans/27-accessibility-and-publishing.md)
