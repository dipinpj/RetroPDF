# Extraction and comparison

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Later. Existing shipped rows are regression coverage and may be reused.

## Implementation

Expose extraction as a read-only operation. Use bounded decompression and link sanitation. Use independent text and visual compare modes so people understand what changed.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Extract embedded images | Local engine spike | Show image list and select formats | Export original streams where safe or decode to PNG/JPG | Test duplicates, masks and unsupported codecs |
| Extract file attachments | Local engine spike | List name, file type and size with explicit save | Resolve embedded-file references and export bytes | Sanitize filenames, cap expanded data, never auto-open attachments |
| Extract links, bookmarks and metadata | Existing engines | Show lists with optional JSON or CSV export | Walk page annotations, outline and metadata trees | Check broken links, duplicate names, nested data and safe CSV cells |
| Compare visually | Local engine spike | Side-by-side with changed-page overlay | Align pages by configurable policy and compare bounded rendered images | Test varying page sizes and font substitutions |
| Compare text | Local engine spike | Show added, removed and moved text | Normalize extracted text and diff by page/region | Verify page alignment; disclose OCR-dependent scanned content |
| Identify changed pages and report | Local engine spike | List changed pages and export report | Combine chosen compare modes into a reproducible summary | Cover inserted/deleted pages and avoid false precision |
