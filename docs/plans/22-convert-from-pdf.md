# Convert from PDF

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Next. Existing shipped rows are regression coverage and may be reused.

## Implementation

Reuse local page renderers. Stream output with bounded DPI/pixel count, and use ZIP for multiple artifacts. Keep rendered pages separate from editable document reconstruction.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| PDF to JPG or PNG | Existing engines | Select pages, format, quality and resolution | Render with Android PdfRenderer and web PDF.js | Validate output dimensions, order, colors and ZIP filenames |
| PDF to WebP or TIFF | Local engine spike | Offer formats the platform supports, with settings | Use local encoding adapters and spike portable TIFF and multipage support | Verify metadata, alpha, and supported offline codecs; hide unavailable formats |
| PDF to plain text | Local engine spike | Select pages and preview extracted text | Use local text extraction from the content layer | Detect scans, test Unicode and reading order limitations |
| PDF to Markdown or HTML | Limited | Choose text structure and export mode | Infer headings and reading order; offer page images for visual fidelity | Sanitize HTML and verify mixed columns; report heuristics |
| PDF to Word | Limited | Choose editable text or page-image fidelity mode | Reconstruct supported content as DOCX or embed rendered pages | Check columns, fonts, forms and tables; disclose uneditable image mode |
| PDF to PowerPoint | Limited | Choose image slides or supported editable objects | Create one slide per page with explicit size | Check mixed aspect ratios and output opens independently |
| Extract tables to CSV or Excel | Local engine spike | Select table region, review inferred rows and columns | Detect positions and export CSV/XLSX locally | Check multiline cells, merged columns and spreadsheet formula injection |
