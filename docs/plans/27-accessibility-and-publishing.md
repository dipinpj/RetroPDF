# Accessibility and publishing

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Android and web support local publishing edits, archive export, and screening reports. Full PDF/UA and PDF/X conformance checks require external tools.

## Implementation

Separate document edits from real standards conformance. Require independent validators and a fixture corpus. Keep compatibility reports explicit about unverified or unsupported checks.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Set document language/title | Existing engines | Basic document properties controls | Update catalog language, title and matching display metadata | Verify valid language tags and re-opened values |
| Add structure tags and fix reading order | Limited | Show a structure tree and edit logical sequence | Build or update tagged PDF structure, MCIDs and parent tree | Test common assistive technologies; avoid claiming automated accessibility compliance |
| Add image alternative text | Local engine spike | List tagged images and edit their descriptions | Bind text to the correct tagged figure structure | Check duplicate figures, Unicode and artifact handling |
| Validate accessibility | External prerequisite | Show machine checks and manual review items | Integrate a compatible validator and record supported profile | Distinguish automated PDF/UA findings from human checks |
| Convert to PDF/A | Local engine spike | Choose a supported archival profile and show failures | Normalize fonts, metadata, color profiles and prohibited features, then validate independently | Check signed/encrypted inputs and guarantee only tested profiles |
| Check PDF/X for print | External prerequisite | Choose output intent/profile and view preflight report | Evaluate fonts, output intent, boxes and other profile rules with a dedicated validator | Test known compliant/failing fixtures and leave printer-specific approval separate |

## Android and web

Open **Stamps & annotations → Content editor → Document metadata** to edit the title and language. The editor validates common language tags such as `en-IN`, `ml`, and `zh-Hant`, updates PDF catalog language and supported XMP, and requests display of the document title. Existing complex XMP packets are protected by the metadata editor’s existing limits.

Open **Accessibility & publishing** from Home. You can use the selected workspace PDF or choose a new one. PDF results support preview, download or save, and reuse on Home. Check reports export as JSON.

- **Structure and alternative text** lists up to 200 tags. Move a tag next to an adjacent sibling and edit descriptions on existing Figure tags. Page-level tagging supports simple, untagged PDFs of up to 100 pages. It rejects annotations, Form XObjects, existing marked content, and unsupported content stream encodings. Page sections require manual semantic tagging and reading-order review.
- **Accessibility checks** screen for document title and language, the marked flag, structure and parent tree presence, and Figure descriptions. The report also names the manual checks.
- **PDF/A-2b archive copy** renders up to 12 pages into a separate image-only PDF, with a 1,600-pixel maximum page edge and a 32 MiB image budget. The copy loses selectable text, links, forms, and tag structure. The writer includes an embedded CC0 sRGB output profile and PDF/A identification metadata. [Compact ICC Profiles](https://github.com/saucecontrol/Compact-ICC-Profiles)
- **PDF/X-4 checks** screen for an embedded PDF/X output intent, TrimBox/ArtBox declarations, unembedded font resources, and encryption or signatures. The report inspects at most 100 pages and 1,500 resource entries. The chosen print provider still needs to confirm the required profile and any ink, geometry, and production constraints.
- **Source restrictions** apply to writes. Signed or encrypted source PDFs cannot be used for structure edits or archive export. PDFs requiring an open password are rejected by the source picker.

## Independent validation

Run veraPDF on the exported archive or on a document intended for PDF/UA-1. The PDF/UA profile covers machine-verifiable rules. Use a screen reader for the human checks, especially reading order, figure descriptions, and artifacts. [veraPDF CLI validation](https://docs.verapdf.org/cli/validation/)

```sh
verapdf --format text --flavour 2b archive.pdf
verapdf --format text --flavour ua1 accessible.pdf
```

For PDF/X-4, use a dedicated PDF/X preflight tool with the print provider’s output condition. Archive output, general accessibility screening, and PDF/X screening serve separate publishing needs. [PDF Association PDF/X requirements](https://pdfa.org/technical-side-and-requirements-of-pdfx)

## Regression checks

- Run `node webApp/src/webTest/js/publishing-smoke.mjs` to verify section tags, parent-tree associations, sibling ordering, Unicode Figure descriptions, and screening findings in the browser engine.
- Run `AndroidPublishingTest` on an Android device or emulator to verify tags, ordering, and Unicode descriptions after reopening the exported PDF.
- Release QA includes TalkBack and a desktop screen reader, multiple raster archive fixtures checked with veraPDF, and a dedicated PDF/X validator on known passing and failing print fixtures.

## Verification recorded

- The Android debug APK, Android host tests, Android instrumentation APK, and production Wasm web bundle built successfully.
- The publishing smoke test and the inspection regression test passed. The Android PDFBox adapter also round-tripped a two-page document through tagging, reordering, and a Unicode Figure description on the JVM.
- veraPDF 1.30.4 passed a two-page output from the archive writer against PDF/A-2b. It rejected the page-section-only fixture against PDF/UA-1, as expected.
- On-device Android instrumentation, mobile browser preview, screen reader checks, and dedicated PDF/X conformance verification still need runtime testing.
