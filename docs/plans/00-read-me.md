# Offline PDF Toolkit delivery plan

## UI design references

[Android and web UI design brief](13-ui-design-brief.md) · [Google Stitch design project](https://stitch.google.com/projects/7534272753852550354)

## PDF expansion plans

[PDF actions catalog and execution order](14-pdf-actions-catalog.md) links to every category plan and explains feasibility limits. [Organize pages](15-organize-pages.md), [Page layout](16-page-layout.md), [Optimization and inspection](17-optimization-and-inspection.md), [Stamps and annotations](18-stamps-and-annotations.md), [Content editing](19-content-editing.md), [Security, redaction and signing](20-security-redaction-and-signing.md), [Convert to PDF](21-convert-to-pdf.md), [Convert from PDF](22-convert-from-pdf.md), [Scanning and OCR](23-scan-and-ocr.md), [PDF forms](24-forms.md), [Extraction and comparison](25-extract-and-compare.md), and [Viewing and navigation](26-viewer-and-navigation.md) are implemented, and [Additional actions](28-additional-actions.md) lists the next set, for Android and web. Fast web viewing is web-only. These plans extend the release roadmap.

## Product brief

People who need a quick PDF edit should be able to open the toolkit, select local files, finish the edit, and keep the output without uploading documents or creating an account. The first release targets Android on Google Play and a free browser app. Kotlin and Compose Multiplatform are required. iOS and desktop are future targets. Web checkout, subscriptions, day passes, and cross-platform purchase sharing are deferred under the proposed launch scope.

## Execution sequence

| Gate | Plans | Exit evidence |
|---|---|---|
| A. Build baseline | [Architecture and libraries](01-architecture-and-libraries.md) | Android and web builds verified. Two local engine adapters pass the same split fixture. |
| B. Vertical slice | [Split](02-split-pdf.md) | Pick, inspect, select, process, and save offline on both platforms. Selectable text survives. |
| C. Core tools | [Merge](03-merge-pdf.md), [Extract](04-extract-pages.md), [Rotate](05-rotate-pdf.md), [Image to PDF](06-image-to-pdf.md) | Shared interaction and export behavior validated on both platforms. |
| D. Advanced tools | [Watermark](07-watermark-pdf.md), [Password protection](08-password-protection.md), [Compress](09-compress-pdf.md) | Output compatibility, large-file limits, and document integrity validated. |
| E. Commerce | [AdMob](10-admob.md), [Play Billing](11-google-play-billing.md) | License tester and test-ad scenarios pass. PDF exports work without a connection. |
| F. Release | [QA and release](12-qa-and-release.md) | Release evidence recorded and distribution approved by the owner. |

## Execution status

Android and Wasm web builds passed on Gradle 9.5.1 and JDK 21. Koin 4.2.2 wires the shared split validator and platform ViewModels. Both launches use the shared Split PDF screen with file selection, page inspection, range and group validation, local processing, cancellation, and single-PDF or ZIP export.

The web launch target is Kotlin/Wasm. Its distribution generates a versioned offline manifest for the app, qpdf Worker, and ZIP writer. The cache holds app assets only. In the in-app browser, a synthetic PDF was picked after the test origin switched to HTTP 503. Both range and group workflows produced results offline. The downloaded two-file ZIP was reopened, and the one-page PDFs retained their original text and order. The Kotlin/JS template remains outside this verification.

`./gradlew :androidApp:assembleDebug :shared:testAndroidHostTest :webApp:wasmJsBrowserDistribution` passed. All four split validation tests passed on Android host. The browser Worker smoke test is reproducible with `node webApp/src/webTest/js/split-worker-smoke.cjs`.

Android's split and merge engine fixtures now pass on the API 37.1 emulator via ADB instrumentation. PDFBox-Android and bundled qpdf Wasm remain provisional engine choices for release review. The full Android picker and save interactions remain separate device acceptance checks.

Plan 03 adds the shared Merge PDF screen, ordered local processing and a one-file export on both launch platforms. The live browser merged B before A and downloaded a PDF with its original selectable text while the local origin was unavailable. Details are in [Merge PDF](03-merge-pdf.md#implementation-evidence). Plan 04 adds [Extract PDF pages](04-extract-pages.md#implementation-evidence) on both launch platforms. Emulator instrumentation and a live offline browser export verified ordered extraction and intact text. Plan 05 adds [Rotate PDF](05-rotate-pdf.md#implementation-evidence). Emulator instrumentation and an offline browser download verified inherited orientation, untouched unselected pages, and selectable text. Plan 06 adds [Image to PDF](06-image-to-pdf.md#implementation-evidence). Android emulator rendering and a live offline browser download verified image order, EXIF orientation, transparency and margins. Plan 07 adds [Watermark PDF](07-watermark-pdf.md#implementation-evidence). Android emulator rendering and an offline browser download verified vector text placement on selected rotated and cropped pages. Plan 08 adds [Password Protection](08-password-protection.md#implementation-evidence). Emulator tests and an offline browser download verified AES-256 open-password protection. Plan 09 adds [Compress PDF](09-compress-pdf.md#implementation-evidence) in lossless and scan modes with measured savings and export only when the candidate is smaller. Plan 10 adds [Android AdMob](10-admob.md#implementation-and-release-configuration) with test IDs, UMP consent, and frequency-capped placement after a completed save. Plan 11 adds [Google Play Billing](11-google-play-billing.md#implementation-and-production-setup) for the Android-only permanent Remove ads product and restore flow. Live Play acceptance requires owner configuration. Plan 12, QA and release, is next.

## Working agreement for execution

Execute each plan in the existing KotlinProject after confirming its workspace and build baseline. Start with the named gate and record code changes, commands, tests, and open blockers. Reuse the shared job and export behavior for every tool. Bring back decisions that would alter product scope, introduce a paid service, or require external publication. The person operating Play Console owns store settings, merchant setup, declarations, and production submission.

## Launch goals

- Both platforms complete all eight tools with zero document uploads. Verify with networking disabled and request inspection.
- First export requires no account and remains possible when ads, purchases, or the network are unavailable.
- Output integrity and successful offline exports are release gates. Runtime document analytics are outside the initial scope. Use a scripted QA corpus and Play Console aggregate metrics.
- Keep the paid tier focused on removing Android ads. A free web release and a one-time unlock are planning recommendations.

## Design

Every screen follows the [UI system (Ink, Paper & Ember)](../design/UI-SYSTEM.md): tokens, components, motion, writing and screen templates. Plans 28–36 cover the remaining PDF actions.
