package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import app.pure.cleaner.filter.RussianFilter
import java.util.concurrent.atomic.AtomicBoolean

enum class ScanMode { FULL, QUICK }
enum class Action { PREVIEW, CLEAN }
enum class Removal { DELETED, WOULD_DELETE, FORBIDDEN, CHANGED }
enum class Outcome { DONE, STOPPED, FAILED }
data class ChatRef(val id: Long, val title: String, val kind: ChatKind)
data class ScanMessage(val id: Long, val date: Long, val edited: Long, val text: String?)
data class Counts(val chats: Int = 0, val visited: Long = 0, val checked: Long = 0,
    val matched: Long = 0, val deleted: Long = 0, val wouldDelete: Long = 0, val skipped: Long = 0)
data class Checkpoint(val time: Long, val chats: Set<Long>)
data class Pending(val mode: ScanMode, val started: Long, val finishedChats: Set<Long>, val counts: Counts)
data class Saved(val success: Checkpoint? = null, val pending: Pending? = null)
data class ScanResult(val outcome: Outcome, val counts: Counts, val code: String? = null)
data class ScanEvent(val operation: String, val counts: Counts, val title: String? = null)
class ScanFailure(val code: String): RuntimeException(code)
class ScanStopped: RuntimeException()
class StopToken {
    private val stopped = AtomicBoolean(false)
    fun cancel() { stopped.set(true) }
    fun check() { if (stopped.get()) throw ScanStopped() }
}
interface ScanPort {
    fun accountId(): Long
    fun serverTime(): Long
    fun chats(): List<ChatRef>
    /** Descending IDs; an inclusive anchor may recur. Limit <= 100. */
    fun history(chat: ChatRef, anchor: Long, limit: Int): List<ScanMessage>
    /** Must re-read permissions and contents, and never revoke for others. */
    fun remove(chat: ChatRef, message: ScanMessage, action: Action, stop: StopToken): Removal
}
interface ScanStore {
    fun load(account: Long, action: Action): Saved
    fun save(account: Long, action: Action, state: Saved)
}
class ScanEngine(private val port: ScanPort, private val store: ScanStore,
    private val reject: (String) -> Boolean = { RussianFilter.inspect(it).reject }) {
    fun run(mode: ScanMode, action: Action, resume: Boolean, stop: StopToken,
        event: (ScanEvent) -> Unit = {}): ScanResult {
        var counts = Counts()
        try {
            stop.check()
            val account = port.accountId()
            if (account <= 0) throw ScanFailure("ACCOUNT")
            val saved = store.load(account, action)
            val now = port.serverTime()
            if (now <= 0 || now < (saved.success?.time ?: 0)) throw ScanFailure("CLOCK")
            if (mode == ScanMode.QUICK && saved.success == null) throw ScanFailure("FULL_REQUIRED")
            val pending = saved.pending?.takeIf { resume && it.mode == mode }
            val start = pending?.started ?: now
            if (start > now) throw ScanFailure("CLOCK")
            val completed = pending?.finishedChats?.toMutableSet() ?: mutableSetOf()
            // A resumed run rechecks completed chats for changes since the original start.
            // Incomplete chats restart at the head; never rely on a potentially deleted cursor.
            fun persist() = store.save(account, action, Saved(saved.success, Pending(mode, start, completed.toSet(), counts)))
            persist()
            event(ScanEvent("LIST", counts))
            // Broadcast channels are outside the scan scope, including archive and resume.
            val chats = port.chats().filter { it.kind != ChatKind.CHANNEL }.distinctBy { it.id }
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
                var anchor = 0L
                var page = page(chat, anchor)
                while (page.isNotEmpty()) {
                    stop.check()
                    val last = page.last().id
                    // Fetch the next page BEFORE deleting a possible pagination anchor.
                    val next = older(chat, last, stop)
                    for (message in page) {
                        stop.check()
                        counts = counts.copy(visited = counts.visited + 1)
                        val value = message.text
                        if (value.isNullOrBlank() || maxOf(message.date, message.edited) < cutoff) continue
                        counts = counts.copy(checked = counts.checked + 1)
                        if (!reject(value)) continue
                        counts = counts.copy(matched = counts.matched + 1)
                        // Private chats only: basic-group destructive behavior has not yet been device-tested.
                        val removal = if (chat.kind != ChatKind.PRIVATE) Removal.FORBIDDEN
                            else port.remove(chat, message, action, stop)
                        counts = when (removal) {
                            Removal.DELETED -> {
                                if (action != Action.CLEAN) throw ScanFailure("PREVIEW_MUTATION")
                                counts.copy(deleted = counts.deleted + 1)
                            }
                            Removal.WOULD_DELETE -> counts.copy(wouldDelete = counts.wouldDelete + 1)
                            Removal.FORBIDDEN, Removal.CHANGED -> counts.copy(skipped = counts.skipped + 1)
                        }
                    }
                    anchor = last
                    page = next
                    persist()
                    event(ScanEvent("PAGE", counts, chat.title))
                }
                completed.add(chat.id)
                counts = counts.copy(chats = counts.chats + 1)
                persist()
                event(ScanEvent("CHAT_DONE", counts, chat.title))
            }
            stop.check()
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
        // Short pages do not imply end; confirm an empty/anchor-only page twice.
        repeat(3) {
            stop.check()
            val result = page(chat, anchor)
            if (result.isNotEmpty()) return result
        }
        return emptyList()
    }
}
