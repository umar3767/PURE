# PURE — current approved specification
The full owner-approved specification is [PURE_2_MASTER.md](PURE_2_MASTER.md). It supersedes historical 1.x user flows.

Native Kotlin Android, app.pure.cleaner, existing TDLib pin and ARM64, no server/analytics/media analysis. Russian strict filter and local session confidentiality remain mandatory.

HOME has only Full and Quick read-only checks. Quick requires successful new-format Full for this account. Check results persist protected candidates; Delete found operates on an explicitly confirmed immutable snapshot, without history rescan. Only private/basic-group/supergroup messages with fresh canBeDeletedForAllUsers may be deleted, one message per revoke=true call. Channels/secret/unknown excluded before history and deletion. No local-only fallback, chat deletion, message edits, automatic/background deletion or mutation retries after uncertainty.

PRECISION monochrome, original Terminus Regular/Bold glyphs, MONOGRAM icon, HOME B with PARTICLES, and PATHS (not MATRIX CORE) activity; see design/APPROVED.md. No version, old modes, chat contents or scroll containers in UI. Consent each time; partial and uncertain outcomes remain explicit. Never publish credentials, sessions or message contents. FLAG_SECURE, backup off and cleartext off remain required.

Release gate and actual evidence: PURE_2_QA.md. A build is not proof of real Telegram behavior, safe upgrade or owner signing.

2026-12-04 UX correction after owner reports disabled Quick: once verified HomeState is loaded, Quick button is an enabled entry point. If current account has no successful new-format FULL, it offers explicit first FULL or resumes a pending FULL. Actual QUICK remains gated by successful checkpoint; no partial/error watermark advancement. Failed state load allows both controls to retry loading only.
