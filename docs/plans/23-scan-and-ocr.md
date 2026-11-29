# Scanning and OCR

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Implemented for Android and Kotlin/Wasm web within the limits below.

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


## Delivered behavior

Open **Scan & OCR** and choose one PDF or up to 12 JPEG or PNG images. A PDF selected on Home can be opened directly in the tool. Edits apply to the current page. Drag the four corners or use the corner sliders. **Find edges** proposes an outline when the contrast is clear. **Straighten** estimates a tilt of up to 12 degrees. Use the angle slider or quarter turns for ambiguous, sparse, or upside-down scans. **Preview cleanup** compares the corrected page with the original. Cleanup boosts contrast while applying a weaker correction to saturated marks and stamps.

**Cleaned PDF** exports the selected, corrected pages. **Text** and **Markdown** recognize the selected pages after applying corrections and allow edits before export. **Searchable PDF** reads the original page pixels. For a PDF input it adds an invisible, position-mapped text layer on selected scan-only pages and preserves the original page tree, dimensions, rotation, and visible content. Pages with existing alphanumeric selectable text are skipped, including mixed text-and-image pages. For image input it creates a PDF with fitted page images and a hidden text layer. Newly created image pages fit within A4 bounds while preserving their aspect ratios.

Android includes the bundled ML Kit Latin-script recognizer with automatic language detection. Web includes locally hosted English and Spanish Tesseract models in the site bundle. Browser OCR can run offline after the site's service worker completes its first cache install. Image data is processed locally without an OCR service. The browser terminates an active OCR worker on cancel. Android discards the result of an in-flight recognizer request on cancel, and the SDK may finish processing that page before releasing its bitmap. [Bundled Android text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) · [Tesseract.js local installation](https://github.com/naptha/tesseract.js/blob/master/docs/local-installation.md)

The input limit is 20 MiB total. The tool processes up to 12 selected pages per run and caps rasters at 1,800 pixels on the longest side. A full square RGB buffer at that cap uses about 9.3 MiB before platform bitmaps, OCR models, PDF data, and browser copies. Text is capped at 160,000 characters and exported PDFs at 36 MiB. Low-confidence edges or tilt require manual correction. Printed Latin text is the verified scope. Handwriting, complex reading order, other scripts, and exact OCR results require additional validation.

## Verification

- Shared tests cover edge detection on high- and low-contrast samples, tilt estimation and blank-page fallback, projective crop validation, color-sensitive cleanup, and rotated PDF coordinate mapping.
- The Android emulator recognized an English receipt identifier and Spanish accents in an image-only PDF, added searchable text, and rendered the same pixels before and after adding the layer. An existing rotated text page retained its original extracted text.
- The production web app ran English and Spanish OCR in Android Chrome at a 390 px viewport with networking disabled after the offline cache installed. The recognized receipt phrases matched the printed fixture text. The browser test also verified cancellation, existing text preservation, and searchable PDF preview and download.
- On the development emulator, the 850 × 480 browser fixtures took roughly 0.5–1.9 seconds per page, including worker and model startup. The Android 1,800 px receipt fixture took about 0.5 seconds in the initial run. The highest sampled PSS was about 429 MiB across foreground Chrome processes and 80 MiB for the Android instrumentation process. These samples include browser or test infrastructure and can miss short allocation peaks.
- The Android debug APK and production web build passed. Mobile Safari, physical-device OCR, real-world accuracy, and worst-case multi-page memory remain release QA checks.
