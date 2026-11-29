# PDF forms

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Implemented for Android and Kotlin/Wasm web within the limits below.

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


## Delivered behavior

Open **PDF forms** from Home, then choose an unlocked PDF or reuse the PDF selected on Home. Existing AcroForm fields are listed by accessible label. The editor fills text, checkboxes, radio groups, and single-choice dropdowns. **Filled PDF** validates supported required fields. **Form template** keeps fields editable and allows required fields to remain blank.

**Create a field** adds a text box, checkbox, dropdown, or unsigned signature field. Set the unique field name, reader label, required flag, and visible position. The placement preview uses percentages of the displayed page and accounts for crop boxes and quarter-turn page rotations. Dropdowns take 2–30 choices. Signature fields reserve space for signing in a compatible PDF reader. Certificate signing remains a separate operation.

**Flattened PDF** requires confirmation. It paints the current visible field appearances into the page and removes interactive widgets. Unsupported widgets or missing usable appearances can block flattening. The original file stays available. Android uses the bundled PDFBox engine. Web uses PDF-lib in a worker and the bundled Noto Sans font for updated text appearances. [PDFBox AcroForm API](https://pdfbox.apache.org/docs/2.0.0/javadocs/org/apache/pdfbox/pdmodel/interactive/form/PDAcroForm.html) · [PDF-lib PDFForm API](https://pdf-lib.js.org/docs/api/classes/pdfform)

## Form-data format

The app exports and imports local `.pdfform` files. The first line is `PDF-TOOLKIT-FORM-DATA/1`. Each following UTF-8 record has three tab-separated columns: the field kind (`Text`, `Check`, `Radio`, or `Dropdown`), the Base64-encoded UTF-8 fully qualified field name, and the Base64-encoded UTF-8 value. Checkboxes use `true` or `false`. Choice fields use the PDF's export value. Base64 is an encoding. The file contains readable form data and should be treated like the completed form.

Import reviews exact names, field types, and accepted values before applying changes. Unknown, incompatible, read-only, and no-export fields are skipped. Duplicate entries and malformed records are rejected. FDF, XFDF, and XML are outside the supported format, so XML entities are never parsed.

## Limits

PDF input is capped at 20 MiB and output at 30 MiB. The editor accepts up to 200 recognized fields, 600 widgets in the source, 4,000 characters per text value, and 512 KiB for a form-data file. XFA and signed or certified PDFs are rejected. Rich-text, password, file-upload, custom editable dropdowns, multi-select lists, pushbuttons, scripted calculations, and fonts outside the bundled glyph coverage are outside the supported edit scope.

## Verification

- Shared tests cover required values, field limits, name collisions, rotated crop placement, exact data matching, no-export fields, duplicate records, and XML rejection.
- The web engine smoke test checks saved text, checkboxes, radio groups, dropdowns, accessible labels, unsigned signature fields, rotated widget placement, flattening, and rejection of XFA and signed input.
- The Android emulator test reopened filled fields, checked rotated placement, and verified that flattening preserved visible content and removed widgets. The browser viewer rendered the editable and flattened versions of the rotated fixture with identical pixels.
- The production web app passed a phone-sized Android Chrome test for importing and reviewing field values, exporting `.pdfform` data, previewing and downloading a filled PDF, and confirming and downloading a flattened copy. The Android debug APK and production web builds passed. Mobile Safari and physical-device validation remain release checks.
