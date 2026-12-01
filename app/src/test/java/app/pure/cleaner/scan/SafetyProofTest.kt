package app.pure.cleaner.scan
import app.pure.cleaner.ChatKind
import org.junit.Assert.*
import org.junit.Test
class SafetyProofTest {
    @Test fun bothDirectionsRequiredForPrivate() {
        val empty=SafetyProof.fromMask(0)
        assertFalse(empty.unlocked)
        assertFalse(empty.confirm(ChatKind.PRIVATE,false).confirm(ChatKind.PRIVATE,false).unlocked)
        assertFalse(empty.confirm(ChatKind.PRIVATE,true).confirm(ChatKind.PRIVATE,true).unlocked)
        assertEquals(setOf(ChatKind.PRIVATE),empty.confirm(ChatKind.PRIVATE,false).confirm(ChatKind.PRIVATE,true).kinds)
    }
    @Test fun separateGroupProofAndUnsupportedKinds() {
        val empty=SafetyProof.fromMask(0)
        assertEquals(setOf(ChatKind.BASIC_GROUP),empty.confirm(ChatKind.BASIC_GROUP,true).kinds)
        assertEquals(setOf(ChatKind.SUPERGROUP),empty.confirm(ChatKind.SUPERGROUP,false).kinds)
        for(k in listOf(ChatKind.CHANNEL,ChatKind.SECRET,ChatKind.UNKNOWN)) assertFalse(empty.confirm(k,true).unlocked)
    }
    @Test fun invalidStoredEvidenceFailsClosed() {
        for(i in listOf(-1,16,127,255)) assertFalse(SafetyProof.fromMask(i).unlocked)
    }
}
