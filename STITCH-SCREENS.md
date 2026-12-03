# Offline PDF Toolkit · Full screen brief for Google Stitch

## Instructions for Stitch

Use this file as the screen inventory and [DESIGN.md](DESIGN.md) as the visual system. Create a **full-height, separately named app frame for every numbered row**. Put the listed controls, document preview, and primary action into each frame. A screen that opens a sheet must show the sheet in context over the full screen. A tool mode can reuse components and navigation while showing its own working state. When a row combines distinct actions or modes, generate a full frame for each, using a suffix on the row ID. For example, O04 becomes O04a · Insert pages, O04b · Replace pages, and O04c · Add blank page. Include those suffixes in the frame index.

Make one named group for each section below. Generate one group per Stitch run if canvas capacity is limited. Keep completed groups and reuse their components in later runs. Use the screen IDs in frame names, such as **P01 · Split PDF · Android**. Connect all Home tool tiles and All tools entries to their corresponding frames. Link the primary action, Back, Preview, Save/Download, and Use in another tool wherever applicable.

| Target | Frames to generate |
|---|---|
| Android phone | Every row, except rows labeled Web. Use 390 × 844 dp as the design frame. |
| Mobile web | Every shared row and Web row. Use 390 × 844 px and stress-check the shell, viewer, and result at 320 px wide. |
| Desktop web | Every shared row and Web row. Use 1440 × 900 px with a centered workspace and preview alongside controls when appropriate. |

Use warm paper, ivory panels, deep ink, brick red for primary actions, small pastel icon tiles, and restrained offset shadows. Use one primary action per screen and short labels. Keep special effects tied to events. Use a one-pass scan sweep when a PDF loads, a snap when a page changes position, and a short reveal for results. Include immediate transitions for reduced motion.

## A · App entry and Home

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| A01 | Splash | Centered paper stack and wordmark, one short scan pass, then forward automatically. Android. |
| A02 | Intro · Pick a tool | One document and tool-selection illustration, Skip, progress dots, Next. |
| A03 | Intro · Edit on your device | Selected PDF card, local processing explanation, Back, Skip, Next. |
| A04 | Intro · Save or keep editing | Result card illustration, Back and Get started. |
| A05 | Home · Empty | Add PDF first, a compact grid of eight everyday tools, All tools, Settings. Desktop drop target has a button equivalent. |
| A06 | Home · Preview loading | Filename appears immediately, fixed-size paper thumbnail plays a single sweep, tools stay in place. |
| A07 | Home · PDF selected | Clickable thumbnail and filename, available count and size, labeled replace and remove icons, the same tool grid. Use Image to PDF without changing the selected PDF. |
| A08 | All tools | Search field and expandable categories. Show action names and one-line descriptions; tap opens the action directly. |
| A09 | All tools · No matches | Keep search focus and query visible, show Clear search. |
| A10 | Remove selected file | Home context with remove confirmation when needed. Keep the file on disk and clear only the active selection. |

## P · Everyday PDF tools

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| P01 | Split PDF | Source preview, page strip with dividers, ranges field and individual-pages mode, output count, Split PDF. |
| P02 | Split PDF · Invalid range | Keep the source and selected settings. Show the valid page bounds inline and focus the range field. |
| P03 | Merge PDFs | Sortable named files with thumbnails, add and remove controls, order buttons, Merge PDFs. |
| P04 | Extract pages | Page grid, selected count, range input and odd/even shortcuts, Extract pages. |
| P05 | Rotate PDF | Selected page thumbnails, left and right direction controls, rotated preview, Apply rotation. |
| P06 | Image to PDF | Photo grid with add or camera where available, reorder, supported page size and layout options, Create PDF. |
| P07 | Watermark PDF | Text and image mode, live page preview, position, opacity, page scope, Add watermark. |
| P08 | Protect PDF | Password and confirmation, reveal toggles, password help and available permissions, Protect PDF. |
| P09 | Compress PDF | Recommended, High quality, Medium, Smallest file and Custom presets, preview and input size, Compress PDF. |
| P10 | Compress PDF · Custom | Quality and resolution controls where available, labeled values, Reset and Compress PDF. |

## O · Organize pages and page layout

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| O01 | Reorder pages | Numbered thumbnails, drag handles, move earlier/later controls and updated order, Apply order. |
| O02 | Delete pages | Selected page count, selection highlights and remaining count, Delete selected pages from the copy. |
| O03 | Duplicate or reverse pages | Duplicate selected pages or reverse the order, compare old and new sequence, Apply. |
| O04 | Insert, replace or add blank pages | Destination page position, incoming file or blank page settings, preview sequence, Apply. |
| O05 | Interleave PDFs | Two labeled input stacks, preview of alternating pages, Interleave PDFs. |
| O06 | Crop or trim borders | Page outline, crop handles and numeric fields, page scope, Apply crop. |
| O07 | Resize, scale or add margins | A4/Letter and available sizing options, units, original and proposed page boundaries, Apply layout. |
| O08 | Make page sizes consistent | Show the target and mixed source sizes, preview, Apply page size. |
| O09 | Multiple pages per sheet | Sheet layout and page count, orientation, preview, Create PDF. |
| O10 | Split spreads or create a booklet | Spread divider or booklet sheet sequence with front and back preview, Create PDF. |

## E · Optimization, stamps and content

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| E01 | Optimize PDF | Cleanup, grayscale, downsampling and supported fast web viewing. Show the selected option and its effect, Optimize PDF. |
| E02 | Recover PDF | File preview or file placeholder, recoverability result, supported recovery path, Prepare recovered copy. |
| E03 | Inspect PDF | Page dimensions, fonts, images and metadata grouped in a readable report, Export report where available. |
| E04 | Page numbers, headers and footers | Value fields, placement and page scope, page preview, Apply. |
| E05 | Dates, stamps and labels | Preview the selected stamp and placement, Apply stamp. |
| E06 | Barcodes and Bates numbering | Value or sequence, validation, placement, preview, Apply. |
| E07 | Highlight, underline or strike through | Markup mode, page selection, active markings, Apply annotations. |
| E08 | Draw, add shapes or comments | Focused canvas controls, undo, editable color or comment field, Apply annotations. |
| E09 | Add text or images | Page canvas, selection handles, an insertion panel and preview, Apply. |
| E10 | Edit existing content | Choose supported isolated content, replace or move it, supported recolor controls, Apply edit. |
| E11 | Edit links and bookmarks | List, label, destination, add or edit controls, Preview destination and Apply. |
| E12 | Document metadata | Title and language, example language tag, inline validation, Save metadata. |
| E13 | Layers | Named layer list with default visibility controls and preview, Apply visibility. |

## S · Security, signing and publishing

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| S01 | Open protected file | Lock placeholder, password field, incorrect-password feedback, Continue or Change file. |
| S02 | Remove password or set permissions | Explain which permission or password is changing, confirm source credentials as needed, create a new copy. |
| S03 | Redact | Select areas on supported image-only files, preview redaction boxes, confirm permanent removal in the copy, Apply redaction. |
| S04 | Sanitize PDF | Show supported categories of hidden data and removal summary, Sanitize PDF. |
| S05 | Add visible signature | Draw or use an available signature source, position preview, Apply visible signature. |
| S06 | Certificate signing | Credential picker as an Android system transition, summary and consent, Sign PDF. Android. |
| S07 | Verify digital signature | Show integrity and trust findings independently, with unavailable verification evidence called out. |
| S08 | Accessibility structure | Structure tree, add page-level sections where supported, move sibling tags earlier or later, Prepare copy. |
| S09 | Figure alternative text | Figure tag picker, plain-text description, save a revised copy. |
| S10 | Accessibility checks | Title, language, structure and Figure findings, manual review checklist, Download report. |
| S11 | PDF/A-2b archive | Explain image-only output and loss of text selection, forms, links and tags before rendering, Prepare archive copy. |
| S12 | PDF/X-4 screening | Show output intent, page boxes and font findings with screening scope and independent preflight note, Download report. |

## C · Conversion, scan and OCR

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| C01 | Convert to PDF · Text or markup | Plain text, HTML or Markdown input, allowed features, formatted preview, Create PDF. |
| C02 | Convert to PDF · Office or ebook | File card, format-specific fidelity note for supported Office subsets or DRM-free EPUB, preview when available, Create PDF. |
| C03 | Convert from PDF · Images | Format, page range and supported resolution, preview, Export images. |
| C04 | Convert from PDF · Text or markup | Text, Markdown or HTML selector, supported text preview and page range, Export. |
| C05 | Convert from PDF · Word or PowerPoint | Format and conversion scope, page selection and fidelity note, Export document. |
| C06 | Extract tables | Page selector, editable review grid, CSV or Excel choice, Export table. |
| C07 | Capture or import scan | Camera or file import, scan thumbnails with retake and reorder, Continue. |
| C08 | Clean scan | Edge handles, straighten, perspective and contrast controls, Apply scan settings. |
| C09 | Recognize text | Page scope, supported language information, recognition progress, Recognize text. |
| C10 | Review OCR | Original image and editable recognized text, review uncertain output, Export text or Create searchable PDF when available. |

## F · Forms, extraction and comparison

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| F01 | Fill PDF form | Page preview and field list, required field errors, Save filled copy. |
| F02 | Add form fields | Palette for text, checkbox, dropdown and unsigned signature fields, placement and field options, Apply fields. |
| F03 | Import or export form data | Named local file, data preview, compatible field count, Import values or Export data. |
| F04 | Flatten PDF form | Show form preview and explain which controls become fixed in the output, Flatten form. |
| F05 | Extract embedded images | Thumbnail inventory with selection and available format, Export selected. |
| F06 | Extract attachments | Named attachment list, selection and size, Export selected. |
| F07 | Extract document details | Links, bookmarks and metadata in navigable lists, Export report. |
| F08 | Compare PDFs · Setup | Before and After file cards, visual or text mode, page scope, Compare PDFs. |
| F09 | Compare PDFs · Differences | Changed-page navigation, side-by-side comparison on desktop and stacked views on mobile, Export comparison report. |

## V · Viewer, jobs and exports

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| V01 | PDF viewer · Loading | Fixed page bounds, single scan sweep, accessible loading status with Close available. |
| V02 | PDF viewer · Page ready | Document title, scrollable page canvas, page count, next/previous, zoom and Close. |
| V03 | PDF viewer · Navigation | Thumbnail rail or mobile sheet with page jump, bookmarks and selectable text search. Include a no matches state. |
| V04 | PDF viewer · Two-page view | Two-page spread on a wide view, jump and page controls. Use a single page when width is insufficient. |
| V05 | PDF viewer · Preview failed | Filename, plain-language reason if available, Retry, and optional open in browser or supported viewer. |
| V06 | Processing | Source and current task step, real progress if supplied, Cancel where supported. |
| V07 | Processing · Canceled or failed | Preserve source and options, show reason, Return to tool or Retry. |
| V08 | Result · Single PDF | Clickable thumbnail, filename and size, Save PDF or Download PDF, Use in another tool. |
| V09 | Result · Multiple PDFs | File list with thumbnail per output, selection, Preview, save selected, ZIP and reuse the selected output. |
| V10 | Result · Compression | Source and result sizes, measured difference, preview, Save or Download. Show a neutral result message if the copy grew. |
| V11 | Result · Protected file | Locked thumbnail placeholder, filename, password-required message, Save or Download. |
| V12 | Result · Images or report | Gallery or report summary, individual export and batch ZIP where applicable. |
| V13 | Save, share or print | Preview or result behind the sheet. Show Android system save/share/print and supported web download or print transitions. |
| V14 | Export · Canceled or failed | Keep the prepared result and offer Retry save or download. |
| V15 | Reuse result | Home with the new output selected, filename and thumbnail visible, compatible tools ready to open. |

## M · Settings, offline and monetization

| ID | Full screen | Visible layout and primary action |
|---|---|---|
| M01 | Settings | Privacy, help and app information. Android also has Remove ads and Restore purchases. |
| M02 | Remove ads | One-time purchase benefit and localized Play price, purchase CTA and restore link. Android. |
| M03 | Play checkout and purchase outcomes | Checkout transition and separate pending, canceled, unavailable, verified and already-owned variants. Android. |
| M04 | Restore purchases | Loading and restored, nothing found, offline and retry states. Android. |
| M05 | Privacy and help | Explain local file handling, offline use, and how to get help. |
| M06 | Offline | Installed or cached tools stay accessible. Web first-load failure has a clear Retry when connected action. |
| M07 | Android ad transition | Example after an eligible successful export, with a return to the prepared result. Android. |
| M08 | Web ad placement | Labeled placement on an eligible page away from the active editor and its controls. Web. |

## Coverage and prototype checks

- Export the entire set with a frame index. Mark each screen ID as generated when the Android, mobile web, and desktop web variants required by the table are present.
- Link all intended routes, including every standard tool from Home, all specialist actions via All tools, a failed thumbnail with retry, a canceled save with retry, and at least two chained operations through Home.
- Generate separate visual variants where a row lists multiple outcomes, such as purchase pending and purchase canceled. Keep each state attached to a full-screen frame with its own name. Preserve the real platform capability labels, especially for web, OCR, signatures, and publishing checks.
- Use fictional documents for preview thumbnails. Check labels at 200% scaling, focus order, touch targets, long filenames, mobile viewer overflow, and reduced-motion variants.
- Treat screen IDs as frame names for design handoff. Use visible interface labels such as **Split PDF** and **Download PDF** in the app.

### Paste into Stitch with both Markdown files

> Create the full Offline PDF Toolkit UI set using STITCH-SCREENS.md for screen coverage and DESIGN.md for styling. Generate a full-height frame for every named screen and its applicable platform layouts. Use the IDs as frame names. Organize in groups A, P, O, E, S, C, F, V and M. If you can only generate one group at a time, finish all screens in that group and list the frame IDs created so I can continue with the remaining groups. Reuse the same components and connect all app routes.
