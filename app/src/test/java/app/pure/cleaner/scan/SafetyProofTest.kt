package app.pure.cleaner.scan
import org.junit.Assert.*
import org.junit.Test
class SafetyProofTest {
    @Test fun bothDirectionsAreRequired() {
        val empty=SafetyProof.fromMask(0)
        assertFalse(empty.unlocked)
        assertFalse(empty.confirm(false).confirm(false).unlocked)
        assertFalse(empty.confirm(true).confirm(true).unlocked)
        assertTrue(empty.confirm(false).confirm(true).unlocked)
        assertTrue(empty.confirm(true).confirm(false).unlocked)
    }
    @Test fun invalidStoredEvidenceFailsClosed() {
        for(i in listOf(-1,4,127,255)) assertFalse(SafetyProof.fromMask(i).unlocked)
    }
}
