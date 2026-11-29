# Extract PDF pages

## User outcome and scope

Copy selected pages into one new PDF. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Show page thumbnails where available, plus a text range field with an example and a selected-page count. Provide an accessible non-thumbnail route. Preview selected pages in output order.

## Implementation and logic

Use the same page-selection parser and assembly engine as Split. Expand the input expression in typed order, then assemble a single PDF. Keep page lists bounded and parse ranges before opening output.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Accept positive single numbers and ascending inclusive ranges separated by commas. Trim surrounding spaces. Reject blank terms, invalid ranges, duplicate pages and out-of-bounds values. Never silently reorder.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- From a 10-page file, 5,1–3 produces exactly pages 5,1,2,3. Invalid or duplicate terms identify the offending item. Source text remains selectable.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.


## Implementation evidence

Android and Kotlin/Wasm now offer Extract pages as a separate tool. The shared Compose screen accepts comma-separated page numbers and inclusive ranges, previews their order as text, and reports the first invalid item. It uses the same staged export and cancellation flow as Split PDF. The preview uses page numbers because page thumbnail rendering is not yet available.

The Android debug APK, Android host tests, Android device-test APK and Wasm production build passed. Emulator instrumentation verified the Android extraction engine on a ten-page text PDF. The expression `5,1–3` produced one four-page PDF containing pages 5, 1, 2 and 3, with byte-identical input. The Android app launched on the emulator. The system picker and save UI were not exercised to completion.

The production web app reopened with the origin unavailable. The browser identified a duplicate as item 2, accepted `5, 1–3`, and downloaded `extracted-pages.pdf`. Reopening the result verified the page order and intact text. The Worker regression fixture passed for split, merge and extraction.
