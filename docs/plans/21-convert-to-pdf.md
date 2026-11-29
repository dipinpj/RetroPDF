# Convert to PDF

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Later. Existing shipped rows are regression coverage and may be reused.

## Implementation

Support each input through an isolated adapter with explicit fidelity. Use embedded local fonts and no background fetching of linked resources. Raster sources use the existing Image to PDF pipeline.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Images to PDF | Shipped | Order images, choose paper and preview fit | Reuse JPEG and PNG pipeline | Test EXIF, alpha and mixed aspect ratios |
| Scans and camera photos to PDF | Local engine spike | Capture or select images, review pages | Use platform camera permissions and route images into existing pipeline | Verify permission denial, rotation and multi-page capture |
| Plain text to PDF | Existing engines | Text file or text input with page options | Lay out text locally and embed fonts | Validate Unicode, wrapping, long lines and pagination |
| HTML to PDF | Local engine spike | Accept local HTML and preview a restricted subset | Render sanitized, self-contained HTML with print styles or platform renderer | Block document scripts and external fetches; check page breaks and fonts |
| Markdown to PDF | Local engine spike | Select Markdown and choose simple style | Parse locally to restricted HTML or direct PDF layout | Verify tables, lists, code blocks, and untrusted links |
| Word to PDF | Limited | Choose DOCX and review fidelity warning | Research a local document renderer and fonts with compatible distribution terms | Use layout fixtures for sections, fields and tables; no exact Office parity promise |
| Excel to PDF | Limited | Select sheets and print area | Prototype local workbook render with explicit formula/value and print rules | Test merged cells, chart limits, formulas and pagination |
| PowerPoint to PDF | Limited | Select slides and review supported objects | Prototype a slide renderer with supported fonts and media handling | Test vector shapes, charts, images and unsupported animations |
| Ebooks to PDF | Limited | Start with DRM-free EPUB selection | Parse chapters and render a supported reflow layout | Reject DRM-protected inputs; test Unicode, styles and pagination |
