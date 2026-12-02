package app.pure.cleaner.scan
import app.pure.cleaner.ChatKind
import app.pure.cleaner.DeletePolicy
import app.pure.cleaner.filter.RussianFilter

// Frozen RC7 engine, test-only baseline for same-dataset comparison.
class BaselineScanEngine(private val port: ScanPort, private val store: ScanStore,
    private val cleanKinds: Set<ChatKind> = DeletePolicy.supportedKinds,
    private val reject: (String) -> Boolean = { RussianFilter.inspect(it).reject }) {
    fun run(mode: ScanMode, action: Action, resume: Boolean, stop: StopToken,
        event: (ScanEvent) -> Unit = {}): ScanResult {
        var counts = Counts()
        try {
            stop.check()
            val account = port.accountId()
            if (account <= 0) throw ScanFailure("ACCOUNT")
            if(action==Action.CLEAN_ALL && cleanKinds.intersect(DeletePolicy.supportedKinds).isEmpty()) throw ScanFailure("CLEAN_SCOPE_REQUIRED")
            val saved = store.load(account, action)
            val now = port.serverTime()
            if (now <= 0 || now < (saved.success?.time ?: 0)) throw ScanFailure("CLOCK")
            if (mode == ScanMode.QUICK && saved.success == null) throw ScanFailure("FULL_REQUIRED")
            val pending = saved.pending?.takeIf { resume && it.mode == mode }
            if (resume && pending == null) throw ScanFailure("NO_PENDING")
            val start = pending?.started ?: now
            if (start > now) throw ScanFailure("CLOCK")
            val completed = pending?.finishedChats?.toMutableSet() ?: mutableSetOf()
            // A resumed run rechecks completed chats for changes since the original start.
            // Incomplete chats restart at the head; never rely on a potentially deleted cursor.
            fun persist() = store.save(account, action, Saved(saved.success, Pending(mode, start, completed.toSet(), counts)))
            persist()
            event(ScanEvent("LIST", counts))
            // Broadcast channels are outside the scan scope, including archive and resume.
            port.onDiscovery { n -> event(ScanEvent("DISCOVERY",counts,code=n.toString())) }
            // Only explicitly authorized supported types enter cleanup.
            val chats = port.chats().filter { chat -> when(action) {
                Action.PREVIEW -> chat.kind != ChatKind.CHANNEL
                Action.PREVIEW_PRIVATE -> chat.kind == ChatKind.PRIVATE
                Action.CLEAN_ALL -> chat.kind in cleanKinds && chat.kind in DeletePolicy.supportedKinds
            } }.distinctBy { it.id }
            var firstError: String? = null
            var consecutiveTimeouts=0
            completed.retainAll(chats.map { it.id }.toSet())
            persist()
            for (chat in chats) {
                stop.check()
                val cutoff = when {
                    chat.id in completed -> (start - 5).coerceAtLeast(0)
                    mode == ScanMode.QUICK && chat.id in saved.success!!.chats -> (saved.success.time - 5).coerceAtLeast(0)
                    else -> 0
                }
                event(ScanEvent("CHAT", counts, chat.title))
                port.onHistoryRetry { code -> event(ScanEvent("HISTORY_RETRY",counts,chat.title,code)) }
                try {
                var page = page(chat, 0L)
                var lastUi = 0L
                while (page.isNotEmpty()) {
                    stop.check()
                    val last = page.last().id
                    // Fetch the next page BEFORE deleting a possible pagination anchor.
                    val next = if (action == Action.CLEAN_ALL) older(chat, last, stop) else null
                    for (message in page) {
                        stop.check()
                        counts = counts.copy(visited = counts.visited + 1)
                        val value = message.text
                        if (value.isNullOrBlank() || maxOf(message.date, message.edited) < cutoff) continue
                        counts = counts.copy(checked = counts.checked + 1)
                        if (!reject(value)) continue
                        counts = counts.copy(matched = counts.matched + 1)
                        val removal = if (chat.kind !in DeletePolicy.supportedKinds) Removal.FORBIDDEN
                            else port.remove(chat, message, action, stop)
                        counts = when (removal) {
                            Removal.DELETED -> {
                                if (action != Action.CLEAN_ALL) throw ScanFailure("PREVIEW_MUTATION")
                                counts.copy(deleted = counts.deleted + 1)
                            }
                            Removal.WOULD_DELETE -> {
                                if (action == Action.CLEAN_ALL) throw ScanFailure("CLEAN_NOT_CONFIRMED")
                                counts.copy(wouldDelete = counts.wouldDelete + 1)
                            }
                            Removal.FORBIDDEN, Removal.CHANGED -> counts.copy(skipped = counts.skipped + 1)
                        }
                    }
                    val tick = System.nanoTime()
                    if (lastUi==0L || tick-lastUi >= 200_000_000L || page.size < 100) {
                        event(ScanEvent("PAGE", counts, chat.title))
                        lastUi=tick
                    }
                    page = next ?: older(chat,last,stop)
                }
                completed.add(chat.id)
                counts = counts.copy(chats = counts.chats + 1)
                persist()
                consecutiveTimeouts=0
                event(ScanEvent("CHAT_DONE", counts, chat.title))
                } catch (e: ChatUnavailable) {
                    completed.remove(chat.id)
                    counts=counts.copy(errors=counts.errors+1)
                    if(firstError==null) firstError=e.code
                    persist()
                    event(ScanEvent("CHAT_ERROR",counts,chat.title,e.code))
                    consecutiveTimeouts=if(e.code=="GetChatHistory_TIMEOUT") consecutiveTimeouts+1 else 0
                    // Avoid waiting indefinitely across the whole account during a sustained outage.
                    if(consecutiveTimeouts>=3) return ScanResult(Outcome.FAILED,counts,"HISTORY_NETWORK_STALLED")
                }
            }
            stop.check()
            if(firstError!=null) return ScanResult(Outcome.FAILED,counts,"PARTIAL_"+firstError)
            // Only a completed run advances the successful watermark. Preview and clean stores are isolated.
            store.save(account, action, Saved(Checkpoint(start, chats.map { it.id }.toSet()), null))
            return ScanResult(Outcome.DONE, counts)
        } catch (_: ScanStopped) {
            return ScanResult(Outcome.STOPPED, counts)
        } catch (e: ScanFailure) {
            return ScanResult(Outcome.FAILED, counts, e.code)
        } catch (_: Exception) {
            return ScanResult(Outcome.FAILED, counts, "INTERNAL")
        }
    }
    private fun page(chat: ChatRef, anchor: Long): List<ScanMessage> {
        val raw = port.history(chat, anchor, 100)
        if (raw.any { it.id <= 0 } || raw.zipWithNext().any { (a,b) -> a.id < b.id })
            throw ScanFailure("HISTORY_ORDER")
        if (anchor != 0L && raw.any { it.id > anchor }) throw ScanFailure("HISTORY_CURSOR")
        return raw.distinctBy { it.id }.filter { anchor == 0L || it.id < anchor }
    }
    private fun older(chat: ChatRef, anchor: Long, stop: StopToken): List<ScanMessage> {
        // Short pages do not imply end. Confirm a no-progress response once.
        repeat(2) {
            stop.check()
            val result = page(chat, anchor)
            if (result.isNotEmpty()) return result
        }
        return emptyList()
    }
}
