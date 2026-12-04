# PURE 2.0 QA
Baseline source: de9332168fb4dc922f781c74272e8ed7ca8d2a36.
- PASS: clean checkout and source/spec audit performed.
- NOT RUN: new unit tests, Android compile/lint, device/UI, upgrade and signing.
- NOT RUN: real Telegram operations; no real chats used for testing.

## Local integration, 2026-12-02
- PASS: original filter/policy/adapter/engine/UI regression + new candidate/deletion tests, 52 JVM tests, zero failures (first integrated run).
- PASS: 100,000-message synthetic read-only history: 100,000 checked, 10,000 matches, 1,013 requests, 155 ms JVM-only engine timing. This does NOT measure TDLib network, encrypted SQLite or device performance; baseline comparison pending.
- PASS: debug and unsigned release assembly on JDK 17 / Gradle 8.10.2 / SDK35.
- FIXED: local runtime was JRE-only; installed JDK17. Used system CA trust for proxied Gradle (TLS remains verified).
- FIX IN VERIFICATION: Android instrumentation requires legacy platform test libraries, explicit useLibrary added.
- BLOCKED locally: no /dev/kvm; software emulator refuses userdata creation (requires 7372.80 MB, available ~2790 MB even after sparse-image reclamation). CI emulator job added; actual CI status pending.

## Resume audit
- FAIL (previous commit 6b0542bb, run 46805929430): 52/53 JVM tests passed; benchmark baseline incompatible scope. Corrected fixture; rerun required.
- PASS (previous CI): source safety and upgrade guards. Lint/device QA skipped after failed test.
- Pending: new CI run, visual and migration device checks, permanent signing. No real-account verification.

## CI 46809387692 (f7e62559)
- PASS: source safety and schema upgrade checks, all 53 JVM tests including 100k benchmark, debug and unsigned release assembly, lintDebug and lintRelease.
- BLOCKED: Android instrumentation not executed. Emulator 37.3.10.0 terminated immediately: `Software CPU emulation (-accel off) is not supported`. The subsequent boot timeout was a symptom, not a UI failure.
- FIX PENDING VERIFICATION: upstream KVM udev setup, explicit hardware acceleration, permission preflight and bounded 900 s boot timeout. No device assertions or release gates removed.
- NOT RUN in this CI: post-device native/zipalign verification, APK artifact publication and signing. Real Telegram operations and actual same-key upgrade remain unverified.

## CI 46811729473 (81720262)
- PASS: compile, 53 JVM tests, both lint tasks, source and upgrade audit; KVM permissions and initial boot.
- BLOCKED: guest lost Android system services after reporting boot complete. No compatible device; no instrumentation assertions executed. Native verification/publication/signing steps skipped.
- FIX PENDING: updated emulator image/renderer and readiness gate; precompile synthetic APKs outside emulator runtime; diagnostic artifacts on failure. No assertions or release gates relaxed. Real-account and same-key upgrade remain unverified.

## CI 46812520759 (b67a2ac)
- PASS: 53 JVM tests, compile and both lint tasks, source/upgrade audit, synthetic APK build, API 35 emulator boot and readiness.
- PASS: testScreensAndRealCyrillicFont on first 320x568 configuration (only one of two instrumentation tests failed).
- FAIL: testEncryptedQueueMigrationIsolationAndCorruption; Android SQLite rejects a result-producing statement via execSQL. CandidateDatabase secure_delete assignment now uses rawQuery, verifies security/durability PRAGMAs and initializes schema transactionally. Added rollback/unsupported-version regression. Pending re-run; all previous assertions retained.
- NOT RUN: remaining device configurations, post-device native alignment, APK artifacts/signing, actual same-key update and live Telegram.

## CI 46814970694 (19005b6)
- PASS: source/upgrade audit, compile, 53 JVM tests, both lint tasks, synthetic build, KVM and API 35 readiness.
- PASS: 3/3 Android tests on 320x568: UI/font, encrypted queue migration/isolation/corruption, forced transaction rollback/unsupported version. SQLite failure resolved.
- FAIL: screenshot export PNG validation after Gradle connected tests succeeded. Cause not conclusively established; likely target cleanup after connected task. Explicit install/direct runner with exact count/status and screenshot validation replaces connected task in device script; assertions retained.
- Pending: full four-layout sweep, native checks, APK publication/signing. Actual same-key update and real Telegram unverified.

## CI 46817959072 (abaf8d36)
- PASS: compile, 53 JVM tests, both lint tasks, source/upgrade checks; API 35 boot and 3/3 instrumentation tests on first layout.
- FAIL: shell validator malformed grep pattern after test success; screenshot and remaining layouts not reached.
- FIX: literal anchored report checks and exact success count. Local bash -n and four synthetic report validation cases PASS. Await new CI for end-to-end validation. Signing, actual same-key upgrade and live Telegram remain unverified.


## PRECISION B + PATHS design branch
- Source implementation committed separately; inspect branch diff before merge. Existing regression gates preserved, added native checks for AUTH field dimensions, HOME action equality, independent graphic rectangles, STOPPING, shared numeric size, true bold Cyrillic, explicit confirmation and cancellation. Device sweep expanded to 430x932, 393x873 scale 1.3 and 2.0. No new tests claimed PASS until executed.
- PASS (font data only, not Android): converted 1,356 bold glyphs against pinned original BDF/cmap; nonempty outlines for required Cyrillic and Latin/digits; whole-font checksum 0xB1B0AFBA. FontTools --bold can regenerate equivalent outlines/metadata (not guaranteed byte-identical to initial outline encoder).
- BLOCKED locally: git clone DNS; no local Android SDK/Gradle. NOT RUN: Kotlin Android compile, lint, JVM regressions, emulator checks, actual font render, native FPS, screenshot comparison, same-key upgrade, signing, live Telegram. Extreme font-scale/IME layout and sequential fallback need native validation. Do not treat design mockup QA or old baseline CI as evidence for new UI.

- PASS (Git object comparison only): branch diff limited to UI, font, documentation and synthetic QA files. TelegramGateway.kt, SecureStore.kt, CandidateDatabase.kt, TdScanPort.kt, app/build.gradle.kts, AndroidManifest.xml, scripts/audit.py and scripts/check-upgrade.py have identical blob SHAs to baseline main. No Android build or runtime assertion executed.


## Design CI #28 — 46838141947 (9cbb3f6)
- PASS: source safety/upgrade audit, compile, debug/release assembly, 53 JVM tests (0 failures, 0 errors; parsed XML from artifact 15582448918).
- FAIL: lintDebug and lintRelease reports each contain the same six WrongConstant errors and 47 warnings. MainActivity.kt lines 138 and 174, PrecisionPage.kt line 150: numeric breakStrategy/hyphenationFrequency assignments. Fix: use LineBreaker.BREAK_STRATEGY_SIMPLE and Layout.HYPHENATION_FREQUENCY_NONE (same numeric values); no suppressions. Verification pending new CI.
- WARNINGS: 22 DrawAllocation, 8 SetTextI18n, 6 ViewConstructor, 5 IconLauncherShape and 6 other warnings per variant. Not claimed resolved. Layout allocation warnings merit review after device evidence; no unrelated changes in this fix.
- NOT RUN: synthetic build/emulator, native/zipalign checks, APK publication/signing. QA diagnostic artifact uploaded successfully. No production-ready claim.


## Design CI #29 — 46843885800 (791a6a2)
- PASS: source audit, compile, debug/release assembly, 53 JVM tests (XML: zero failures/errors), lintDebug and lintRelease (zero errors; debug 53 warnings), synthetic APKs, KVM, emulator boot/install.
- PASS: encrypted queue migration/isolation/corruption and page rollback/unsupported schema at 320x568.
- FAIL: screen instrumentation at line 40 no-scroll assertion; logcat in artifact 15585532304 confirms AssertionFailedError on UI thread, runner reported process crash. Second window focus before assertion is consistent with AlertDialog framework scroll wrapper; exact offending class not recorded, hypothesis pending verification.
- FIX: custom Dialog with no standard AlertDialog wrapper; FLAG_SECURE before show, same cancel/delete consent callbacks. Test no-scroll on actual app content including custom dialog, not platform decor. UI assertion failures propagate back to runner with screen names; screenshot recorded before assertions, valid partial screenshots exported on failure. No checks removed or relaxed for app-owned content.
- NOT RUN: remaining layouts, final native alignment, artifact publication, signing, real Telegram. New CI required.


## Design CI #30 — 46846093678 (750a5be)
- PASS: full branch CI, source guards, compilation, debug/unsigned release assembly; parsed all 9 JVM XML reports: 53 tests, 0 failures/errors; both lint XML reports 0 errors, 53 warnings each.
- PASS: emulator device tests, 3/3 at each of 320x568, 360x640, 393x873, 430x932 (scale 1), 393x873 at 1.3 and 2.0, 640x360 at 1.3; total 21/21. QA archive contains 49 PNG frames. Previous no-scroll failure no longer reproduces.
- PASS: ARM64 library presence, ELF 16 KiB alignment, release zipalign, debug APK artifact upload.
- VISUAL OPEN: dominant background in each 393x873-1.0 main-screen PNG is #1F1F1F (measured from image pixels), not #000000. Cause unverified; distinguish software capture from physical device rendering. Synthetic HOME both disabled because gateway absent. No full visual fidelity PASS. IME/live motion/real device and warnings require further review.
- NOT RUN: owner-key signing deliberately skipped on design branch; same-certificate upgrade, real Telegram. Debug artifact 15586003983; QA artifact 15585534664. Main not merged.


## Final polish / release candidate gate
- Source changes address root-focus overlay hypothesis, enforce #000 gutters in native screenshot, capture enabled HOME/empty queue without backend or mutation, and optimize sphere traversal. Existing 3 instrumentation cases across 7 layouts preserved; new 9 screenshots per layout required (63). All previous tests remain. Actual re-run required; no visual PASS claimed until new artifacts inspected.
- Signing uses existing PURE_KEYSTORE_B64/PURE_KEYSTORE_PASSWORD/PURE_CERT_SHA256 only, verifies pinned certificate and alignment after QA. Approved branch can produce signed candidate; missing owner key yields explicitly unsigned artifact, never a final installable release. No secrets added or read. Same-key physical-device upgrade and live motion/IME still unverified. No real deletion test.

- Added baseline native auth/IME and movement/reduced-motion assertions within existing screen test; requires 70 PNGs across seven configurations (63 standard + 7 baseline-only). No credentials or TDLib calls; exact prior 3-test count remains. Motion frame comparison verifies changing/static frames only, not physical FPS. All new checks pending CI. No release acceptance until new results.


## Final polish CI 46850232501 (67c89a7)
- PASS: source guards, compile and test, debug and unsigned release assembly.
- FAIL: both lint XML reports, 4 errors / 45 warnings each. NewApi: styles.xml:5 API27 attribute with minSdk26. WrongConstant: MainActivity.kt:148,186 and PrecisionPage.kt:154. Actual XML inspected from QA artifact 15589217245.
- FIX: remove redundant windowLightNavigationBar theme item (existing systemUiVisibility=0 retained); restore exact named compile-time LineBreaker constant that passed CI #30. Same break strategy; no suppressions or API minimum change. All new native assertions and release gates retained. Pending next CI; native checks/signing not reached.


CI 46865905302 (c0c1a3e, job 143407088021) SUCCESS. All seven configurations passed three instrumentation tests each (21/21 executions). QA artifact 15595983264 inspected: 70 PNGs, 53 JVM tests (0 failures/errors/skips), both lint XML reports 0 errors, 51 warnings each. Baseline 393x873 scale 1.0 has pure black dominant background in all 15 main-screen captures; dialog panel #0C0C0C. Enabled HOME, AUTH/error/IME, scan, result, confirmation and deletion progress/results reviewed as synthetic software renders. Baseline motion and IME assertions executed as part of passing test; not physical-device FPS or live Telegram verification. ARM64 native 16KiB alignment and release zipalign passed. Debug artifact 15596736815; unsigned release 15596128024. Signing step explicitly reports owner signing not configured; no signed artifact. Existing owner keystore/password/pinned cert must be configured securely or original key used locally. Do not uninstall existing installation. Same-certificate physical upgrade, hardware performance and final acceptance still pending. Main unchanged. No code change in this record.


## 2026-12-04 functional follow-up
- NOT VERIFIED on owner device: exact QUICK symptom (disabled vs running slowly vs error), reason for reported 15 skips. Source proves gate and preview estimate semantics, not actual permissions of owner messages.
- Changes: contextual FULL requirement hint; QUICK visited/read counters; candidate label; separate denied/changed breakdown; explicit 429 stop, preserve pending for new consent, no automatic mutation retry. Existing scan checkpoint and channel exclusions unchanged. Other unexpected mutation response remains quarantined. Added 20/5/15 synthetic breakdown, 429 pending and adapter one-call tests. CI pending; physical device/real account not tested.


2026-12-04 owner confirmed QUICK button inactive. Verified `home` used success!=null as button enabled state, even after partial FULL with candidates. Change only entry routing: once HomeState loads, both actions enabled; QuickEntry QUICK uses original mode/resume, RECOVER_FULL offers explicit pending FULL resume, FIRST_FULL offers first FULL; if home load failed both actions retry state read, never initiate scan without account. No new watermark, no weakening FULL_REQUIRED. Restore prior progress and retained queue through existing resume logic. Added two JVM tests (routing and partial recovery with older unscanned messages) and native UI dialog/cancel checks in existing instrument test. Previous 607857e deletion diagnostics/429 fix retained. CI pending, no owner device logs or release signing verification. Main unchanged.


2026-12-04 update compatibility incident: owner requests no uninstall and full preservation of previous state. Extracted signer X.509 certs from APK Signature Scheme v2 blocks of actual downloaded prior CI artifact 15596736815 and new artifact 15810527780, verified outer ZIP digests against GitHub metadata and inner APK hashes against delivered files. Prior APK SHA-256 156e0dd4e8114978e700bf71b95009d60528d70b2439da0fc583bba8d7de1054, signer 8d9a148ea6da20bb869f0886dfc501a5e03d54e2d1071482fa945dc312b42648; new APK SHA-256 237def1ac5c59ac528b4746d013577eae092e1fe4d88ea206b95091d2e88f64c, signer ecdcae670e26f817fafe9f853f5095a6549dc1ece75223b0220796ae9a12ec87. Both Android Debug, different certificates. Exact installed APK certificate not independently verified. Run 47269677855 passed all CI checks but owner key absent; no original private key in available APK/QA artifacts. Do not claim in-place update is available. SecureStore uses AndroidKeyStore and app-private data; uninstall risks losing session, checkpoints and protected queue; copying APK or encrypted data is not a backup. Add public previous-cert baseline and exact signer check before signed publication, label debug TEST-ONLY-NOT-AN-UPDATE; preserve source/storage/identity and existing CI gates. No new key generated or secrets handled. CI for guard pending. Only original signing key can enable normal direct update for that prior certificate; recover it or leave existing app intact. Future migration requires explicit owner choice, never silently change baseline.


2026-12-04 owner explicitly accepted independent 2.0.1 installation alongside old PURE after Android package conflict. New applicationId app.pure.cleaner.next, same Kotlin namespace, explicit Activity class, versionCode 14, label PURE 2.0.1. Existing package app.pure.cleaner and its certificate baseline are retained, no uninstall/data cleanup/migration. Existing scan/deletion logic and storage code unchanged. New package starts with empty app-private state and requires fresh authorization/FULL. CI instrumentation target/run-as and identity guards changed for new package; all existing tests remain. Separate owner secret PURE_NEXT_SIGNING (RSA PKCS8 DER + X.509 certificate DER in JSON, generated offline on owner's device; never store key in Git/logs/artifacts). CI verifies APK identity/signature/alignment and requires separate new certificate pin for future updates; first signed artifact is a candidate pending pin. No key generated in CI. GitHub connector cannot write repository secrets, so owner must configure one secret once. New CI and physical-device co-install/upgrade not yet verified. Main unchanged.


PURE 2.0.1 CI run 47299143122, commit 39993ce, job 144925996698: all build, lint, source audit, seven emulator configurations (21/21 instrumentation executions), ARM64 alignment and independent package identity checks passed. aapt verified app.pure.cleaner.next, versionCode 14, versionName 2.0.1. Artifacts: QA 15823992931, unsigned release 15824242359, test-only debug 15824272143. No signed APK: CI reported missing PURE_NEXT_SIGNING at that time. Owner subsequently confirmed adding repository secret; content/presence not independently verified. Trigger fresh CI via this documentation commit (not skip-ci) to obtain first signed candidate. Pin verified public certificate before distribution. Old package and data remain untouched; real-device co-install and future update not verified.


2026-12-04: first persistent signed independent release CI 47301472060, job 144933806333, head 2b59d828. All job gates PASS, first-install signed artifact 15825272860. Downloaded artifact ZIP matched GitHub SHA256; APK SHA256 624557862796465378a83eb8f1413caa864b66805b1f69beba2112802d2fc8b2 matched included checksum, archive integrity passed. CI apksigner verifies v2/v3, one RSA-3072 signer; independently extracted embedded v2 X.509 certificate and matched SHA256 884ae747a3c6d5d7cadffa3347848476832dc1826aec3533d4720d46a055191c. Pin this public certificate in design/NEXT_UPDATE_BASELINE.sha256 before distribution; old baseline unchanged. QA artifact 15824606640: 58 JVM tests (0 failures/errors/skips), 21/21 instrumentation executions, 70 PNGs, lint 0 errors / 53 warnings each. Signed APK is suitable for first installation alongside old PURE; no automatic history migration, physical device co-install and future in-place update not yet verified. Owner must retain local key backup and repository secret unchanged. No secret read or copied. Pin commit is documentation-only and skips CI; next normal build must enforce pinned signer.
