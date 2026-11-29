# QA and release

## Shared verification matrix

| Area | Evidence |
|---|---|
| PDF correctness | Synthetic fixtures for mixed page sizes, inherited rotation, scans, embedded fonts, form widgets, links, signed/encrypted docs, corrupted/truncated input, and printable output. Verify page count/order, rendering, text selectability and encrypted open behavior as applicable. Warn before editing signed documents and document known compatibility limits. |
| Resource use | Measure time and peak memory on the lowest supported Android test device and representative mobile browsers. Include large compressed inputs, high pixel counts, canceled jobs and low storage. Set measured limits before launch. |
| Android | Test minSdk and a current device or emulator, provider URI behavior, rotation, process interruption, airplane mode, and successful save/reopen. Run store test track, AdMob test ads and Billing license tests. |
| Browser | Verify supported Chromium, Firefox and Safari releases on desktop and representative phones. Cover picker, downloads, keyboard and screen reader basics, first online load, subsequent offline reload, and deployed asset upgrades. |
| Privacy | Inspect network requests during PDF jobs. Confirm file contents, names and passwords stay out of requests, logs and web caches. Verify scratch cleanup and accurate privacy disclosures. |

## Release sequence

1. Run shared and platform tests, Android release build, and production web distribution. Preserve commands, toolchain versions, reports and artifact hashes. Check open source notices for transitive and bundled dependencies.
2. Prepare Android listing, screenshots, access instructions, ads declaration, Data safety, privacy URL, content rating, prices and regional settings. Verify applicable target SDK and 16 KB page-size support for native binaries. Store signing material and secrets outside source control. Upload the signed bundle to internal testing when authorized.
3. Confirm production access. Eligible newer personal accounts need a closed test of at least 12 participants continuously opted in for 14 days before requesting access. Recruit testers early if applicable.
4. Preview web distribution on free static hosting. Check individual Wasm asset sizes, HTTPS, correct Wasm MIME type, offline readiness, and cache update behavior. Smoke-test the deployed artifact. Preserve the previous release for rollback.
5. Review all acceptance results with the owner before external publication. Use staged rollout if appropriate. Monitor Play stability and review feedback. Pause the rollout or ship a fix if exports can corrupt data or paid users unexpectedly see ads.

## Definition of done

Each tool has passing shared and platform acceptance evidence. No known source-file loss, inadvertent plaintext export, or document upload. Ads and billing failures leave the local tools usable. Publishing decisions, tested versions, remaining limitations, and rollback steps are documented.

[Play testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465) · [Play target API requirements](https://support.google.com/googleplay/android-developer/answer/11926878) · [Android 16 KB page sizes](https://developer.android.com/guide/practices/page-sizes) · [Cloudflare Pages limits](https://developers.cloudflare.com/pages/platform/limits/)
