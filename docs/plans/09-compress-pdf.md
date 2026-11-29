# Compress PDF

## User outcome and scope

Reduce file size while keeping documents readable and searchable. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Offer Recommended, High quality, Medium, Lower quality, Lossless, and Custom. Start with Recommended and explain the image-quality tradeoff. Show original and output sizes, saved percentage, and a warning before image quality can change.

## Implementation and logic

Use stream and object optimizations for lossless mode. For scans, downsample or re-encode supported embedded image streams while retaining PDF text and vector objects. Preserve alpha and color where supported. Measure bytes before and after and verify output opens and has the same pages.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Check input and output limits, warn on signature and encryption implications, and skip unsupported image streams. If output is equal or larger, report no savings and retain the original as the default choice.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- An already optimized file shows no savings without replacing the original. A large synthetic scan shrinks in scan mode and remains readable. A text-heavy fixture retains searchable text and page count.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.

## Implementation evidence

- Android and Kotlin/Wasm share the Compress PDF screen, default to lossless optimization, and show scan mode's quality warning before processing. The tool reports measured sizes and savings. When the candidate is equal or larger, the screen recommends keeping the original and offers no export. The original stays untouched. Locked inputs prompt users to choose an unprotected copy.
- Android recompresses eligible streams and optionally downsamples large opaque RGB images and re-encodes them as JPEG. The browser recompresses Flate streams and packs PDF objects with the bundled qpdf Worker. Its scan option can re-encode eligible images as JPEG and falls back to lossless for PDFs with masks or unsupported image dictionaries. Web and Android may produce different sizes. [qpdf command-line options](https://qpdf.readthedocs.io/en/stable/cli.html)
- Android/Kotlin host and browser Worker fixtures cover compression validation, optimized-file handling, locked-input rejection on web, and page and text preservation. Android emulator fixtures also check rendered scan contrast, source bytes, cancellation cleanup, and retry.
- Run `./gradlew :androidApp:assembleDebug :shared:testAndroidHostTest :shared:assembleAndroidDeviceTest :webApp:wasmJsBrowserDistribution` and `node webApp/src/webTest/js/split-worker-smoke.cjs`. The Android engine tests run with the project's Android instrumentation runner.
- In the live browser, the site loaded from its offline cache while the test origin returned HTTP 503. The Worker canceled and retried successfully. The app compressed and downloaded a two-page scan from 859,289 to 61,353 bytes, a 92.8% reduction. The download reopened with both original searchable text strings and unchanged page geometry. The source SHA-256 was unchanged. A lossless rerun of the same output reported no savings and offered no download.
- The Android debug build, host tests, and 29 emulator instrumentation tests passed. Android system picker cancellation and saving through a failing document provider remain device acceptance checks.


## Quality presets

Compress PDF starts with **Recommended** (78% JPEG quality). **High quality** (92%), **Medium** (65%), and **Lower quality** (42%) trade image detail for size. **Custom** allows 35% to 99%. **Lossless** remains available and keeps image quality intact. The values control JPEG encoding and the maximum image dimension. They are unrelated to the percentage of file size saved.

Android and web apply the selected quality to eligible embedded RGB images. Web also supports eligible grayscale images. Searchable text and vector objects stay in the PDF. Web uses a local canvas to encode JPEG and falls back to lossless when an image cannot be safely re-encoded or the rewrite yields no further savings. The original and candidate sizes still determine whether an export is offered.

Browser verification on a two-page synthetic scan measured 143,836 bytes at High quality, 63,612 at Recommended, 39,036 at Medium, 22,253 at Lower quality, and 18,098 at Custom 35%. Every candidate retained both pages. The Android debug build and host tests passed. The device test APK built, but the emulator's installed test package used a different signing certificate.
