# Image to PDF

## User outcome and scope

Convert several photos or scans into one PDF in order. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Offer JPEG and PNG, a reorderable list, and A4 or Letter with portrait/landscape, margins and Fit. Show one image per page and a preview. Use a white page behind transparent images.

## Implementation and logic

Use a local PDF generator per platform. Apply EXIF orientation before layout. Fit proportionally inside the printable page. Bound decode size and process sequentially. Embed compatible JPEG directly where the engine supports it.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Require at least one supported readable image. Sniff/decode actual format, check dimensions and decoded pixel limits before allocation, and reject margins that leave no drawable area.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- A rotated JPEG and transparent PNG export in the chosen order, with correct orientation, white background, consistent margins and no clipping. An oversized image receives a clear limit message.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.


## Implementation evidence

Android and Kotlin/Wasm now support selecting multiple JPEG and PNG images, reordering them, previewing individual pages, and fitting one image per page. The shared controls cover A4 and Letter, portrait and landscape, and whole-point margins. Limits are 20 images, 20 MiB of combined input, 16 megapixels per image, 48 megapixels in total, and 40 MiB of output. The app reads image bounds before decoding and keeps the original files read-only.

Android uses PdfDocument and ExifInterface. The browser uses bundled pdf-lib in a Worker. It embeds compatible JPEG image streams directly and uses the browser decoder and a white canvas for images that need orientation or transparency handling. The browser caches the engine as part of the offline distribution. [Android PdfDocument](https://developer.android.com/reference/android/graphics/pdf/PdfDocument) · [pdf-lib](https://github.com/Hopding/pdf-lib/releases/tag/v1.17.1)

Android and web builds, host layout tests, and five Android emulator engine tests passed. The image fixture verified page order, landscape A4 dimensions, inset white margins, white backing behind the transparent PNG, EXIF-oriented JPEG pixels, and unchanged sources. Browser metadata tests verified invalid and oversized image rejection. In the live browser with the origin unavailable, I reordered a PNG and EXIF JPEG, generated and downloaded the PDF, and independently rendered it to verify the same layout and pixel properties. Android picker-to-save interaction and the full cancellation and retry UI matrix were not exercised end to end.
