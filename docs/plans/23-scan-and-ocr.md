# Scanning and OCR

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Later. Existing shipped rows are regression coverage and may be reused.

## Implementation

Use an on-device image pipeline and optional OCR models. Gate model installation/download on user choice if not bundled. Benchmark peak memory and script-specific accuracy on Android and web independently.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Detect page edges | Local engine spike | Show auto-detected corners and editable guides | Run bounded image analysis locally | Test cluttered backgrounds, folded pages and low contrast |
| Straighten scans | Local engine spike | Preview deskew angle and allow reset | Estimate skew and rotate only selected page images | Check upside-down, text-light and low-confidence scans |
| Correct perspective | Local engine spike | Drag four corners | Warp the selected scan image with a perspective transform | Reject degenerate polygons and confirm correct crop |
| Clean backgrounds and improve contrast | Local engine spike | Before/after preview and strength slider | Apply locally bounded thresholding or contrast filters | Check faint text and avoid losing stamps or colored marks |
| Recognize text and extract from scans | Local engine spike | Choose pages, language and output format | Run local OCR and expose recognized text for review | Measure recognition accuracy, cancellation and model availability per platform |
| Make searchable PDF | Local engine spike | Choose pages, languages and review text confidence | Overlay position-mapped invisible OCR text on original scan pages | Verify searching, copy order, page geometry and absence of duplicated text |
