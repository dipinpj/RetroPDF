# Split PDF

## User outcome and scope

Turn one PDF into several smaller PDFs. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Offer ranges and fixed-size groups. Show page count, editable rows, generated names and output count. Explain that each range or group gets its own file.

## Implementation and logic

Use shared page assembly with one command per output. Stage the whole batch before export. Offer ZIP for multiple downloads, using a locally bundled ZIP writer or platform facilities. Name outputs split-001.pdf onward.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Require one readable PDF, positive group size, and ascending one-based inclusive ranges within bounds. Reject overlapping ranges. Allow gaps and show omitted pages. Check expanded output count before staging.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- Ten pages split in groups of three produce 1–3, 4–6, 7–9 and 10. Ranges 1–2 and 5–6 produce two files. A failed child write yields no completed batch and retry does not reuse incomplete outputs.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.

## Implementation evidence

The shared screen is wired on Android and Wasm web. It supports picking one PDF, inspecting its page count, selecting inclusive ranges or fixed-size groups, canceling inspections and splits, staging results, and exporting a PDF or ZIP. Web reopened offline and split a fixture in the browser. The ZIP download contained two one-page PDFs in the correct order with their original text. Android host validation passed. The Android engine instrumentation test subsequently passed on the API 37.1 emulator. The Android picker-to-save flow still needs an end-to-end device check.
