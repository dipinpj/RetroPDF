# Password-protect PDF

## User outcome and scope

Require a password before the exported PDF can be opened. Android and browser use the same Compose flow. The original stays read-only. Processing and export work offline once the app is available.

## UI and interaction

Use masked password and confirmation fields, a show/hide toggle, and a warning that the app cannot recover a lost password. Provide accessible error text and avoid restoring passwords after recreation.

## Implementation and logic

Encrypt a staged copy with AES-256 PDF open-password security using the engine. Generate a distinct random owner password with platform cryptographic randomness and discard it after use. Check the output with no password, an incorrect password, and the supplied password. Avoid putting passwords in shell commands, logs or persisted state.

Implement the feature as a domain command and use case. Feed the command from a shared MVVM screen. Inject the platform implementation through Koin and run it through the shared job lifecycle.

## Validations and failure handling

Require matching nonempty values. Recommend a long passphrase. Enforce the chosen engine’s supported encoded byte limit without silently changing input. Require the correct existing password for locked inputs and surface any signature warning.

Follow the [shared validation and export contract](01-architecture-and-libraries.md#engine-contract-and-job-lifecycle). Locked inputs use a session-only password prompt when supported. By default, do not silently remove encryption from locked inputs. Require explicit disclosure and consent for an unencrypted export, or return an actionable unsupported result. When structure or signature preservation is uncertain, surface the applicable limitation before export.

## Acceptance and verification

- The exported file rejects missing/wrong passwords and opens with the correct password in representative readers. Original remains unchanged. Confirm failures and cancellation leave no plaintext output available from the app.
- Verify live on Android and in a browser with the network disabled after loading the web app. Compare page structure, rendering or encryption according to the feature, and verify input hashes remain identical.
- Exercise cancellation during processing, file picker cancellation, repeated taps, save failure where the platform exposes it, and a retry with the same settings.
- Add shared validation tests and engine fixtures for the feature-specific cases above. Record artifacts and any limitations in the release evidence.


## Implementation evidence

Protect PDF is available on Android and Kotlin/Wasm. It masks the new password and confirmation, supports a visibility toggle, and prompts for the current open password when replacing existing protection. New passwords use 1–127 printable ASCII characters, with whitespace-only values rejected. This keeps accepted input literal across PDFBox’s password preparation and qpdf. The fields use transient Compose state and clear when processing starts.

PDFBox on Android and the bundled qpdf Worker on web write an AES-256 revision 6 copy directly. Both use cryptographically random owner passwords, verify that missing and wrong passwords are rejected, and reopen with the supplied password before allowing export. qpdf receives credentials through an in-memory job file that is unlinked after use. The original stays read-only and no plaintext output is exported. [qpdf encryption and password handling](https://qpdf.readthedocs.io/en/stable/cli.html)

Both builds, Android host validation, eight Android emulator tests, and the browser Worker suite passed. Instrumentation covered rekeying, source integrity, and cleanup after canceling a staged write. The production browser app created and downloaded an encrypted copy after the origin went offline. An independent reader verified AES-256, password rejection and successful unlock, and both original text layers. The browser also rejected an incorrect current password and made the replacement available on retry. That second download was not captured by browser automation. Android picker-to-save interaction was not exercised end to end.
