package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import org.junit.Assert.*
import org.junit.Test

class ScanEngineTest {
    private class Memory: ScanStore {
        val states = mutableMapOf<Pair<Long,Action>,Saved>()
        override fun load(account: Long, action: Action) = states[account to action] ?: Saved()
        override fun save(account: Long, action: Action, state: Saved) { states[account to action] = state }
    }
    private class Fake: ScanPort {
        var account = 1L
        var now = 1000L
        var fail = false
        var inaccessible = setOf<Long>()
        var timedOut = setOf<Long>()
        var pageSize = 2
        var deny = false
        var changed = false
        var list = listOf(ChatRef(1,"test",ChatKind.PRIVATE),ChatRef(2,"channel",ChatKind.CHANNEL))
        val data = mutableMapOf<Long,MutableList<ScanMessage>>()
        val historyCalls = mutableListOf<Long>()
        val removals = mutableListOf<Pair<Long,Long>>()
        val checked = mutableListOf<Pair<Long,Long>>()
        override fun accountId() = account
        override fun serverTime() = now
        override fun chats() = list
        override fun history(chat: ChatRef, anchor: Long, limit: Int): List<ScanMessage> {
            historyCalls.add(chat.id)
            check(chat.kind != ChatKind.CHANNEL) { "Channel history must never be requested" }
            if(fail) throw ScanFailure("OFFLINE")
            if(chat.id in inaccessible) throw ChatUnavailable("HISTORY_TD_403")
            if(chat.id in timedOut) throw ChatUnavailable("GetChatHistory_TIMEOUT")
            return data[chat.id].orEmpty().filter { anchor == 0L || it.id <= anchor }.sortedByDescending { it.id }.take(pageSize)
        }
        override fun remove(chat: ChatRef, message: ScanMessage, action: Action, stop: StopToken): Removal {
            stop.check()
            checked.add(chat.id to message.id)
            if(deny) return Removal.FORBIDDEN
            if(changed) return Removal.CHANGED
            if(action != Action.CLEAN_ALL) return Removal.WOULD_DELETE
            removals.add(chat.id to message.id)
            data[chat.id]?.removeAll { it.id == message.id }
            return Removal.DELETED
        }
        fun seed() {
            data[1] = (1L..9L).map { ScanMessage(it,800,0,if(it%2==0L) "bad" else "ok") }.toMutableList()
            data[2] = mutableListOf(ScanMessage(1,800,0,"bad"))
        }
    }
    private fun engine(f: Fake, s: Memory) = ScanEngine(f,s) { it == "bad" }
    @Test fun fullPaginationShortPagesAnchorDeletionAndForbiddenChat() {
        val f=Fake().apply { seed() }; val s=Memory()
        val r=engine(f,s).run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken())
        assertEquals(Outcome.DONE,r.outcome); assertEquals(9L,r.counts.visited)
        assertEquals(4L,r.counts.deleted); assertEquals(0L,r.counts.skipped)
        assertEquals(setOf(2L,4L,6L,8L),f.removals.map{it.second}.toSet())
        assertEquals(1000L,s.load(1,Action.CLEAN_ALL).success!!.time)
    }
    @Test fun quickRequiresFullAndPreviewIsolated() {
        val f=Fake().apply { seed() }; val s=Memory()
        assertEquals("FULL_REQUIRED",engine(f,s).run(ScanMode.QUICK,Action.CLEAN_ALL,false,StopToken()).code)
        val r=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(4L,r.counts.wouldDelete); assertTrue(f.removals.isEmpty())
        assertNull(s.load(1,Action.CLEAN_ALL).success)
        f.account=2
        assertEquals("FULL_REQUIRED",engine(f,s).run(ScanMode.QUICK,Action.PREVIEW,false,StopToken()).code)
    }
    @Test fun quickIncludesOldEditsNewMessagesAndNewChats() {
        val f=Fake().apply { seed() }; val s=Memory()
        engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        f.checked.clear(); f.now=2000
        f.data[1]!!.add(ScanMessage(10,1200,0,"bad"))
        f.data[1]!!.removeAll { it.id==1L }; f.data[1]!!.add(ScanMessage(1,800,1100,"bad"))
        f.list=f.list+ChatRef(3,"archive",ChatKind.PRIVATE)
        f.data[3]=mutableListOf(ScanMessage(1,100,0,"bad"))
        val r=engine(f,s).run(ScanMode.QUICK,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.DONE,r.outcome)
        assertEquals(setOf(1L to 10L,1L to 1L,3L to 1L),f.checked.toSet())
        assertEquals(3L,r.counts.checked)
    }
    @Test fun cancelAndFailurePreserveWatermarkAndResume() {
        val f=Fake().apply { seed() }; val s=Memory()
        engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        f.now=2000
        val stop=StopToken()
        val r=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,stop) { if(it.operation=="PAGE") stop.cancel() }
        assertEquals(Outcome.STOPPED,r.outcome); assertEquals(1000L,s.load(1,Action.PREVIEW).success!!.time)
        assertNotNull(s.load(1,Action.PREVIEW).pending)
        f.fail=true
        assertEquals(Outcome.FAILED,engine(f,s).run(ScanMode.FULL,Action.PREVIEW,true,StopToken()).outcome)
        assertEquals(1000L,s.load(1,Action.PREVIEW).success!!.time)
        f.fail=false
        assertEquals(Outcome.DONE,engine(f,s).run(ScanMode.FULL,Action.PREVIEW,true,StopToken()).outcome)
        assertNull(s.load(1,Action.PREVIEW).pending)
    }
    @Test fun duplicateChatsAndDeniedOrChangedDoNotCountAsDeleted() {
        val f=Fake().apply { seed(); deny=true; list=list+list }; val s=Memory()
        val r=engine(f,s).run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken())
        assertEquals(1,r.counts.chats); assertEquals(0L,r.counts.deleted); assertEquals(4L,r.counts.skipped)
        f.deny=false; f.changed=true
        assertEquals(0L,engine(f,s).run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken()).counts.deleted)
    }
    @Test fun allUnsupportedKindsFailClosed() {
        val f=Fake(); val s=Memory()
        f.list=ChatKind.entries.filter{it !in app.pure.cleaner.DeletePolicy.supportedKinds}.mapIndexed { i,k -> ChatRef(i+1L,"",k) }
        f.list.forEach { f.data[it.id]=mutableListOf(ScanMessage(1,1,0,"bad")) }
        val r=engine(f,s).run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken())
        assertEquals(0L,r.counts.skipped); assertTrue(f.checked.isEmpty()); assertTrue(f.historyCalls.isEmpty())
    }
    @Test fun channelsNeverFetchHistoryInFullQuickOrResume() {
        for (action in Action.entries) {
            val f=Fake().apply { seed() }; val s=Memory()
            f.list += listOf(ChatRef(4,"archive channel",ChatKind.CHANNEL),
                ChatRef(5,"discussion group",ChatKind.SUPERGROUP))
            f.data[4]=mutableListOf(ScanMessage(1,900,0,"bad"))
            f.data[5]=mutableListOf(ScanMessage(1,900,0,"ok"))
            val events=mutableListOf<ScanEvent>()
            val full=engine(f,s).run(ScanMode.FULL,action,false,StopToken()) { events.add(it) }
            assertEquals(Outcome.DONE,full.outcome)
            assertEquals(if(action==Action.PREVIEW_PRIVATE) setOf(1L) else setOf(1L,5L),f.historyCalls.toSet())
            assertEquals(if(action==Action.PREVIEW_PRIVATE) setOf(1L) else setOf(1L,5L),s.load(1,action).success!!.chats)
            assertTrue(events.none { it.title=="channel" || it.title=="archive channel" })
            f.now=2000
            f.historyCalls.clear()
            val stop=StopToken()
            val interrupted=engine(f,s).run(ScanMode.QUICK,action,false,stop) {
                if(it.operation=="CHAT_DONE") stop.cancel()
            }
            assertEquals(Outcome.STOPPED,interrupted.outcome)
            val resumed=engine(f,s).run(ScanMode.QUICK,action,true,StopToken())
            assertEquals(Outcome.DONE,resumed.outcome)
            assertEquals(if(action==Action.PREVIEW_PRIVATE) setOf(1L) else setOf(1L,5L),f.historyCalls.toSet())
            assertTrue(f.removals.none { it.first==2L || it.first==4L })
        }
    }
    @Test fun channelOnlyAccountCompletesWithoutHistory() {
        val f=Fake().apply { list=list.filter { it.kind==ChatKind.CHANNEL } }; val s=Memory()
        val r=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.DONE,r.outcome)
        assertEquals(Counts(),r.counts)
        assertTrue(f.historyCalls.isEmpty())
        assertTrue(s.load(1,Action.PREVIEW).success!!.chats.isEmpty())
    }
    @Test fun historyTimeoutDoesNotAbortOtherChatsAndCanResume() {
        val f=Fake().apply {
            seed(); list=list+ChatRef(3,"later",ChatKind.PRIVATE)
            data[3]=mutableListOf(ScanMessage(1,900,0,"bad"))
            timedOut=setOf(1L)
        }
        val s=Memory()
        val r=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals("PARTIAL_GetChatHistory_TIMEOUT",r.code)
        assertEquals(1,r.counts.errors)
        assertEquals(1L,r.counts.wouldDelete)
        assertNull(s.load(1,Action.PREVIEW).success)
        assertEquals(setOf(3L),s.load(1,Action.PREVIEW).pending!!.finishedChats)
        f.timedOut=emptySet()
        assertEquals(Outcome.DONE,engine(f,s).run(ScanMode.FULL,Action.PREVIEW,true,StopToken()).outcome)
    }
    @Test fun consecutiveTimeoutsStopNetworkStallWithoutSuccess() {
        val f=Fake().apply {
            list=(1L..5L).map { ChatRef(it,"synthetic",ChatKind.PRIVATE) }
            timedOut=setOf(1L,2L,3L,4L)
        }
        val s=Memory()
        val r=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals("HISTORY_NETWORK_STALLED",r.code)
        assertEquals(3,r.counts.errors)
        assertEquals(listOf(1L,2L,3L),f.historyCalls)
        assertNull(s.load(1,Action.PREVIEW).success)
        assertNotNull(s.load(1,Action.PREVIEW).pending)
    }
    @Test fun inaccessibleChatDoesNotAbortOthersOrAdvanceWatermark() {
        val f=Fake().apply { seed(); list=list+ChatRef(3,"later",ChatKind.PRIVATE)
            data[3]=mutableListOf(ScanMessage(1,900,0,"bad")); inaccessible=setOf(1L) }
        val s=Memory()
        val result=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.FAILED,result.outcome)
        assertEquals("PARTIAL_HISTORY_TD_403",result.code)
        assertEquals(1,result.counts.errors)
        assertEquals(1L,result.counts.wouldDelete)
        assertNull(s.load(1,Action.PREVIEW).success)
        assertEquals(setOf(3L),s.load(1,Action.PREVIEW).pending!!.finishedChats)
        f.inaccessible=emptySet()
        assertEquals(Outcome.DONE,engine(f,s).run(ScanMode.FULL,Action.PREVIEW,true,StopToken()).outcome)
    }
    @Test fun largeHistoryVisitsEveryMessageAndBoundsRequests() {
        val f=Fake().apply {
            pageSize=100
            data[1]=(1L..10000L).map { ScanMessage(it,800,0,if(it%10==0L) "bad" else "ok") }.toMutableList()
            data[2]=mutableListOf(ScanMessage(1,800,0,"bad"))
        }
        val s=Memory()
        val r=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.DONE,r.outcome)
        assertEquals(10000L,r.counts.visited)
        assertEquals(1000L,r.counts.matched)
        assertTrue(f.historyCalls.size<=105)
        assertTrue(f.removals.isEmpty())
    }
    @Test fun privatePreviewSkipsGroupsButCleanupIncludesVerifiedGroups() {
        val f=Fake().apply { seed();list=list+ChatRef(3,"group",ChatKind.SUPERGROUP)
            data[3]=mutableListOf(ScanMessage(1,800,0,"bad")) }
        val s=Memory()
        val privateResult=engine(f,s).run(ScanMode.FULL,Action.PREVIEW_PRIVATE,false,StopToken())
        assertEquals(Outcome.DONE,privateResult.outcome)
        assertEquals(setOf(1L),f.historyCalls.toSet())
        assertTrue(f.removals.isEmpty())
        assertNull(s.load(1,Action.PREVIEW).success)
        assertNull(s.load(1,Action.CLEAN_ALL).success)
        assertEquals("FULL_REQUIRED",engine(f,s).run(ScanMode.QUICK,Action.PREVIEW,false,StopToken()).code)
        f.historyCalls.clear()
        val clean=engine(f,s).run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken())
        assertEquals(Outcome.DONE,clean.outcome)
        assertEquals(setOf(1L,3L),f.historyCalls.toSet())
        assertTrue(f.removals.contains(3L to 1L))
        f.historyCalls.clear()
        val all=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.DONE,all.outcome)
        assertEquals(setOf(1L,3L),f.historyCalls.toSet())
        assertEquals(0L,all.counts.skipped)
    }
    @Test fun cleanupOnlyVisitsExplicitlyAuthorizedTypes() {
        val f=Fake().apply { seed();list=list+ChatRef(3,"group",ChatKind.SUPERGROUP)
            data[3]=mutableListOf(ScanMessage(1,800,0,"bad")) }
        val s=Memory()
        val denied=ScanEngine(f,s,emptySet()) { it=="bad" }.run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken())
        assertEquals("CLEAN_SCOPE_REQUIRED",denied.code)
        assertTrue(f.historyCalls.isEmpty())
        val allowed=ScanEngine(f,s,setOf(ChatKind.SUPERGROUP)) { it=="bad" }.run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken())
        assertEquals(Outcome.DONE,allowed.outcome)
        assertEquals(setOf(3L),f.historyCalls.toSet())
        assertEquals(listOf(3L to 1L),f.removals)
    }
    @Test fun randomHistoriesNeverDuplicateOrLoseMessages() {
        val random=kotlin.random.Random(812)
        repeat(40) {
            val n=random.nextInt(1,550)
            val f=Fake().apply {
                pageSize=random.nextInt(2,101)
                data[1]=(1L..n.toLong()).map { ScanMessage(it,800,0,if(it%7==0L) "bad" else "ok") }.toMutableList()
            }
            val result=engine(f,Memory()).run(ScanMode.FULL,Action.CLEAN_ALL,false,StopToken())
            assertEquals(Outcome.DONE,result.outcome)
            assertEquals(n.toLong(),result.counts.visited)
            assertEquals(n/7L,result.counts.deleted)
            assertEquals(f.removals.size,f.removals.distinct().size)
        }
    }
    @Test fun noPendingCannotSilentlyRestart() {
        assertEquals("NO_PENDING",engine(Fake(),Memory()).run(ScanMode.FULL,Action.PREVIEW,true,StopToken()).code)
    }
    @Test fun overlappingTimestampAndCompletedChatResume() {
        val f=Fake().apply { seed() }; val s=Memory()
        val stop=StopToken()
        engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,stop) { if(it.operation=="CHAT_DONE") stop.cancel() }
        f.data[1]!!.add(ScanMessage(11,998,0,"bad")); f.now=1100
        f.checked.clear()
        val r=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,true,StopToken())
        assertEquals(Outcome.DONE,r.outcome)
        assertEquals(listOf(1L to 11L),f.checked)
        assertEquals(1000L,s.load(1,Action.PREVIEW).success!!.time)
    }

    @Test fun quickEntryDoesNotInventFullSuccess() {
        assertEquals(QuickEntry.FIRST_FULL,Saved().quickEntry())
        val pending=Pending(ScanMode.FULL,1000,setOf(1L),Counts())
        assertEquals(QuickEntry.RECOVER_FULL,Saved(pending=pending).quickEntry())
        assertEquals(QuickEntry.FIRST_FULL,Saved(pending=pending.copy(mode=ScanMode.QUICK)).quickEntry())
        assertEquals(QuickEntry.QUICK,Saved(Checkpoint(900,setOf(1L)),pending).quickEntry())
    }
    @Test fun firstPartialFullCanRecoverWithoutDiscardingKnownChatsOrSkippingUnknownHistory() {
        val f=Fake().apply {
            seed()
            list=list+ChatRef(3,"later",ChatKind.PRIVATE)
            data[3]=mutableListOf(ScanMessage(1,100,0,"bad"))
            inaccessible=setOf(3L)
        }
        val s=Memory()
        val partial=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.FAILED,partial.outcome)
        assertEquals(QuickEntry.RECOVER_FULL,s.load(1,Action.PREVIEW).quickEntry())
        assertNull(s.load(1,Action.PREVIEW).success)
        assertEquals(setOf(1L),s.load(1,Action.PREVIEW).pending!!.finishedChats)
        assertEquals("FULL_REQUIRED",engine(f,s).run(ScanMode.QUICK,Action.PREVIEW,false,StopToken()).code)
        f.inaccessible=emptySet()
        f.now=2000
        f.data[1]!!.add(ScanMessage(10,1100,0,"bad"))
        f.checked.clear()
        val recovered=engine(f,s).run(ScanMode.FULL,Action.PREVIEW,true,StopToken())
        assertEquals(Outcome.DONE,recovered.outcome)
        assertEquals(setOf(1L to 10L,3L to 1L),f.checked.toSet())
        assertEquals(QuickEntry.QUICK,s.load(1,Action.PREVIEW).quickEntry())
        assertEquals(1000L,s.load(1,Action.PREVIEW).success!!.time)
        assertNull(s.load(1,Action.PREVIEW).pending)
    }
}
