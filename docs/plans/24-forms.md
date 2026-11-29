# PDF forms

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Later. Existing shipped rows are regression coverage and may be reused.

## Implementation

Start with AcroForms and keep field editing separate from visual annotations. Verify appearances across viewers. Handle unsupported dynamic form technologies with a clear message.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Fill fields | Local engine spike | Navigate recognized fields and validate required inputs | Write form values and refresh appearance streams | Test text, checkboxes, radios and saving/reopening |
| Create text fields and checkboxes | Local engine spike | Place widgets with labels and required flags | Create AcroForm fields and page annotations | Check unique field names, rotated pages and accessibility labels |
| Add dropdowns and signature fields | Local engine spike | Define options or an empty signing box | Create choice fields and unsigned signature widgets | Validate selections and keep actual certificate signing separate |
| Import and export form data | Local engine spike | Review field mapping before import or export | Support explicit compatible FDF/XFDF or a documented local format | Validate schemas, matching field names and blocked external XML entities |
| Flatten filled forms | Existing engines | Confirm conversion to static page content | Paint appearance streams and remove widgets and appropriate references | Verify visual equality and no editable fields remain |
