# Watermark PDF

## User outcome and scope

Add a readable text mark across selected PDF pages. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Collect text, position, size, opacity, angle and page selection. Provide a representative preview on light and dark content. Start with text watermarks and a bundled font verified for intended scripts.

## Implementation and logic

Generate vector overlay pages and place them above original contents. Account for each page’s crop box, rotation and size. Preserve original searchable text and apply only to selected pages.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Reject whitespace-only text, excess length, unsupported glyphs and invalid style values. Propose a 120-character limit and 10–100% opacity. Escape text via the generator API. Warn that editing can invalidate signatures.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- On mixed-size and rotated pages, the overlay appears where previewed and original text remains selectable. Nonselected pages retain their content. Unsupported characters produce an actionable message.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.


## Implementation evidence

Watermark PDF is available on Android and Kotlin/Wasm with text, top/center/bottom position, size, opacity, angle and page-range controls. Light and dark examples preview the style. The app validates text length and style before processing, then verifies glyph coverage and rejects clipping against the actual crop boxes. The bundled Noto Sans Regular font supports the Latin, Greek and Cyrillic characters accepted by the implementation. More complex scripts and emoji are outside this version’s coverage.

Android uses PDFBox and the web uses pdf-lib with bundled fontkit. Both append vector text above original content and account for crop offsets and page rotation. The web caches the Worker and font assets for offline use. [Noto fonts](https://github.com/notofonts/noto-fonts) · [pdf-lib](https://github.com/Hopding/pdf-lib)

Android and Wasm production builds, host tests, six emulator engine tests, and the browser Worker smoke test passed. The Android fixture verified the angled mark within a rotated crop, preserved original content streams and text, preserved source bytes, and left the unselected page unmarked. In the live browser with its origin unavailable, the app exported `DRAFT (É)` on page one. Independent inspection verified its top placement and both original text layers, with page two unmarked. Android picker-to-save interaction and all cancellation and retry UI paths were not exercised end to end.
