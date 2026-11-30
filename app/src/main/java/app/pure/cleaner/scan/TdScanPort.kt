package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import app.pure.cleaner.DeletePolicy
import app.pure.cleaner.filter.RussianFilter
import org.drinkless.tdlib.TdApi

/** Called on a single worker thread. Request errors never become empty history. */
class TdScanPort(private val request: (TdApi.Function<*>, Boolean) -> TdApi.Object, private val stop: StopToken): ScanPort {
    private fun read(q: TdApi.Function<*>): TdApi.Object {
        stop.check()
        val r = request(q, false)
        stop.check()
        if (r is TdApi.Error) throw ScanFailure("TD_"+r.code)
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
        for (list in listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())) {
            var loads = 0
            while (true) {
                stop.check()
                if (++loads > 20000) throw ScanFailure("CHAT_LIMIT")
                when(val r = request(TdApi.LoadChats(list,100),false)) {
                    is TdApi.Ok -> continue
                    is TdApi.Error -> if (r.code == 404) break else throw ScanFailure("TD_"+r.code)
                    else -> throw ScanFailure("CHAT_LIST")
                }
            }
            val result = typed<TdApi.Chats>(TdApi.GetChats(list,100000))
            if (result.chatIds.size >= 100000) throw ScanFailure("CHAT_LIMIT")
            ids.addAll(result.chatIds.toList())
        }
        return ids.mapNotNull { id ->
            val c = typed<TdApi.Chat>(TdApi.GetChat(id))
            val type = kind(c)
            if (type == ChatKind.CHANNEL) null else ChatRef(c.id,c.title,type)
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
        if (chat.kind == ChatKind.CHANNEL) throw ScanFailure("CHANNEL_EXCLUDED")
        return typed<TdApi.Messages>(TdApi.GetChatHistory(chat.id,anchor,0,limit,false)).messages.map { m ->
            if (m.chatId != chat.id) throw ScanFailure("HISTORY_CHAT")
            ScanMessage(m.id,m.date.toLong(),m.editDate.toLong(),text(m.content))
        }
    }
    private fun readMessage(chatId:Long,messageId:Long):TdApi.Message? {
        stop.check()
        val r=request(TdApi.GetMessage(chatId,messageId),false)
        stop.check()
        if(r is TdApi.Error && r.code==404) return null
        if(r is TdApi.Error) throw ScanFailure("TD_"+r.code)
        return r as? TdApi.Message ?: throw ScanFailure("TD_RESPONSE")
    }
    override fun remove(chat: ChatRef, message: ScanMessage, action: Action, stop: StopToken): Removal {
        stop.check()
        if (chat.kind != ChatKind.PRIVATE) return Removal.FORBIDDEN
        val current = typed<TdApi.Chat>(TdApi.GetChat(chat.id))
        if (kind(current) != ChatKind.PRIVATE) return Removal.FORBIDDEN
        val response=readMessage(chat.id,message.id) ?: return Removal.CHANGED
        val m=response
        if (m.id != message.id || m.chatId != chat.id) throw ScanFailure("MESSAGE_ID")
        val value = text(m.content)
        if (value.isNullOrBlank() || value != message.text || m.editDate.toLong()!=message.edited || !RussianFilter.inspect(value).reject) return Removal.CHANGED
        val props = typed<TdApi.MessageProperties>(TdApi.GetMessageProperties(chat.id,message.id))
        if (!DeletePolicy.permits(kind(current),props.canBeDeletedOnlyForSelf,current.canBeDeletedOnlyForSelf))
            return Removal.FORBIDDEN
        if (action == Action.PREVIEW) return Removal.WOULD_DELETE
        stop.check()
        // A mutation is never retried after a timeout or uncertain response.
        val result = request(TdApi.DeleteMessages(chat.id,longArrayOf(message.id),false),true)
        if (result !is TdApi.Ok) throw ScanFailure("DELETE_UNCONFIRMED")
        return Removal.DELETED
    }
}
