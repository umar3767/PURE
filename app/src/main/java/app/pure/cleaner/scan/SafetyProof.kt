package app.pure.cleaner.scan

/** Account-bound evidence recorded only after acknowledged marker deletion and peer confirmation. */
data class SafetyProof private constructor(val mask:Int) {
    val incoming:Boolean get()=mask and 1 != 0
    val outgoing:Boolean get()=mask and 2 != 0
    val unlocked:Boolean get()=incoming && outgoing
    fun confirm(outgoing:Boolean)=fromMask(mask or if(outgoing) 2 else 1)
    companion object {
        fun fromMask(value:Int)=SafetyProof(if(value in 0..3) value else 0)
    }
}
