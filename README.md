# PURE 2.0
Native Android/Kotlin Telegram text/caption checker. Strict local Russian filtering; false positives are possible. Private chats, basic groups and supergroups, main list and archive. Channels and secret chats excluded.

Home: **Полная проверка**, then **Быстрая проверка** once Full succeeds. Both are read-only. Result: **Удалить найденное**, with explicit irreversible-deletion confirmation. Every candidate is rechecked for current content, account, chat type and Telegram revoke permission. No local-only fallback, background deletion or media analysis. Quick may still read old history to find edits.

Design: PRECISION / PARTICLES / MATRIX CORE / original Terminus / MONOGRAM. Candidate data encrypted with Android Keystore; original session preserved on compatible same-key updates.

Build: JDK 17, Gradle 8.10.2, SDK 35, NDK 28.2.13676358. Run `bash scripts/build-tdlib.sh`, `python3 scripts/audit.py`, `python3 scripts/check-upgrade.py`, then `gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:lintRelease`.

[Signing](docs/SIGNING.md) · [Storage](docs/PURE_2_STORAGE.md) · [Progress](PURE_2_PROGRESS.md) · [QA and release limitations](PURE_2_QA.md) · [Full specification](PURE_2_MASTER.md).
CI debug APK is a testing build, not a stable signed update. No claim of live Telegram/device validation unless explicitly recorded in QA.
