# Rotate PDF

## User outcome and scope

Correct orientation on all pages or a selection. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Offer clockwise and counterclockwise actions, All pages and Selected pages, and a preview that respects existing orientation. Show Reset before export.

## Implementation and logic

Add the requested delta to each selected page’s effective inherited rotation and normalize modulo 360. Apply page rotation metadata through the engine. Preserve page content streams and avoid rasterization.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Validate the selection and restrict adjustments to quarter turns. Reject an empty selection and disable export for an effective no-op. Verify inherited page rotation is interpreted correctly.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- A page already at 90° becomes 180° after one clockwise turn. Unselected pages retain their prior orientation. Mixed-size and landscape pages render correctly.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.


## Implementation evidence

Rotate PDF is available on Android and Kotlin/Wasm. Users can rotate all pages or enter page ranges, apply clockwise or counterclockwise quarter turns, and reset the pending adjustment. The orientation preview shows each selected page’s original and resulting angles. It uses metadata rather than rendered thumbnails. A zero net adjustment or invalid selection disables processing.

Both engines change page rotation metadata and verify the resulting orientations before staging `rotated.pdf`. Android host validation and emulator instrumentation passed. The instrumented fixture preserved the source bytes and selectable text on both pages, changed an inherited 90° rotation to 180°, preserved the unselected landscape page at 0°, and checked the resulting dimensions with Android PdfRenderer.

The production web build and Worker regression suite passed. The live web app reopened with its origin returning HTTP 503. Selecting page 1 and applying a clockwise turn showed 90° → 180° and downloaded a PDF verified at 180° and 0°, with intact text on both pages. The Android picker-to-save journey and all cancellation and retry UI paths were not exercised end to end.
