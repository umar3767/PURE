package app.pure.cleaner

enum class ChatKind { PRIVATE, BASIC_GROUP, SUPERGROUP, CHANNEL, SECRET, UNKNOWN }

/** Fail closed. No caller can opt into revoke=true. */
object DeletePolicy {
    fun permits(kind: ChatKind, messageLocalOnly: Boolean, chatLocalOnly: Boolean): Boolean =
        (kind == ChatKind.PRIVATE || kind == ChatKind.BASIC_GROUP) && messageLocalOnly && chatLocalOnly
}
