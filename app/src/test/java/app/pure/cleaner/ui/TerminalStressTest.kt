package app.pure.cleaner.ui
import app.pure.cleaner.scan.Counts
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
class TerminalStressTest {
    @Test fun projectionRemainsFiniteAndFitsViewportAcrossLongSessions() {
        val times=(0..10000).map { it*0.17 }+listOf(86400.0,604800.0,31536000.0)
        for(t in times) {
            val p=CoreGeometry.project(t)
            assertEquals(8,p.size)
            for(v in p) {
                assertTrue(v.all { it.isFinite() })
                assertTrue(abs(v[2])<=sqrt(3.0)+1e-9)
                assertTrue(abs(v[0])*0.235<0.5)
                assertTrue(abs(v[1])*0.235<0.5)
            }
        }
        for(i in 0..7) assertEquals(3,CoreGeometry.edges.count { it.first==i || it.second==i })
    }
    @Test fun elapsedTimeHandlesLongSessionsAndNegativeInput() {
        assertEquals("00:00",TerminalPresentation.elapsed(-1))
        assertEquals("00:00",TerminalPresentation.elapsed(999))
        assertEquals("00:59",TerminalPresentation.elapsed(59999))
        assertEquals("01:00",TerminalPresentation.elapsed(60000))
        assertEquals("1440:00",TerminalPresentation.elapsed(86400000))
    }
    @Test fun eventDeltasNeverInventActivityOrNegativeValues() {
        val random=kotlin.random.Random(91)
        repeat(10000) {
            val old=Counts(visited=random.nextLong(0,100000),matched=random.nextLong(0,10000),deleted=random.nextLong(0,10000),skipped=random.nextLong(0,10000))
            val n=random.nextLong(0,100)
            val next=old.copy(visited=old.visited+n,matched=old.matched+n,deleted=old.deleted+n,skipped=old.skipped+n)
            val result=TerminalPresentation.deltas(old,next)
            if(n==0L) assertTrue(result.isEmpty()) else {
                assertEquals(listOf("[ MATCH ] +"+n,"[ DELETE ] +"+n,"[ SKIP ] +"+n,"[ READ ] "+next.visited),result)
            }
            assertTrue(TerminalPresentation.deltas(next,old).isEmpty())
        }
    }
}
