package app.pure.cleaner

enum class ChatKind { PRIVATE, BASIC_GROUP, SUPERGROUP, CHANNEL, SECRET, UNKNOWN }

/** Explicit revoke-for-all only. MessageProperties is authoritative for individual messages. */
object DeletePolicy {
    val supportedKinds = setOf(ChatKind.PRIVATE, ChatKind.BASIC_GROUP, ChatKind.SUPERGROUP)
    fun permits(kind: ChatKind, messageForAll: Boolean): Boolean =
        kind in supportedKinds && messageForAll
}
