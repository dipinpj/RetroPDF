# Google Play Billing and web commerce

## Product scope and UI

Android launches with an optional permanent **Remove ads** product. Proposed India price is ₹399 pending owner approval and Play Console configuration. Use Play’s localized product title and price. Settings offers **Remove ads** and **Restore purchases**. Show loading, unavailable, pending, canceled, verified, and already-owned outcomes with clear next actions. Purchasing uses the device's Play account. App sign-in remains unnecessary. Keep web free with no checkout. Google Pay on a website is a payment method and a paid web product would require merchant processing and its own entitlement strategy.

## Implementation and entitlement rules

1. Define one non-consumable product, proposed ID `remove_ads`, in Play Console. Activate in intended regions and confirm the release holds a supported Billing Library version. Use a signed test-track build with configured license testers.
2. Implement Android `BillingRepository` behind an entitlement interface. Model connection status separately from entitlement. Query product details before offering purchase, then launch the correct offer with a foreground activity. Treat cancellation as a normal outcome.
3. Process callbacks and query purchases on connection, app resume, and explicit restore. Handle callbacks idempotently by purchase token. Grant only for a confirmed and verified PURCHASED result matching the expected product. Pending purchases grant nothing. Acknowledge promptly within Play’s window after the purchase completes. Retry acknowledgment on recoverable errors. Never consume the permanent purchase.
4. Persist minimal local state only. Default to no ad while entitlement is Unknown. Keep the last known verified paid state across transient failures and refresh when Play is reachable. Reconcile refunds or revocations after a successful authoritative refresh. Never downgrade on a failed or disconnected query.
5. Google recommends a secure backend for verification. The proposed low-cost launch uses a documented client-only approach if the owner accepts the integrity trade-off. Validate purchase data locally and keep service credentials out of the app. A future verification service can use the Play purchase token and Developer API without user sign-in. Server-side verification becomes the preferred design for recurring or timed access.

## Validations and acceptance

- Exercise real test-track scenarios for success, pending then successful, pending then canceled, canceled sheet, already owned, acknowledgment retry, callbacks repeated, refund/revocation, offline relaunch, reinstalls and different Play accounts.
- Restore on a second device or a fresh install using the original Play account. Confirm a successful authoritative refresh without an owned purchase does not show the product as paid.
- Verify product price is retrieved from Play and unavailable products do not show stale purchase controls. Verify no document metadata reaches billing. All PDF tools remain available through every billing outcome.

## Deferred options

Monthly and annual Play plans need clear renewal pricing, verified expiry, grace period, account hold, refunds and a Manage subscription link. A true 24-hour pass needs an agreed start time, expiry and restore semantics. Verify Play Console rental options before promising it. Web paid access or cross-platform restoration would need a merchant checkout and a way to associate verified entitlements across platforms. Decide these separately after launch data supports them.

[Play Billing integration](https://developer.android.com/google/play/billing/integrate) · [Billing security](https://developer.android.com/google/play/billing/security) · [Billing testing](https://developer.android.com/google/play/billing/test) · [One-time products](https://support.google.com/googleplay/android-developer/answer/16430488) · [Google Pay for web](https://developers.google.com/pay/api/web/overview)

## Implementation and production setup

- Android Home settings display the localized title and price from Play, offer Restore purchases, and keep the PDF tools available when billing is disconnected, a purchase is canceled, or payment is pending. Web has no billing dependency or purchase UI.
- Billing Library 9 queries ownership on startup, on resume, after purchase callbacks, and on restore. The app verifies the signed payload and checks the package, product ID, state, and token. Recoverable acknowledgment errors are retried with backoff and unacknowledged purchases are processed again when Play is queried. The product is never consumed. The ad controller receives resolved entitlement and purchase-sheet visibility separately. [Billing integration](https://developer.android.com/google/play/billing/integrate)
- The on-device entitlement cache stores a single verified paid flag in the app's non-backed-up directory. It survives offline relaunches and transient Play failures. An online successful ownership query can clear it. A fresh or reinstalled app restores through its current Play account. Client-side verification cannot provide the tamper resistance or real-time revocation handling of a trusted backend. [Billing security](https://developer.android.com/google/play/billing/security)

### Play Console acceptance

1. For Android package `org.retro.pdf`, create and activate the permanent, non-consumable one-time product `remove_ads` with a standard buy option. Confirm the launch regions and price before setting them. The app has no hardcoded price.
2. Set the Play Console **public** billing license key via the Gradle property `playBillingPublicKey` in the release environment. For the Android Release GitHub Actions workflow, set the repository variable `PLAY_BILLING_PUBLIC_KEY`. If the key is absent or invalid, the app does not offer checkout. Keep the signed release, Play account access and any private signing material under owner control.
3. Test a signed build for the final application ID on a Play internal track with configured license testers. Follow the launch acceptance cases above for pending, success, cancel, restore, already owned, acknowledgment retry, refund, offline relaunch, and a second device or Play account. [Test purchases](https://developer.android.com/google/play/billing/test)

### Local verification

Run `./gradlew :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:testDebugUnitTest :shared:testAndroidHostTest :webApp:compileKotlinWasmJs`. JVM fixtures validate signed purchase data, tampering detection, pending behavior, and authoritative revocation. Real checkout and restoration require the production package's Play Console product, public key, signed internal-track build, and a licensed test device.

Android debug and unsigned release builds passed. Both sets of Android host tests passed, including three billing tests and three ad session tests. The Kotlin/Wasm compile and web Worker regression passed. The release manifest reports Billing Library 9.0.0. No live checkout, acknowledgment, or cross-device restore was exercised in this workspace.
