00–04: implemented, latest phase 04 CI successful (46488861608). Device QA deferred by owner.
05: release candidate implementation: per-account incoming/outgoing marker evidence, clean confirmation, preview/clean isolated checkpoints, private-only guarded deletion. Stable signing workflow and audit pending CI. No claim of real device safety or signed release before verification.

RC1 CI successful 46490297689; owner reports real scan slow then error (code unavailable). RC2 changes committed for performance and failure isolation. CI and real-account reproduction pending. Stable signing still requires owner key.

RC2 extra adapter contract tests and randomized stress cases added; code changes still require CI/device confirmation.

RC2 private-only preview added; cleanup avoids group history because groups cannot be deleted safely. Ordinary preview remains unchanged in scope.

RC2 CI successful 46580762277, live owner report FULL/PREVIEW/GetChatHistory_TIMEOUT. RC3 retries history at same anchor with <=32 messages and 40s timeout; persistent timeout isolated, three consecutive timeout chats end with resumable network-stall result. CI pending. No mutation retry.
