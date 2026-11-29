# Organize pages

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · First. Existing shipped rows are regression coverage and may be reused.

## Implementation

Use the existing page-selection and preview flows. Model every output page as an original source/page reference or a blank page. Preserve page boxes and rotation, and remap supported destinations against the final sequence.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Split PDF | Shipped | Page ranges and fixed groups | Reuse Split and its ZIP export | Reject overlapping groups and invalid ranges; verify output order |
| Merge PDFs | Shipped | Ordered file list and page count | Reuse Merge and staged PDF export | Verify mixed page sizes and original input order |
| Extract pages | Shipped | Selected page order | Reuse Extract with shared page sequence model | Check ranges and verify page order and searchable text |
| Rotate pages | Shipped | Page selection and turn controls | Reuse Rotate and inherited rotation handling | Confirm unselected pages are unchanged and rotations compose |
| Reorder pages | Existing engines | Thumbnail grid, drag, and move buttons | Build target page sequence from stable page IDs | Keyboard moves and drag must produce identical order |
| Delete pages | Existing engines | Select pages and confirm count | Remove references from the sequence | Reject deleting every page; verify kept content and links |
| Duplicate pages | Existing engines | Duplicate selected pages | Insert new IDs referencing the same source pages | Verify each copy can move independently and stays within output cap |
| Replace pages | Existing engines | Select existing pages and choose a second file | Substitute references in the selected positions | Require equal counts for initial scope; reject encrypted donors |
| Insert pages | Existing engines | Choose source pages and insertion point | Splice imported references without touching either source | Test start, end, mixed rotations and resource collisions |
| Add blank pages | Existing engines | Insert blank and choose page size | Create empty pages sized from a nearby page or paper preset | Validate dimensions and resulting page count |
| Reverse page order | Existing engines | Reverse all or selected positions | Reverse ordered IDs for the selected positions | Verify partial reversal preserves other positions |
| Extract odd or even pages | Existing engines | Odd and Even shortcuts | Resolve visual page indices into Extract selection | Verify 1-based numbering and report empty selection |
| Interleave two PDFs | Existing engines | Choose front/back files and back-page order | Alternate references with explicit leftover behavior | Test flipped back scans, uneven counts and final blank |
| Split into individual pages | Existing engines | One file per page preset | Run Split with group size one and batch ZIP | Enforce output cap and verify numbered ZIP entries |


## Android and web delivery

**Implemented** The Home screen has an Organize pages tool with thumbnail selection, drag and move controls, reverse, duplicate, delete, and insertion. A second PDF can supply pages for insertion, equal-count replacement, or front/back interleaving. Blank pages use A4 or Letter. The existing Extract, Rotate, and Split screens provide visual page selection or the relevant page shortcuts.

Exports stay on the device and create a separate PDF. The result can be previewed, downloaded, or opened in another tool. Organized exports preserve page boxes and rotation. Supported direct and GoTo links are remapped to the first retained copy of their destination. Bookmarks, interactive form fields, signatures, and links to removed or unsupported destinations are omitted.

Browser smoke coverage verifies sequence, duplicates, blank sizes, crop boxes, donor pages, destination remapping, source preservation, and invalid sequences. Browser UI verification duplicated a page, inserted an A4 page, and rendered the resulting four-page PDF.
