# Offline PDF Toolkit UI design brief

## Design reference

[Google Stitch design project](https://stitch.google.com/projects/7534272753852550354)

[Delivery roadmap](00-read-me.md) · [Architecture and libraries](01-architecture-and-libraries.md)

## Product and layout

On first launch, users see a short splash and a skippable three-slide introduction. After that, the toolkit opens on Home. The shared experience is **Choose tool → Pick files → Configure → Process → Save**. Android and responsive web share Compose Multiplatform components and design tokens. The website is free. Android Settings includes Remove ads and Restore purchases. Both platforms work without an app account.

| Surface | Layout |
|---|---|
| Android phone, 360–412 dp design frames | Top app bar with Back where relevant. Home uses a two-column tool grid when labels fit and a single column at narrow widths. Tool screens are single-column with a primary action near the bottom, above system insets and the keyboard. File selection and saving use system pickers. |
| Mobile web, 320–599 CSS px | One-column work area and touch-friendly file picker. Keep actions reachable with the keyboard open. Show a Save/Download button after processing. |
| Desktop web, 1024–1440 CSS px | Centered workspace, max width 1120 px. Home uses a four-column tool grid at wide widths. Tool details use a centered work area, with inputs and results in separate cards. Existing preview controls remain in their respective tool cards. |
| Intermediate widths | Switch to a single-column workspace when the preview or controls would become cramped. Keep the same logical reading and tab order. |

## Visual system

- Use a warm paper background (#F8F2E5), deep ink (#232433), dark coral actions (#9C3E28), and peach, lavender, mint and gold icon tiles. Use ivory cards with a fine edge and a small shadow.
- Use serif headings for the print-inspired look, platform sans for controls, and monospace for the PDF badge and intro progress. Keep tool names and plain-language descriptions visible.
- Use three motion treatments. The splash scans in short steps, the intro feeds and tilts its paper stack like a printer, and tool cards depress and spring back on press. Respect the system's reduced-motion preference where the platform exposes it. Keep motion decorative and preserve the reading order.
- Lead with Choose PDF or Add files. Once a file is selected, show its details and the relevant options. Put processing, errors, measured compression results and final export in distinct surfaces. Use the same theme for settings, validation, and each of the eight tools.

## Screen inventory

| Screen | Required elements |
|---|---|
| Splash | Toolkit title, layered paper artwork, and a short scanning animation. |
| Introduction | Three slides for choosing a tool, local processing, and saving a new copy. Provide Skip, Previous, Next, and Get started. Remember completion on the current device or browser. |
| Home | App title, a short privacy explanation, and eight tool cards with labels and descriptions. Android links to Settings. |
| Split PDF | File row, page count, Range or Fixed-size groups control, editable ranges or group size, generated file count, Split PDF button. |
| Merge PDF | Ordered file rows with thumbnails where available, page counts, Add files, Remove and Move up/down actions. Show total pages and Merge PDFs button. |
| Extract pages | Page selection, range field with example, selected count and output order. Keep the range field usable without thumbnails. |
| Rotate PDF | Preview and All or Selected pages. Counterclockwise, clockwise, Reset and Save rotated PDF. Show each affected page’s final orientation. |
| Image to PDF | Reorderable images, page size, orientation, margin and fit controls. Preview with white page background, then Create PDF. |
| Watermark PDF | Text, position, size, opacity, angle, page selection, preview and Apply watermark. |
| Password protection | Masked password and confirmation, Show password, recovery warning, and Protect PDF. Explain why existing protected files need their current password when prompted. |
| Compress PDF | Lossless mode, optional scan mode when supported, quality warning, Compress PDF, and result comparison with original and compressed sizes. Show “No size savings” for equal or larger output. |
| Export result | File name, page count or file count, known size, Download or Save, and Done. For multiple outputs, offer a ZIP download. Android can offer Share after a successful save. |
| Settings | Privacy and About. Android shows Remove ads, localized price when available, and Restore purchases. Web omits purchase controls. |
| Android purchase | Product title, price from Play, purchase action, restore entry and pending, unavailable and already-owned states. Google Play owns the checkout sheet. Ads can appear after a completed export at an eligible transition. |

## State and accessibility variants

- Empty shows one obvious Choose file action. Loading shows whether files are being inspected or processed. Use indeterminate progress when the engine cannot report a real percentage.
- Invalid input keeps the chosen files and options visible. Explain the exact correction inline. Example copy is “Enter pages from 1 to 12.” A locked file offers the password prompt or a change-file action.
- Processing blocks duplicate runs and offers cancellation where supported. Failed saves preserve the prepared output for retry when available. Offline web reload shows a helpful first-load message if the required assets are unavailable.
- Move focus to the error summary after validation when helpful and return focus after dialogs close. Announce meaningful processing and result changes. Check contrast, keyboard order, 200% text zoom, Android large text, and filenames that wrap or truncate with an accessible full name.
- Use shared components for ToolCard, FileRow, FilePicker, PageRangeField, PagePreview, PrimaryAction, JobStatus and ExportSummary. Create variants for loading, error, disabled and selected states. Include platform adapters for file pick, save, and Android billing.

## Figma handoff

Put tokens and components on one page and flows on another. Use auto layout, named variables and reusable component variants. Produce Android 390 dp, mobile web 390 px and desktop web 1440 px frames. Link the Split flow from home through configuration to the saved result, and include an invalid range and canceled save path. Mark native pickers and Play checkout as system transitions. Use the frames as references for shared Kotlin Compose code.

## Paste-ready generator prompt

> Design an original offline PDF toolkit with a retro print-shop look. Pair deep ink with warm paper, muted pastel icon tiles, serif headings, and compact raised cards. Show a short scanning splash, a three-slide introduction with Skip, a responsive Home grid with all eight actions, and a complete Split PDF flow with file selection, range validation, progress and a result card. Use plain-language descriptions for people who rarely work with PDFs. Include Android phone, narrow browser, and desktop browser frames. Keep app sign-in out of the flow and Android purchases in Settings.

## Generator options

- **Figma Make on Starter** offers limited free AI credits and works well for interactive mockups in Figma. Start by generating one flow. Check the plan table for availability of preview-to-editable-design-layer conversion. [Starter overview](https://help.figma.com/hc/en-us/articles/13838684089751-Starter-plan-overview) · [Figma pricing](https://www.figma.com/pricing/)
- **Google Stitch** generates mobile and desktop layouts from prompts. Google has documented a Paste to Figma workflow. Confirm the current export option and quota in your account before generating the full screen set. [Stitch](https://stitch.withgoogle.com/) · [Google’s Figma export announcement](https://developers.googleblog.com/en/stitch-a-new-way-to-design-uis/)
- **Penpot with MCP** is a free and open alternative if you can work in Penpot. The AI client may have its own limits. [Penpot MCP](https://penpot.app/penpot-mcp-server)

## Implementation verification

The Android debug build, Android host tests, Kotlin/Wasm production build, and browser Worker regression passed. The browser showed the three intro slides, preserved completion on reload, and opened all eight tool screens. The two-column phone and four-column desktop Home layouts were checked at 390 px and 1280 px. The browser picker automation timed out, and no Android device was attached for visual testing.

## File-first workflow and results

- Home offers **Add PDF** alongside the eight tool cards. The current Home selection is passed to PDF tools for the current session. Merge uses it as the first input and still asks for another file. Image to PDF always starts with images.
- The result card offers **Preview PDF** and **Use in another tool** before export. Android renders pages locally with page navigation. Web renders pages into a canvas using bundled PDF.js, with an option to open the local PDF in a separate tab. The preview module, Worker, fonts, and rendering assets are included in the offline cache. On split results, select the output first. **Save all as ZIP** and **Download all as ZIP** keep the whole batch available.
- Use in another tool returns to Home with the selected result ready to use. An output over the 20 MiB input limit remains exportable. Protection offers a preview of the unencrypted source before the operation and a password-required confirmation afterward.
- Filenames use the source stem, action and UTC timestamp, such as `invoice-extracted-20261127-093001Z.pdf`. Split outputs add `-01`, `-02`, and so on. Chaining keeps the earlier action tags and updates the timestamp.

The Android debug and Kotlin/Wasm production builds passed. Host tests covered split numbering, ZIP naming, and timestamp replacement. Browser tests used a synthetic two-page PDF to verify Home selection, Extract → Rotate without picking a file again, the rendered preview, and a timestamped download containing only the selected page. The browser test substituted a synthetic file for the native picker.

### PDF thumbnails

Home, selected PDFs in an action, Merge inputs, and generated PDFs use compact file cards. A card shows the filename and a first-page thumbnail. The thumbnail and filename open the paged preview. Home uses labeled replace and remove icons after a PDF is selected. Protected results use a locked placeholder. Thumbnail work stays local and uses a small render size. The loading sweep and page reveal follow the reduced-motion preference.

The browser showed a rendered Home thumbnail for a synthetic two-page PDF. The Home card opened the paged preview, including page 2. The same PDF was previewable from Extract, and the extracted output displayed its own clickable preview card. The replace and remove icons worked on Home.
