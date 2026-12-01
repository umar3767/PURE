# PURE 1.1.1 RC5 — текущая версия
После авторизации полная очистка доступна сразу, без тестовых сообщений. Единственное обязательное действие — подтверждение удаления ДЛЯ ВСЕХ. Фильтр, проверка прав на каждое сообщение, исключение каналов, остановка и обработка тайм-аутов сохранены. Первая очистка полная: старые контрольные точки очистки не используются. Предварительный просмотр необязателен, но рекомендуется. Удаление необратимо; проверка на реальных аккаунтах ещё не подтверждена.

## История предыдущих версий
# PURE 1.1.0 RC4 — current scope (2026-12-01)
**Warning: cleanup now deletes FOR EVERYONE, not just locally.** This supersedes all historical local-only instructions below. Delete only when Telegram's per-message canBeDeletedForAllUsers flag is true. Private, basic group and supergroup types unlock separately; channels and secret chats excluded from cleanup. In a consenting test chat use PURE_REVOKE_TEST as the last message. Confirm the marker disappeared for the other participant; private chats require both directions, groups one marker per type. Old local-only proofs and clean checkpoints are not reused. Preview remains read-only, estimates candidates rather than permission. Confirm every cleanup and inspect preview first. No recovery for deleted messages. Manual tests pending.

## Historical implementation notes (previous scope)
# PURE
Минималистичная утилита очистки Telegram для Android. Этап 01: диагностика авторизации и прав удаления, НЕ готовый очиститель.
- Android 8+; текущая тестовая сборка ARM64.
- CI: GitHub Actions, workflow Phase 01 Android. Native TDLib собирается из закреплённого upstream commit.
- Локально: JDK 17, Gradle 8.10.2, Linux/WSL, Android SDK 34/35, NDK 28.2.13676358, CMake 3.22.1, gperf, php-cli, perl, ninja. `bash scripts/build-tdlib.sh`, затем `gradle :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`.
- Получить собственный API ID/hash на https://my.telegram.org/apps и вводить только в установленном APK; не передавать в чат/GitHub. Сборка не содержит credentials.
- Для теста на двух отдельных аккаунтах: отправить точный текст PURE_PHASE01_TEST в личный чат, выбрать чат в диагностике PURE, подтвердить удаление маркера только у себя. Проверить на втором аккаунте, что маркер остался. Не тестировать на важных сообщениях.
- Супергруппы, каналы, секретные и неизвестные чаты заблокированы для удаления. В обычных группах проверка прав доступна, фактическое тестовое удаление отключено.
- Полная/быстрая очистка отсутствует. Не переходить к этапу 02 до подтверждённой сборки и ручной проверки.

## Phase 03 diagnostic
Full and quick previews available in APK; no bulk deletion in UI. New/edited filtering uses server start-time watermark with overlap and scans history to find older edits; quick saves filter work but may still fetch all history. Resume restarts incomplete chat and checks edits in completed chats. Preview checkpoints are isolated from cleanup. Private-chat only deletion adapter exists for later integration; all other chat types skipped pending permission verification. A single exact Phase 01 marker test remains available. No message texts recorded. Real account scan uses only main/archive lists and accessible history; no atomic Telegram snapshot.

Каналы полностью исключены из полной, быстрой и возобновлённой проверки; приложение получает метаданные списка чатов для определения их типа, но не запрашивает историю каналов. Обычные группы и супергруппы остаются в прежней области проверки.

## Phase 04 terminal UI
Black/white native screens, home status and last successful preview start time, full/quick/resume controls, actual counters and bounded event log, stop and result. No percentages without a known total. Channels remain excluded. Mass deletion still not exposed; device QA and stable signing deferred to phase 05.

## 1.0 release candidate
Real cleanup is gated by two exact marker deletions on the current account: incoming and outgoing. For each, verify the other participant still sees the marker and confirm in PURE. Only private chats are eligible, groups are read-only, channels excluded. Every cleanup requires explicit confirmation. Strict filter can delete innocent messages locally; preview recommended. No mass deletion starts automatically.

RC2: cached chat discovery, preview candidates without per-message permission RPC, fresh permission/content checks retained for every deletion. Inaccessible history is reported and other chats continue; partial scan does not advance the success checkpoint. Read timeout 25 seconds; mutation timeout remains 60 seconds. Quick still visits history for old edits. Actual speed depends on Telegram/network and chat size.

RC2 includes adapter contract tests using synthetic TDLib responses and deterministic random history/Unicode tests. These do not certify live Telegram behavior.

RC2 adds a private-only preview with independent checkpoint. Actual cleanup now requests only private-chat history; ordinary preview still covers groups. Partial scans clearly labeled; diagnostic copy contains only build, mode, action and error code.

RC3 handles the reported GetChatHistory_TIMEOUT: retry same cursor once with a smaller page (up to 32); unresolved history is not marked checked, other chats continue. Three consecutive timed-out chats stop the scan to avoid account-wide prolonged stalls. Resume after restoring connectivity. No change to deletion safeguards.
