package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import app.pure.cleaner.DeletePolicy
import app.pure.cleaner.filter.RussianFilter
import org.drinkless.tdlib.TdApi

/** Called on a single worker thread. Request errors never become empty history. */
class TdScanPort(private val request: (TdApi.Function<*>, Boolean) -> TdApi.Object, private val stop: StopToken,
    private val cachedChat: (Long)->TdApi.Chat? = { null }): ScanPort {
    private var discovery: (Int)->Unit = {}
    private var historyRetry: (String)->Unit = {}
    override fun onHistoryRetry(progress: (String)->Unit) { historyRetry=progress }
    override fun onDiscovery(progress: (Int)->Unit) { discovery=progress }
    private var cleanKinds: Set<ChatKind> = emptySet()
    fun authorizeCleanup(kinds:Set<ChatKind>) { cleanKinds=kinds.intersect(DeletePolicy.supportedKinds) }
    private fun read(q: TdApi.Function<*>): TdApi.Object {
        stop.check()
        val r = request(q, false)
        stop.check()
        if (r is TdApi.Error) throw ScanFailure(q.javaClass.simpleName+"_TD_"+r.code)
        return r
    }
    private inline fun <reified T: TdApi.Object> typed(q: TdApi.Function<*>): T =
        read(q) as? T ?: throw ScanFailure("TD_RESPONSE")
    override fun accountId(): Long = typed<TdApi.User>(TdApi.GetMe()).id
    override fun serverTime(): Long = typed<TdApi.OptionValueInteger>(TdApi.GetOption("unix_time")).value
    private fun kind(chat: TdApi.Chat): ChatKind = when(val t = chat.type) {
        is TdApi.ChatTypePrivate -> ChatKind.PRIVATE
        is TdApi.ChatTypeBasicGroup -> ChatKind.BASIC_GROUP
        is TdApi.ChatTypeSupergroup -> if (t.isChannel) ChatKind.CHANNEL else ChatKind.SUPERGROUP
        is TdApi.ChatTypeSecret -> ChatKind.SECRET
        else -> ChatKind.UNKNOWN
    }
    override fun chats(): List<ChatRef> {
        val ids = linkedSetOf<Long>()
        var totalLoads=0
        for (list in listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            var loads = 0
            while (true) {
                stop.check()
                if (++loads > 20000) throw ScanFailure("CHAT_LIMIT")
                when(val r = request(TdApi.LoadChats(list,100),false)) {
                    is TdApi.Ok -> { discovery(++totalLoads); continue }
                    is TdApi.Error -> if (r.code == 404) break else throw ScanFailure("LoadChats_TD_"+r.code)
                    else -> throw ScanFailure("CHAT_LIST")
                }
            }
            val result = typed<TdApi.Chats>(TdApi.GetChats(list,100000))
            if (result.chatIds.size >= 100000) throw ScanFailure("CHAT_LIMIT")
            ids.addAll(result.chatIds.toList())
        }
        return ids.mapNotNull { id ->
            stop.check()
            val c = cachedChat(id) ?: typed<TdApi.Chat>(TdApi.GetChat(id))
            if(c.id!=id) throw ScanFailure("CHAT_ID")
            val type = kind(c)
            if (type !in DeletePolicy.supportedKinds) null else ChatRef(c.id,c.title,type)
        }
    }
    private fun text(c: TdApi.MessageContent): String? = when(c) {
        is TdApi.MessageText -> c.text?.text
        is TdApi.MessageAnimation -> c.caption?.text
        is TdApi.MessageAudio -> c.caption?.text
        is TdApi.MessageDocument -> c.caption?.text
        is TdApi.MessagePhoto -> c.caption?.text
        is TdApi.MessageVideo -> c.caption?.text
        is TdApi.MessageVoiceNote -> c.caption?.text
        is TdApi.MessagePaidMedia -> c.caption?.text
        else -> null
    }
    override fun history(chat: ChatRef, anchor: Long, limit: Int): List<ScanMessage> {
        // Defensive guard: even a caller bypassing ScanEngine must not load channel history.
        if (chat.kind !in DeletePolicy.supportedKinds) throw ScanFailure("CHANNEL_EXCLUDED")
        stop.check()
        val result=try {
            request(TdApi.GetChatHistory(chat.id,anchor,0,limit,false),false)
        } catch(e:ScanFailure) {
            if(e.code!="GetChatHistory_TIMEOUT") throw e
            stop.check()
            historyRetry("GetChatHistory_TIMEOUT")
            stop.check()
            // Retry the SAME anchor, smaller batch. Do not turn timeouts into empty history.
            try {
                request(TdApi.GetChatHistory(chat.id,anchor,0,minOf(limit,32),false),false)
            } catch(second:ScanFailure) {
                if(second.code=="GetChatHistory_TIMEOUT") throw ChatUnavailable("GetChatHistory_TIMEOUT")
                throw second
            }
        }
        stop.check()
        if(result is TdApi.Error) {
            if(result.code in listOf(400,403,404)) throw ChatUnavailable("HISTORY_TD_"+result.code)
            throw ScanFailure("HISTORY_TD_"+result.code)
        }
        val messages=result as? TdApi.Messages ?: throw ScanFailure("HISTORY_RESPONSE")
        return messages.messages.map { m ->
            if (m.chatId != chat.id) throw ScanFailure("HISTORY_CHAT")
            ScanMessage(m.id,m.date.toLong(),m.editDate.toLong(),text(m.content))
        }
    }
    private fun readMessage(chatId:Long,messageId:Long):TdApi.Message? {
        stop.check()
        val r=request(TdApi.GetMessage(chatId,messageId),false)
        stop.check()
        if(r is TdApi.Error && r.code==404) return null
        if(r is TdApi.Error) throw ScanFailure("GetMessage_TD_"+r.code)
        return r as? TdApi.Message ?: throw ScanFailure("TD_RESPONSE")
    }
    fun deleteCandidate(candidate: Candidate, fingerprint: (String) -> String, beforeSend: () -> Unit): Removal {
        if (accountId() != candidate.account) throw ScanFailure("ACCOUNT_CHANGED")
        val chat = typed<TdApi.Chat>(TdApi.GetChat(candidate.chat))
        if (chat.id != candidate.chat) throw ScanFailure("CHAT_ID")
        if (kind(chat) != candidate.kind || kind(chat) !in DeletePolicy.supportedKinds) return Removal.FORBIDDEN
        val m = readMessage(candidate.chat,candidate.message) ?: return Removal.CHANGED
        if (m.id != candidate.message || m.chatId != candidate.chat) throw ScanFailure("MESSAGE_ID")
        val content = text(m.content) ?: return Removal.CHANGED
        if (m.date.toLong()!=candidate.date || m.editDate.toLong()!=candidate.edited || fingerprint(content)!=candidate.fingerprint)
            return Removal.CHANGED
        return removeChecked(ChatRef(chat.id,"",kind(chat)),ScanMessage(m.id,m.date.toLong(),m.editDate.toLong(),content),Action.CLEAN_ALL,stop,beforeSend)
    }
    override fun remove(chat: ChatRef, message: ScanMessage, action: Action, stop: StopToken): Removal =
        removeChecked(chat,message,action,stop) {}
    private fun removeChecked(chat: ChatRef, message: ScanMessage, action: Action, stop: StopToken, beforeSend: () -> Unit): Removal {
        stop.check()
        if (chat.kind !in DeletePolicy.supportedKinds) return Removal.FORBIDDEN
        // Preview counts candidates, not confirmed rights; never make per-message network requests.
        if (action != Action.CLEAN_ALL) return Removal.WOULD_DELETE
        if (chat.kind !in cleanKinds) return Removal.FORBIDDEN
        val current = typed<TdApi.Chat>(TdApi.GetChat(chat.id))
        if (current.id != chat.id) throw ScanFailure("CHAT_ID")
        if (kind(current) != chat.kind || kind(current) !in cleanKinds) return Removal.FORBIDDEN
        val response=readMessage(chat.id,message.id) ?: return Removal.CHANGED
        val m=response
        if (m.id != message.id || m.chatId != chat.id) throw ScanFailure("MESSAGE_ID")
        val value = text(m.content)
        if (value.isNullOrBlank() || value != message.text || m.editDate.toLong()!=message.edited || m.date.toLong()!=message.date || !RussianFilter.inspect(value).reject) return Removal.CHANGED
        val properties = request(TdApi.GetMessageProperties(chat.id,message.id),false)
        stop.check()
        if(properties is TdApi.Error && properties.code in listOf(400,403,404)) return Removal.FORBIDDEN
        if(properties is TdApi.Error) throw ScanFailure("PROPERTIES_TD_"+properties.code)
        val props = properties as? TdApi.MessageProperties ?: throw ScanFailure("PROPERTIES_RESPONSE")
        if (!DeletePolicy.permits(kind(current),props.canBeDeletedForAllUsers))
            return Removal.FORBIDDEN
        stop.check()
        // A mutation is never retried after a timeout or uncertain response.
        beforeSend()
        val result = request(TdApi.DeleteMessages(chat.id,longArrayOf(message.id),true),true)
        if (result is TdApi.Error && result.code == 429) throw DeleteRateLimited()
        if (result is TdApi.Error && result.code in listOf(400,403,404)) return Removal.FORBIDDEN
        if (result !is TdApi.Ok) throw ScanFailure("DELETE_UNCONFIRMED")
        return Removal.DELETED
    }
}
