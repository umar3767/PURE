00–04: implemented, latest phase 04 CI successful (46488861608). Device QA deferred by owner.
05: release candidate implementation: per-account incoming/outgoing marker evidence, clean confirmation, preview/clean isolated checkpoints, private-only guarded deletion. Stable signing workflow and audit pending CI. No claim of real device safety or signed release before verification.

RC1 CI successful 46490297689; owner reports real scan slow then error (code unavailable). RC2 changes committed for performance and failure isolation. CI and real-account reproduction pending. Stable signing still requires owner key.

RC2 extra adapter contract tests and randomized stress cases added; code changes still require CI/device confirmation.

RC2 private-only preview added; cleanup avoids group history because groups cannot be deleted safely. Ordinary preview remains unchanged in scope.

RC2 CI successful 46580762277, live owner report FULL/PREVIEW/GetChatHistory_TIMEOUT. RC3 retries history at same anchor with <=32 messages and 40s timeout; persistent timeout isolated, three consecutive timeout chats end with resumable network-stall result. CI pending. No mutation retry.

2026-12-01 owner explicitly changed deletion scope to all participants. 1.1.0 RC4 implements verified per-type cleanup with separate CLEAN_ALL checkpoint and revoke proof namespace, no reuse of old local-only proofs. RC3 timeout CI passed 46582945187. RC4 CI and manual tests pending.

RC4 CI 46625693511 successful. Owner requests direct cleanup without manual test markers. RC5 removes marker onboarding and proof gating, retains per-run explicit consent, fresh permission and content checks, supported chat scope, separate reset cleanup checkpoint. RC5 CI pending.

RC5 CI passed 46626783012. RC6 UI-only polish: Canvas perspective wireframe, activity indicator, elapsed real time, bounded event deltas, result panel. App ID and storage schema unchanged; versionCode 11. Stable signed release remains conditional on owner secrets. CI pending.

RC7 review: cancel terminal callbacks when leaving page or stopping activity; narrow-screen core height; bounded bar geometry; projection and terminal event stress tests; byte-for-byte RC5 non-UI compatibility guard. CI pending; owner signing remains unconfigured.

## PURE 2.0
Owner approved full-cycle specification supersedes previous stage gates and old cleanup flows. Implementation and current evidence are tracked in PURE_2_PROGRESS.md and PURE_2_QA.md. Do not interpret historical RC notes as current completion or production signing evidence.
