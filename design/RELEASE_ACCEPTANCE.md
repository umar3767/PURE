# PURE 2.0 — Release acceptance / no data loss

The approved design branch can produce a release candidate only after every existing CI gate and added visual checks pass. The production package remains app.pure.cleaner (versionCode 13, versionName 2.0.0); no session/store migration or deletion semantics changed in visual work. Keep the original installed application until update compatibility is confirmed.

## Signing
- Use the **existing** owner's PKCS12 keystore with alias pure, its password, and expected certificate SHA-256. GitHub secrets PURE_KEYSTORE_B64 and PURE_KEYSTORE_PASSWORD, repository variable PURE_CERT_SHA256. Do not send secrets in chat or commit them. If a key is missing, the unsigned artifact is not an installable release. Never silently create a substitute signing identity.
- CI verifies APK signature, exact configured certificate digest, native 16 KiB alignment and checksum before signed candidate publication. Debug/synthetic artifacts are not releases. A signed candidate is not final acceptance.
- If the old installed APK was signed with a different certificate, **stop**. Do not uninstall, clear app data, or override signature checks. Verify the existing key and original certificate locally with Android SDK apksigner. The public digest is not a secret, but private keys/passwords are.

## Physical-device acceptance (ARM64)
1. Check the new artifact comes from the green run for the exact candidate commit. Verify SHA256SUMS and apksigner verify --verbose --print-certs. Compare certificate with previous APK and confirm versionCode is not lower. Use adb install -r on a disposable test installation/phone first, never uninstall old data to force an update.
2. Open HOME: #000 background, PURE_ / sphere / two identical action buttons; no gray focus overlay; quick disabled until a real full scan succeeds. Check app rotation, font scale 1.3/2, reduced motion, actual keyboard on auth fields. No real credentials in screenshots/logs.
3. Verify PATHS remains smooth and separate from statistics on device, and stops when leaving foreground/stopping. Check screen transition and action focus. For diagnostic performance use local Android frame stats without recording private content. Emulator draw comparison is not a real-device FPS measurement.
4. Verify supported login and read-only scan using a controlled account only with owner permission. Do not run live destructive deletion tests without separate explicit consent. Use existing synthetic engine tests for mutation safety. Verify preserved local settings/session on same-key update.
5. Record results, commit final acceptance, merge tested branch into main and use main CI to publish signed candidate with same certificate. If anything fails, leave main and installed previous version intact.

## Status
Last green CI #30, 46846093678, commit 750a5be. New focus/black palette, performance and expanded native checks pending new CI. Signing, physical ARM64 and same-key upgrade not proven. No final release claim until completed.

## Latest verified run


CI 46865905302 (c0c1a3e, job 143407088021) SUCCESS. All seven configurations passed three instrumentation tests each (21/21 executions). QA artifact 15595983264 inspected: 70 PNGs, 53 JVM tests (0 failures/errors/skips), both lint XML reports 0 errors, 51 warnings each. Baseline 393x873 scale 1.0 has pure black dominant background in all 15 main-screen captures; dialog panel #0C0C0C. Enabled HOME, AUTH/error/IME, scan, result, confirmation and deletion progress/results reviewed as synthetic software renders. Baseline motion and IME assertions executed as part of passing test; not physical-device FPS or live Telegram verification. ARM64 native 16KiB alignment and release zipalign passed. Debug artifact 15596736815; unsigned release 15596128024. Signing step explicitly reports owner signing not configured; no signed artifact. Existing owner keystore/password/pinned cert must be configured securely or original key used locally. Do not uninstall existing installation. Same-certificate physical upgrade, hardware performance and final acceptance still pending. Main unchanged. No code change in this record.
