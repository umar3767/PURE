package app.pure.cleaner.ui
import app.pure.cleaner.scan.Counts
import org.junit.Assert.*
import org.junit.Test
class CoreGeometryTest {
    @Test fun wireframeHasTwelveUniqueEdgesAndFiniteProjection() {
        assertEquals(12,CoreGeometry.edges.distinct().size)
        repeat(360) { i ->
            val p=CoreGeometry.project(i/10.0)
            assertEquals(8,p.size)
            assertTrue(p.all { v -> v.all { it.isFinite() } })
        }
    }
    @Test fun terminalReportsOnlyRealIncrements() {
        assertTrue(TerminalPresentation.deltas(Counts(),Counts()).isEmpty())
        assertEquals(listOf("[ MATCH ] +2","[ DELETE ] +1","[ SKIP ] +1","[ READ ] 10"),TerminalPresentation.deltas(Counts(),Counts(visited=10,matched=2,deleted=1,skipped=1)))
        assertEquals("02:05",TerminalPresentation.elapsed(125000))
    }
}
