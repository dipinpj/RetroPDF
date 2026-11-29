# Merge PDF

## User outcome and scope

Combine complete documents in a user-defined order. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Show a numbered file list with Add, Remove, drag and Move up/down controls. Display each file’s page count and the merged total. Review ordering before export.

## Implementation and logic

Snapshot an immutable ordered list at job start. Concatenate original pages through the page assembly adapter. Use separate file handles for each list item so adding the same document twice is intentional.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Require at least two readable entries. Validate aggregate pages, bytes and available scratch capacity. Prompt for locked inputs individually. Warn when document-level metadata or interactive features may change.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- Merging labeled PDFs B then A preserves that order, each page’s dimensions and selectable text. Duplicates are represented as separate entries. A corrupt second input preserves the source list and offers retry.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.


## Implementation evidence

Merge appears in the shared Compose navigation on Android and Kotlin/Wasm. It keeps separate entries for repeated files, supports drag and button ordering, validates aggregate size and page count, stages one output, and preserves the input list after read or save errors. The provisional engine limits are 30 PDFs, 2,000 total pages, and 20 MiB of combined input. Android checks scratch capacity. Encrypted inputs are rejected with an actionable message.

The Android debug build, Android host validation suite, instrumented APK, and production Wasm build passed. ADB instrumentation passed both Android PDF engine fixtures on the API 37.1 emulator. The Merge fixture verified B → A → B ordering, preserved text and page widths, and byte-identical input documents. The browser Worker fixture verified ordering, text, widths, repeated files and corrupt input. In the live browser with the local origin returning HTTP 503, the picker-to-download workflow reordered A and B, exported a merged PDF, and preserved B then A with selectable text. Android system picker and save interactions, drag gestures, and cancellation and retry UI scenarios were not exercised end to end.
