# Page layout

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery status** · Implemented for Android and web.

## Implementation

Use a shared geometry model in PDF points with rotation and visible-box transforms. Reuse vector import for reimposition. Spike link, widget and annotation handling before offering transformations on interactive documents.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Crop pages | Existing engines | Drag crop guides on a preview | Write a visible CropBox while preserving source content | Clamp to the page and tell users cropped content remains recoverable |
| Trim white borders | Local engine spike | Preview suggested crop and let users adjust it | Use a bounded raster sample to detect margins, then apply boxes | Test colored backgrounds, faint text and pages with no detected margin |
| Resize to A4 or Letter | Existing engines | Choose paper, orientation and fit | Recompose into the target page with vector placement | Verify physical size, orientations and clipped-content warnings |
| Scale content | Existing engines | Scale percentage and anchor | Transform placed page content and supported coordinates | Reject invalid scales; check text, links and visible clipping |
| Add margins | Existing engines | Set edges in points or millimeters | Expand the canvas and translate content | Check dimensions and resulting offsets for rotated pages |
| Make page sizes consistent | Existing engines | Choose reference size and fit mode | Run resize consistently over selected pages | Check mixed boxes and orientations |
| Several pages per sheet | Existing engines | Grid, order and spacing controls | Place source pages as vector forms in a sheet grid | Verify reading order, padding and partial sheets |
| Split a two-page spread | Existing engines | Choose split line and reading direction | Create two clipped views per spread | Test rotated spreads; disclose recoverability of content outside the crop |
| Booklet printing order | Existing engines | Preview folded sequence and duplex settings | Impose page references and pad to multiples of four | Verify 4-, 8- and 12-page layouts and print orientation |


## Delivery notes

Open **Page layout** from Home and choose one of the nine actions. Leave the range empty to process the entire PDF. Pages per sheet and booklet export the selected pages in source order. Other actions keep the document order. Preview the staged PDF before saving or passing it to another tool.

- Crop uses draggable guides and exact percentages in the displayed orientation. White-border trim samples up to 192 pixels on the longest edge of each selected page, treats every nonwhite pixel as content, and adds a two-pixel buffer plus user-selected padding. All-white pages keep their original crop. Preview the suggested result and change padding to adjust it.
- Crop and trim write CropBoxes. Split spreads export two clipped vector views in the selected reading direction. Cropped or clipped content can still be recovered.
- Resize, scale, margins, reference-page sizing, grid and booklet use local vector placement. Recomposition also omits original annotations, links and bookmarks, including on pages outside a chosen range. Booklet pads the selection to a multiple of four and rotates the reverse side for long-edge duplex printing.
- Both platforms reject encrypted PDFs, interactive forms, signature permissions and nonstandard page units. The feature accepts up to 20 MiB and 2,000 source pages, and stages up to 40 MiB and 2,000 output pages. There is no external PDF service or additional engine dependency.

Shared tests cover geometric transforms with offset crop boxes and rotation, trim padding and blank pages, paper sizes, anchor and margin offsets, grid order, spread direction, booklet sequences for 4, 8 and 12 pages, and validation limits. The browser engine fixture covers vector form creation, data preservation and rejection of unsupported documents.

The Android emulator fixture verified a rotated, offset PDF through Letter resizing and automatic trim, including searchable text and unchanged source bytes. Browser UI verification exercised crop and automatic trim on a two-page PDF.
The final web build also generated and rendered a two-sided Letter booklet with long-edge duplex selected after the local server was stopped.
