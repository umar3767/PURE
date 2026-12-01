package app.pure.cleaner.scan
import app.pure.cleaner.ChatKind

/** Account-bound revoke-for-all evidence; never import local-only proof. */
data class SafetyProof private constructor(val mask:Int) {
    val incoming:Boolean get()=mask and 1 != 0
    val outgoing:Boolean get()=mask and 2 != 0
    val basicGroup:Boolean get()=mask and 4 != 0
    val supergroup:Boolean get()=mask and 8 != 0
    val kinds:Set<ChatKind> get()=buildSet {
        if(incoming && outgoing) add(ChatKind.PRIVATE)
        if(basicGroup) add(ChatKind.BASIC_GROUP)
        if(supergroup) add(ChatKind.SUPERGROUP)
    }
    val unlocked:Boolean get()=kinds.isNotEmpty()
    fun confirm(kind:ChatKind,outgoing:Boolean):SafetyProof {
        val flag=when(kind) {
            ChatKind.PRIVATE -> if(outgoing) 2 else 1
            ChatKind.BASIC_GROUP -> 4
            ChatKind.SUPERGROUP -> 8
            else -> 0
        }
        return fromMask(mask or flag)
    }
    companion object {
        fun fromMask(value:Int)=SafetyProof(if(value in 0..15) value else 0)
    }
}
