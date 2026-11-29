# Android ads with AdMob

## User experience

Free users can export every document offline. Consider a frequency-capped interstitial when the user leaves a completed export and returns to Home. Keep save, download, share, and error recovery responsive. Give paying users the same flow without ads. Web launches free without ads.

## Implementation and logic

- Register the Android app and choose a supported Google Mobile Ads SDK. Keep AdMob initialization, consent handling and presentation in the Android host. Use Google’s test IDs in development and verify the release build uses the intended IDs.
- Request consent information at launch with UMP. Present required forms and provide a privacy-options entry point when required. Request an ad only when the SDK permits and paid entitlement is resolved to Free.
- Preload outside the export path. At the eligible transition, require a foreground activity, completed export, no dialog, no billing sheet, frequency budget, and an available ad. If any prerequisite fails, complete navigation immediately. Dispose of stale ads when entitlement changes or the activity is destroyed.
- Proposed starting cap is one display per three successful exports and at least five minutes between displays per session. Verify policy placement before production. Advance counters only for successful exports or displays as appropriate. Use monotonic time for the session interval.
- Record any SDK data handling in the privacy policy and Play Data safety form. Check whether the AdMob account needs app verification and app-ads.txt on the developer website. Keep all PDF data out of ad requests and logs.

## Validations and acceptance

- Test free, paid, unknown entitlement, consent granted/denied, offline, no fill, SDK failure, and repeated screen transitions. Verify only eligible free users see an ad.
- Ad dismissal restores navigation and the completed output is still accessible. Rotation or background/resume does not show a duplicate. Restoring a paid purchase invalidates the preloaded ad.
- Use test ads during QA. Verify placement does not overlap or interrupt export, permissions, or purchase prompts. Optional rewarded features require a separate product decision and policy validation.

[Google Mobile Ads Android setup](https://developers.google.com/admob/android/next-gen/quick-start) · [UMP privacy](https://developers.google.com/admob/android/privacy) · [AdMob rewarded policy](https://support.google.com/admob/answer/7313578)

## Implementation and release configuration

The Android host uses Google Mobile Ads Next-Gen and UMP. The Home screen exposes **Ad privacy choices** when UMP requires it. Android registers successful saves across all eight tools and considers an interstitial only when the user selects **Back to Home** on a successful result. It navigates immediately. Ad dismissal, initialization failure, no fill, offline state, and an unresolved entitlement never prevent saving or navigating. Web production makes no ad requests. A local-only Home placement is available for layout testing.

Only a foreground activity with a validated network, a current consent decision permitting ads, and a resolved Free entitlement can present a loaded ad. The session allows one display after at least three successful saves and five minutes between displays. Rotation retains the frequency count and drops the activity's loaded ad. Moving to Paid or Unknown invalidates preloads and pending opportunities. Plan 11 must route billing entitlement and purchase-sheet visibility to the Android ad host.

Debug uses Google's sample app ID and demo interstitial unit. Release enables the SDK only when both Gradle properties `admobAppId` and `admobInterstitialId` are provided. The build rejects mismatched publisher IDs and Google's demo publisher. A release without configured IDs leaves initialization disabled. Production also starts with Unknown entitlement until billing resolves it. [Google test ads](https://developers.google.com/admob/android/next-gen/test-ads) · [UMP consent and privacy options](https://developers.google.com/admob/android/next-gen/privacy)

Before enabling production ads, register the final Android package in AdMob, create an interstitial unit, publish the required UMP messages, and configure the production IDs. Publish the exact seller line from the AdMob account at the developer site's `/app-ads.txt`, link that site in the Play listing, and complete AdMob app verification and readiness review. Verify the end-of-task ad placement against the serving policy during internal testing. [App verification](https://support.google.com/admob/answer/14538460) · [Set up app-ads.txt](https://support.google.com/admob/answer/9363762)

For the Android privacy notice and Play Data safety form, document the app's local PDF processing and its separate integration with Google for advertising, consent and fraud prevention. Review the shipped SDK's collection and sharing for approximate location derived from IP, app interactions, diagnostics, and device or account identifiers. The app itself passes no PDF contents, filenames, destinations, passwords, or export identifiers to the ad SDK. Complete the ads and advertising ID declarations using the merged release manifest and the actual serving configuration. [Google Play SDK data disclosure](https://developers.google.com/ad-manager/mobile-ads-sdk/android/next-gen/privacy/play-data-disclosure)

## Verification

Run `./gradlew :androidApp:assembleDebug :androidApp:assembleRelease :androidApp:testDebugUnitTest :shared:testAndroidHostTest :webApp:compileKotlinWasmJs`. Session tests cover the three-export threshold, monotonic cooldown, repeated returns, a missed opportunity with no display, and switching through Paid and Unknown.

The Android debug and unsigned release APKs built successfully. The APK manifests use the sample app ID in debug and an empty app ID in the unconfigured release. The three ad session tests, shared Android host tests, Kotlin/Wasm compilation, and browser Worker regression passed. The local emulator exited before Android booted and Android Studio's accessibility bridge could not open Device Manager. Live demo-ad display and dismissal, a UMP test message, and the offline picker-to-save flow remain device acceptance checks. Production registration, hosted app-ads.txt verification, and Play declarations require the final listing and account.


## Test placements

- Android debug uses Google's sample app ID and official demo interstitial unit. A debug build with no billing key treats unresolved entitlement as Free for demo ads. The existing consent, network, frequency, and completed-save gates still apply. A verified paid entitlement still suppresses ads. [Google AdMob demo units](https://developers.google.com/admob/android/next-gen/test-ads)
- Open the Wasm app on a loopback host with `?test-ads=1` to reveal the web test placement. It sits beside the How it works guide on wide screens and below it on narrow screens. It is a local, labeled placeholder and sends no ad request. Production AdSense serving requires the site's own publisher and ad unit, consent setup, and Ready status. [AdSense site review](https://support.google.com/adsense/answer/12131223)

Verified the web placeholder at 1280 px and 390 px. The default URL omits it. Both builds and all four ad-session tests passed. Actual Android demo creative delivery was not exercised.
