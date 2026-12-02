# QA
## 00
- [x] Документация и требования зафиксированы.
## 01
- [x] Статическая сверка: TDLib deleteMessages revoke всегда true для супергрупп, каналов и секретных чатов; эти типы запрещены политикой.
- [x] CI: сборка TDLib, APK, lint и JUnit; успешный запуск #3.
- [ ] Реальный телефон ARM64: установка, вход по номеру и коду, 2FA при наличии, повторный запуск.
- [ ] Два тестовых аккаунта: точный маркер PURE_PHASE01_TEST в личном чате, удаление только у себя; собеседник по-прежнему видит маркер.
- [ ] Проверка входящего и исходящего маркера отдельно; сверка обычной группы без фактического удаления.
- [ ] Супергруппа/канал/секретный/неизвестный тип: отказ.
- [ ] Проверка неверного кода, неверных API credentials, потери сети, отсутствия утечки данных.
- [ ] Проверка безопасности native build и 16KB page alignment.
## Позже
Пагинация, фильтр, контрольные точки, отмена, массовые операции и финальный UI не реализованы.

### Evidence
- PASS: compiled exact DeletePolicy.kt (Git blob 531f264c64e22ca35467bc2ccae381ddbc62eefd) with local kotlinc and ran a standalone exhaustive harness on JVM: 24/24. This is not the Android JUnit execution.
- CI run https://github.com/umar3767/PURE/actions/runs/46470497306 started; result pending at time of recording.

- CI #1 FAILED in dependency setup: `sdkmanager: command not found` (exit 127), no Android compilation occurred. Fix commit `40a08096ae7f9bd99af2ae64b8c706d0f183e5ab` adds explicit Android command-line tools setup. Verification pending on new run.

- CI #2 (https://github.com/umar3767/PURE/actions/runs/46471516056): Android SDK installation, official native TDLib build, Kotlin/Java compilation, testDebugUnitTest and assembleDebug completed; lintDebug FAILED solely on generated TdApi.java (5382 KB, LintError: source too large). Six warnings reported; full report not retained. No APK artifact published. Raise PSI limits to 32768 KB and scope LintError exclusion to generated upstream TdApi.java only; keep abortOnError and all PURE lint checks. Separate TDLib cache save from app build and retain QA reports even on failure. Verification pending.

CI #3 SUCCESS: https://github.com/umar3767/PURE/actions/runs/46475008425 (88e020b0f1f3861262c76081c5396b5c7c0d02f7). All build job steps succeeded: native TDLib, JUnit task, APK assembly, lint, native library presence and artifact upload. APK artifact ID 15406702228, QA artifact ID 15405138890. Real device authorization and local-only deletion test remain pending; phase 02 not started.

## Device confirmation — 2026-11-30
Owner reports APK installs, Telegram login succeeds, and requested private-chat test marker deletion works. No independent device inspection; other scenarios (2FA, outgoing marker, groups, failures, 16KB alignment) remain unverified and must be revisited before production. Phase 01 basic gate accepted by owner.

## 02
- [x] Run filter tests and performance smoke test in CI.
- [x] Verify full Android build and lint after filter changes.
- [x] No connection from filter to deletion or real chats.

CI #4 / phase02 latest: https://github.com/umar3767/PURE/actions/runs/46480247774 completed successfully. Filter tests and Android CI passed.

## 03
- [x] Fake port tests (previous scope, successful CI run 46482609504): short pages, anchor deletion, duplicates, archive/new chats, old edits, cancellation/resume, permission denial and action/account isolation.
- [x] Android CI: compile, tests, lint and artifacts (previous scope, run 46482609504).
- [ ] Real device read-only full and incremental preview; cancel and resume.
- [ ] Live cleanup remains disabled in UI; verify private incoming/outgoing and failure paths on dedicated test accounts before enabling production mass deletion.

### Phase 03 scope change
Owner requests no channel scanning. Main/archive channels excluded at enumeration and engine boundary; history has defensive guard. Tests now reject any attempted channel history request and exercise full, quick, resume, both actions, channel-only account and group retention. New CI pending.

- [x] Updated channel-exclusion CI run 46485792025 completed successfully. Device verification deferred by owner to final QA.

## 04
- [ ] Android build, lint, UI presentation unit tests.
- [ ] Device visual inspection: small screens, system insets, keyboard, larger font scale, screen reader, rotation.
- [ ] Device flow: authorization, last successful preview timestamp, full/quick gating, event counters, stop, result, resume, background cancellation.
- [ ] Stable signing and integration verification remain phase 05; debug signature may differ between CI runs.

- Phase 04 CI 46487642166: Kotlin compilation failed (TextView selectable setter); fixed in fe008da10340feded986657e66b9da2c0a68179f.
- CI 46488050225: Kotlin compilation, unit tests and APK assembly succeeded; lint failed on API 27-only windowLightNavigationBar in base API 26 theme. Removed redundant attribute; dark navigation remains default and Activity explicitly clears light system UI flags. No lint suppression. New CI pending.

- [x] Phase 04 successful CI 46488861608 (compile, tests, lint, APK).
## 05
- [ ] New unit tests and Android CI.
- [ ] Device test incoming/outgoing marker with peer confirmation; app gates cleanup per account until both pass.
- [ ] Test full/quick cleanup only on disposable conversations; groups read-only, channels excluded.
- [ ] Stable owner-held signing key configured and fingerprint verified across two builds.
- [ ] Device flow, offline/stop/restart, 16KB alignment, security audit and performance.

- [x] RC1 CI 46490297689 success (debug/release compile, tests, lint, alignment). Owner reports a long scan ending in error; exact code unknown.
## RC2 regression
- [ ] Cache enumeration, no per-message preview RPC, two no-progress probes, reduced durable writes, operation-coded errors, inaccessible chat continuation, no successful watermark on partial, 10k-message fake load and resume tests.
- [ ] Device repro (exact error code if any), account-size performance and real deletion verification.

RC2 adapter regression tests exercise generated TDLib request classes (not live account): cache/channel exclusion, preview no RPC, fresh rights/content, revoke=false, missing/changed message, mutation failure, read error classification and cancellation. 40 seeded randomized pagination/deletion cases and 1,000 generated Unicode strings added. CI pending.

RC2: private-only preview and cleanup skip all groups before history loading; ordinary preview remains all accessible non-channel chats. Separate per-action checkpoints and regression test, partial result label, copyable non-sensitive error code. CI pending.

- [x] RC2 CI 46580762277 passed (build, tests, lint, audit, alignment). Owner reproduced FULL/PREVIEW/GetChatHistory_TIMEOUT on device.
## RC3 timeout regression
- [ ] Same-anchor smaller-page retry, two timeouts -> isolated chat failure, cancellation during retry, non-history errors propagate, partial checkpoint/resume and sustained outage circuit breaker tests. Live network verification pending.

- [x] RC3 CI 46582945187 passed. Live account follow-up not confirmed.
## RC4 owner-approved revoke-for-all scope
Previous local-only tests are historical evidence, NOT valid for RC4. New policy requires fresh canBeDeletedForAllUsers, revoke=true, supported chat type, new per-account proof; test each type with consenting participants. No local-only fallback, no channels. New synthetic tests and CI pending. Real device proof pending. Signing still owner action.

- [x] RC4 CI 46625693511 successful.
## RC5 direct cleanup
- [ ] CI: synthetic tests, lint, audit, APK. Exactly one mutation call site with revoke=true, no marker UI or gateway paths, no cleanup without confirmation. Old cleanup checkpoint namespace invalidated. Live behavior remains unverified; use disposable chats before mass deletion.

## RC6 UI
- [ ] CI compile, lint and tests including finite wireframe projection and real event increments.
- [ ] Phone visual/lifecycle testing, reduced motion, small screen, existing session retained on same-key update.
- [ ] Owner signing key configured; verify second signed build installs over first. Existing ephemeral debug signature migration not possible without original key.

## RC7 hardening
- [ ] Stress projection 10,003 frames, 10,000 seeded terminal event deltas, time boundaries; compile/lint/audit; source compatibility comparison against RC5. Stop ticker on page change and activity stop; guard late result callbacks. Actual Android UI, live Telegram and matching-certificate update remain unverified.

## PURE 2.0
Current acceptance matrix and actual verification: PURE_2_QA.md. Prior local-only/marker/cleanup UI notes above are historical and superseded by PURE_2_MASTER.md. Existing automated regressions are retained.
