package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import org.junit.Assert.*
import org.junit.Test

class DiscoveryV2Test {
    @Test fun hundredThousandMessagesNoLossAndBoundedRequests() {
        var calls=0;var saved=Saved();var matches=0;var includeExcluded=false
        val port=object:ScanPort {
            override fun accountId()=1L
            override fun serverTime()=1000L
            override fun chats()=listOf(ChatRef(1,"",ChatKind.PRIVATE)) + if(includeExcluded) listOf(ChatRef(2,"",ChatKind.SECRET),ChatRef(3,"",ChatKind.UNKNOWN),ChatRef(4,"",ChatKind.CHANNEL)) else emptyList()
            override fun history(chat:ChatRef,anchor:Long,limit:Int):List<ScanMessage> {
                assertEquals(1L,chat.id);calls++
                val top=if(anchor==0L) 100000L else anchor
                return (top downTo maxOf(1,top-limit+1)).map {ScanMessage(it,900,0,if(it%10==0L) "bad" else "ok")}
            }
            override fun remove(chat:ChatRef,message:ScanMessage,action:Action,stop:StopToken):Removal {
                assertEquals(Action.PREVIEW,action);matches++;return Removal.WOULD_DELETE
            }
        }
        val store=object:ScanStore {
            override fun load(account:Long,action:Action)=saved
            override fun save(account:Long,action:Action,state:Saved) {saved=state}
        }
        val baselineStart=System.nanoTime()
        val baseline=BaselineScanEngine(port,store,reject={it=="bad"}).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        val baselineMs=(System.nanoTime()-baselineStart)/1000000
        val baselineCalls=calls
        assertEquals(Outcome.DONE,baseline.outcome);assertEquals(100000L,baseline.counts.checked);assertEquals(10000,matches)
        saved=Saved();calls=0;matches=0;includeExcluded=true
        val start=System.nanoTime()
        val r=ScanEngine(port,store,reject={it=="bad"}).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.DONE,r.outcome);assertEquals(100000L,r.counts.checked);assertEquals(10000,matches)
        assertEquals(baseline.counts,r.counts)
        System.out.printf("BASELINE_100K elapsed_ms=%d requests=%d%n",baselineMs,baselineCalls)
        assertTrue(calls<=1020);assertNotNull(saved.success)
        System.out.printf("SYNTHETIC_100K elapsed_ms=%d requests=%d checked=%d%n",(System.nanoTime()-start)/1000000,calls,r.counts.checked)
    }
    @Test fun repeatedCursorIsNotFalseDone() {
        val port=object:ScanPort {
            override fun accountId()=1L
            override fun serverTime()=1000L
            override fun chats()=listOf(ChatRef(1,"",ChatKind.PRIVATE))
            override fun history(chat:ChatRef,anchor:Long,limit:Int)=listOf(ScanMessage(100,900,0,"ok"))
            override fun remove(chat:ChatRef,message:ScanMessage,action:Action,stop:StopToken)=Removal.WOULD_DELETE
        }
        var saved=Saved()
        val store=object:ScanStore {
            override fun load(account:Long,action:Action)=saved
            override fun save(account:Long,action:Action,state:Saved) {saved=state}
        }
        val r=ScanEngine(port,store).run(ScanMode.FULL,Action.PREVIEW,false,StopToken())
        assertEquals(Outcome.FAILED,r.outcome);assertEquals("HISTORY_NO_PROGRESS",r.code);assertNull(saved.success)
    }
}
