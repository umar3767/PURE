package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import app.pure.cleaner.DeletePolicy
import app.pure.cleaner.filter.RussianFilter
import java.util.concurrent.atomic.AtomicBoolean

enum class ScanMode { FULL, QUICK }
enum class Action { PREVIEW, CLEAN_ALL, PREVIEW_PRIVATE }
enum class Removal { DELETED, WOULD_DELETE, FORBIDDEN, CHANGED }
enum class Outcome { DONE, STOPPED, FAILED }
data class ChatRef(val id: Long, val title: String, val kind: ChatKind)
data class ScanMessage(val id: Long, val date: Long, val edited: Long, val text: String?)
data class Counts(val chats: Int = 0, val visited: Long = 0, val checked: Long = 0,
    val matched: Long = 0, val deleted: Long = 0, val wouldDelete: Long = 0, val skipped: Long = 0, val errors: Int = 0)
data class Checkpoint(val time: Long, val chats: Set<Long>)
data class Pending(val mode: ScanMode, val started: Long, val finishedChats: Set<Long>, val counts: Counts)
data class Saved(val success: Checkpoint? = null, val pending: Pending? = null) {
    fun quickEntry(): QuickEntry = when {
        success != null -> QuickEntry.QUICK
        pending?.mode == ScanMode.FULL -> QuickEntry.RECOVER_FULL
        else -> QuickEntry.FIRST_FULL
    }
}
/** Entry routing is not a success watermark. FULL_REQUIRED remains enforced in the engine. */
enum class QuickEntry { QUICK, RECOVER_FULL, FIRST_FULL }
data class ScanResult(val outcome: Outcome, val counts: Counts, val code: String? = null)
data class ScanEvent(val operation: String, val counts: Counts, val title: String? = null, val code: String? = null)
class ScanFailure(val code: String): RuntimeException(code)
class ScanStopped: RuntimeException()
/** Only explicit read-side access errors can be isolated. Mutations never use this exception. */
class ChatUnavailable(val code: String): RuntimeException(code)
class StopToken {
    private val stopped = AtomicBoolean(false)
    fun cancel() { stopped.set(true) }
    fun check() { if (stopped.get()) throw ScanStopped() }
}
interface ScanPort {
    fun accountId(): Long
    fun serverTime(): Long
    fun chats(): List<ChatRef>
    fun onDiscovery(progress: (Int) -> Unit) {}
    fun onHistoryRetry(progress: (String) -> Unit) {}
    /** Descending IDs; an inclusive anchor may recur. Limit <= 100. */
    fun history(chat: ChatRef, anchor: Long, limit: Int): List<ScanMessage>
    /** CLEAN_ALL must re-read permissions and contents, and only revoke with explicit permission. PREVIEW is an estimate. */
    fun remove(chat: ChatRef, message: ScanMessage, action: Action, stop: StopToken): Removal
}
interface ScanStore {
    fun load(account: Long, action: Action): Saved
    fun save(account: Long, action: Action, state: Saved)
}
class ScanEngine(private val port: ScanPort, private val store: ScanStore,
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
                Action.PREVIEW -> chat.kind in DeletePolicy.supportedKinds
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
                    persist() // Candidates and page progress commit together before presentation.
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
        // Probe strictly below an inclusive anchor. Repeated anchor alone is not proof of EOF.
        if(anchor <= 1L) return emptyList()
        stop.check()
        val raw=port.history(chat,anchor-1,100)
        if(raw.any {it.id<=0 || it.id>=anchor} || raw.zipWithNext().any {(a,b)->a.id<b.id})
            throw ScanFailure("HISTORY_NO_PROGRESS")
        return raw.distinctBy {it.id}
    }
}
