# Architecture and libraries

## Implementation evidence

Koin 4.2.2 supplies the shared validator and platform ViewModels. Android uses the provisional PDFBox-Android engine, and Kotlin/Wasm uses the bundled qpdf Worker and fflate ZIP writer. Android APK generation and Wasm production distribution passed. The browser service worker caches versioned app assets and the real browser smoke test completed offline. Android host tests passed. Android device verification still requires a booted emulator or connected device, and engine selection remains subject to the release review.

## Existing project and first checkpoint

The template inspected in Downloads has `androidApp`, `webApp`, `shared`, `iosApp`, and `desktopApp`. Its catalog declares AGP 9.1.1, Kotlin 2.4.21, Compose 1.12.2, Android minSdk 24, and compile/target SDK 37. Treat these as observed values. Validate that the required artifacts and SDK are installed and compatible before changing versions. Gradle 9.5.1 previously started after caching the verified distribution. Full IDE sync was unverified.

Run `./gradlew help`, `./gradlew :androidApp:assembleDebug`, and `./gradlew :webApp:wasmJsBrowserDistribution`. Confirm the exact distribution task with `./gradlew :webApp:tasks --all` if needed. Record JDK, SDK, environment and artifacts. Exercise the web JS fallback only if it is included in launch support. Keep iOS and desktop skeletons available and exclude them from launch work and release verification.

## Components and dependency direction

- `shared/commonMain/domain` owns jobs, file metadata, page selection, typed errors, and use cases. Kotlin-only contracts define `PdfEngine`, `DocumentSource`, and `ExportTarget`. No platform file paths, storage URIs, or full PDF byte arrays in UI state.
- `shared/commonMain/presentation` owns Compose screens, immutable `StateFlow` view state, and lifecycle-aware ViewModels. ViewModels map events to use cases. Inject constructors. Each screen owns its current job and cancels or detaches explicitly when navigating away.
- Platform adapters implement pick/save, PDF inspection and editing, previews, and temporary storage. Android uses SAF and app-private scratch files. Web uses browser file APIs and a Web Worker, transferring buffers when possible and revoking object URLs after consumption.
- App entry points configure Koin with shared and platform modules. Keep Play Billing, entitlement persistence, and AdMob Android-specific. Commerce state never determines whether a PDF job can run.
- Keep packages in the existing modules until build boundaries warrant additional Gradle modules. Use platform source sets to prevent JVM and browser libraries leaking into common code.

## Dependency decisions

| Area | Planned choice | Qualification |
|---|---|---|
| UI and state | Compose Multiplatform, Material 3, multiplatform Lifecycle ViewModel, kotlinx.coroutines | Use stable compatible artifacts where feasible. Validate lifecycle and accessibility on web. |
| DI | Koin core and Compose ViewModel integration | Confirm Android and Wasm resolution with the actual catalog. Bind fake engines in fixtures. |
| Existing PDFs | qpdf first candidate via Android NDK/JNI and a separately built browser Wasm module | Verify build toolchain, license notices, installed size, memory and per-operation capability on both targets. Bundle binaries. Evaluate alternatives before locking in if either target fails. |
| Preview and generation | Android PdfRenderer and PdfDocument where suitable. Evaluate bundled PDF.js for browser previews and a small local PDF-generation library for images and watermark overlay pages. | Preview is independent of editing. Check Unicode/fonts, license, API coverage and browser JS/Wasm interop. |
| Ads and billing | Google Mobile Ads with UMP where applicable, Google Play Billing | Resolve supported SDK versions at execution. Keep test IDs in debug variants and product IDs in Android config. |
| Testing | kotlin.test, coroutine test utilities, engine contract fixtures, Android instrumented tests, browser runner | Pin compatible versions after the baseline passes. |

## Engine contract and job lifecycle

Define typed commands for inspect, page assembly, rotate, generate, overlay, encrypt and optimize. A job receives repeatable readable handles, a private output sink, and a cancellation signal. Engine errors map to unsupported/encrypted input, invalid document, limit exceeded, canceled, I/O failure, and internal failure. Detect PDFs by opening with the parser. MIME and extensions are picker hints. Check actual page counts, then validate selections against the inspected document. Use one-based numbers in UI and convert at the engine boundary.

Workflow states are idle, inspecting, configuring, processing, ready to save, saving, complete, canceled, and error. Use a distinct ready-to-save state on web for a user-initiated download. Disable duplicate submissions. Keep inputs read-only. Stage and validate output before writing to the chosen destination. Clean scratch files on cancel or failure and sweep abandoned jobs on startup. Where an external provider cannot commit atomically, report incomplete saves and attempt to clean up app-created partial output when possible.

## UI, accessibility, and privacy

Home groups all eight tools. Every tool follows select files, configure, review, process, and save. Support keyboard focus, visible labels, screen readers, scalable text, and status announcements. Preserve options when a job can be retried. Propose an initial single active job per app session. Measure peak memory on representative low-memory Android and mobile browsers and lock release bounds for size, page count, image pixels, and output count before production. Reject above-limit work early and explain the limit.

No document uploads, names, passwords, or content in logs, analytics, ads, or billing. Use synthetic fixtures. Run work outside the UI thread and isolate browser processing in a Worker. Avoid caching user files in the service worker. Version static assets together, test upgrade and rollback, and make offline readiness visible only after required assets are cached.

## Architecture acceptance

1. Real Android and browser adapters both split a text PDF offline and preserve selectable text. Verify output page order with a parser.
2. The build and run instructions are reproducible and dependency versions and notices are recorded. Document any unverified platform.
3. Corrupt, encrypted, oversized, and canceled jobs return typed outcomes without exposing data or overwriting input.
4. Confirm site assets fit chosen free hosting limits and the mobile browser test matrix. Document engine decisions, sample timings and the source of each bound.

[Kotlin platform support](https://kotlinlang.org/docs/multiplatform/supported-platforms.html) · [Koin Compose](https://insert-koin.io/docs/reference/koin-compose/compose/) · [qpdf operations](https://qpdf.readthedocs.io/en/stable/cli.html) · [qpdf license](https://github.com/qpdf/qpdf/blob/main/LICENSE.txt)
