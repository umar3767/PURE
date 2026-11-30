package app.pure.cleaner.ui

import app.pure.cleaner.scan.*
import org.junit.Assert.*
import org.junit.Test

class TerminalPresentationTest {
    @Test fun actualCountersAreNotInferred() {
        val c=Counts(chats=2,visited=100,checked=41,matched=7,deleted=0,wouldDelete=3,skipped=4)
        assertEquals(listOf(2L,100L,41L,7L,3L,0L,4L,0L),TerminalPresentation.metrics(c).map{it.second})
        assertEquals(1L,TerminalPresentation.metrics(c,true).last().second)
    }
    @Test fun terminalStatesDiffer() {
        assertEquals(3,Outcome.entries.map{TerminalPresentation.outcome(it)}.toSet().size)
        assertEquals(2,ScanMode.entries.map{TerminalPresentation.mode(it)}.toSet().size)
        assertTrue(TerminalPresentation.outcome(Outcome.FAILED).contains("ERROR"))
    }
    @Test fun eventPresentationNeverIncludesMessageContent() {
        assertNotNull(TerminalPresentation.event("LIST"))
        assertNotNull(TerminalPresentation.event("CHAT"))
        assertNotNull(TerminalPresentation.event("CHAT_DONE"))
        assertNull(TerminalPresentation.event("PAGE"))
        assertNull(TerminalPresentation.event("arbitrary user text"))
    }
}
