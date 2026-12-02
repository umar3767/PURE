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
