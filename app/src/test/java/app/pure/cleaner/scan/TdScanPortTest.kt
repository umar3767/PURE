package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import org.drinkless.tdlib.TdApi
import org.junit.Assert.*
import org.junit.Test

/** Exercise the actual TDLib adapter with generated API types, without a live account or native client. */
class TdScanPortTest {
    private val privateChat=ChatRef(10,"private",ChatKind.PRIVATE)
    private val bad="идиот"
    private fun chat(id:Long=10,local:Boolean=true,channel:Boolean=false,kind:ChatKind=ChatKind.PRIVATE)=TdApi.Chat().apply {
        this.id=id
        title="synthetic"
        type=if(channel) TdApi.ChatTypeSupergroup(42,true) else when(kind) {
            ChatKind.BASIC_GROUP -> TdApi.ChatTypeBasicGroup(42)
            ChatKind.SUPERGROUP -> TdApi.ChatTypeSupergroup(42,false)
            else -> TdApi.ChatTypePrivate(42)
        }
        canBeDeletedOnlyForSelf=local
    }
    private fun message(text:String=bad,edited:Int=0)=TdApi.Message().apply {
        chatId=10
        id=101
        date=800
        editDate=edited
        content=TdApi.MessageText().apply { this.text=TdApi.FormattedText(text,emptyArray()) }
    }
    private fun props(all:Boolean)=TdApi.MessageProperties().apply { canBeDeletedOnlyForSelf=true;canBeDeletedForAllUsers=all }
    private fun candidate()=ScanMessage(101,800,0,bad)
    @Test fun cacheAndPreviewNeverQueryMessageRightsOrMutate() {
        val calls=mutableListOf<String>()
        val stop=StopToken()
        val port=TdScanPort({ q,m ->
            assertFalse(m)
            calls.add(q.javaClass.simpleName)
            when(q) {
                is TdApi.LoadChats -> TdApi.Error(404,"synthetic end")
                is TdApi.GetChats -> TdApi.Chats().apply { chatIds=longArrayOf(10,20); totalCount=2 }
                else -> error("Unexpected query "+q.javaClass.simpleName)
            }
        },stop) { id -> chat(id,channel=id==20L) }
        assertEquals(listOf(10L),port.chats().map{it.id})
        val before=calls.size
        assertEquals(Removal.WOULD_DELETE,port.remove(privateChat,candidate(),Action.PREVIEW,stop))
        assertEquals(Removal.WOULD_DELETE,port.remove(privateChat,candidate(),Action.PREVIEW_PRIVATE,stop))
        assertEquals(before,calls.size)
        assertEquals(listOf("LoadChats","GetChats","LoadChats","GetChats"),calls)
        try {
            port.history(ChatRef(20,"channel",ChatKind.CHANNEL),0,100)
            fail("Channel history must be rejected")
        } catch(e:ScanFailure) { assertEquals("CHANNEL_EXCLUDED",e.code) }
        assertEquals(before,calls.size)
    }
    @Test fun actualDeleteRequiresFreshChatMessageAndPermission() {
        val stop=StopToken()
        val calls=mutableListOf<String>()
        val port=TdScanPort({q,m ->
            calls.add(q.javaClass.simpleName)
            assertEquals(q is TdApi.DeleteMessages,m)
            when(q) {
                is TdApi.GetChat -> chat()
                is TdApi.GetMessage -> message()
                is TdApi.GetMessageProperties -> props(true)
                is TdApi.DeleteMessages -> {
                    assertTrue(q.revoke)
                    assertEquals(10L,q.chatId)
                    assertArrayEquals(longArrayOf(101L),q.messageIds)
                    TdApi.Ok()
                }
                else -> error("Unexpected query")
            }
        },stop)
        port.authorizeCleanup(setOf(ChatKind.PRIVATE))
        assertEquals(Removal.DELETED,port.remove(privateChat,candidate(),Action.CLEAN_ALL,stop))
        assertEquals(listOf("GetChat","GetMessage","GetMessageProperties","DeleteMessages"),calls)
    }
    @Test fun unsafeOrChangedMessagesNeverReachMutation() {
        for(case in 1..6) {
            val stop=StopToken()
            val port=TdScanPort({q,m ->
                assertFalse(m)
                when(q) {
                    is TdApi.GetChat -> chat(local=case!=0,channel=case==1)
                    is TdApi.GetMessage -> when(case) {
                        2 -> message("привет")
                        3 -> message(edited=1)
                        4 -> TdApi.Error(404,"synthetic missing")
                        else -> message()
                    }
                    is TdApi.GetMessageProperties -> if(case==5) props(false) else TdApi.Error(403,"synthetic denied")
                    else -> error("Mutation reached")
                }
            },stop)
            port.authorizeCleanup(setOf(ChatKind.PRIVATE))
            assertTrue(port.remove(privateChat,candidate(),Action.CLEAN_ALL,stop) in setOf(Removal.FORBIDDEN,Removal.CHANGED))
        }
    }
    @Test fun groupsUseRevokeOnlyAfterPerTypeProofAndMessagePermission() {
        for(kind in listOf(ChatKind.BASIC_GROUP,ChatKind.SUPERGROUP)) {
            val stop=StopToken()
            var calls=0
            val port=TdScanPort({q,m ->
                calls++
                when(q) {
                    is TdApi.GetChat -> chat(kind=kind,local=false)
                    is TdApi.GetMessage -> message()
                    is TdApi.GetMessageProperties -> props(true)
                    is TdApi.DeleteMessages -> { assertTrue(m);assertTrue(q.revoke);TdApi.Ok() }
                    else -> error("Unexpected")
                }
            },stop)
            val ref=ChatRef(10,"group",kind)
            assertEquals(Removal.FORBIDDEN,port.remove(ref,candidate(),Action.CLEAN_ALL,stop))
            assertEquals(0,calls)
            port.authorizeCleanup(setOf(kind))
            assertEquals(Removal.DELETED,port.remove(ref,candidate(),Action.CLEAN_ALL,stop))
            assertEquals(4,calls)
            assertEquals(Removal.FORBIDDEN,port.remove(ChatRef(10,"channel",ChatKind.CHANNEL),candidate(),Action.CLEAN_ALL,stop))
            assertEquals(4,calls)
        }
    }
    @Test fun deletionFailureIsNotRetriedOrCounted() {
        val stop=StopToken()
        var mutations=0
        val port=TdScanPort({q,_ ->
            when(q) {
                is TdApi.GetChat -> chat()
                is TdApi.GetMessage -> message()
                is TdApi.GetMessageProperties -> props(true)
                is TdApi.DeleteMessages -> { mutations++; TdApi.Error(500,"synthetic failure") }
                else -> error("Unexpected")
            }
        },stop)
        try {
            port.authorizeCleanup(setOf(ChatKind.PRIVATE))
            port.remove(privateChat,candidate(),Action.CLEAN_ALL,stop)
            fail("Unconfirmed deletion")
        } catch(e:ScanFailure) { assertEquals("DELETE_UNCONFIRMED",e.code) }
        assertEquals(1,mutations)
    }
    @Test fun historyErrorsDistinguishAccessAndRateLimits() {
        for(code in listOf(400,403,404,429,500)) {
            val stop=StopToken()
            val port=TdScanPort({_,m -> assertFalse(m); TdApi.Error(code,"synthetic") },stop)
            try {
                port.history(privateChat,0,100)
                fail("Error must not become empty history")
            } catch(e:ChatUnavailable) { assertTrue(code in listOf(400,403,404)) }
            catch(e:ScanFailure) { assertTrue(code in listOf(429,500)); assertEquals("HISTORY_TD_"+code,e.code) }
        }
    }
    @Test fun historyTimeoutRetriesSameAnchorWithSmallerPage() {
        val stop=StopToken()
        val limits=mutableListOf<Int>()
        val retries=mutableListOf<String>()
        val port=TdScanPort({q,m ->
            assertFalse(m)
            val h=q as TdApi.GetChatHistory
            assertEquals(10L,h.chatId)
            assertEquals(101L,h.fromMessageId)
            assertFalse(h.onlyLocal)
            limits.add(h.limit)
            if(limits.size==1) throw ScanFailure("GetChatHistory_TIMEOUT")
            TdApi.Messages().apply { messages=arrayOf(message());totalCount=1 }
        },stop)
        port.onHistoryRetry { retries.add(it) }
        assertEquals(101L,port.history(privateChat,101,100).single().id)
        assertEquals(listOf(100,32),limits)
        assertEquals(listOf("GetChatHistory_TIMEOUT"),retries)
    }
    @Test fun twoHistoryTimeoutsAreAnUnavailableChatNotEndOfHistory() {
        var calls=0
        val port=TdScanPort({_,mutation ->
            assertFalse(mutation);calls++
            throw ScanFailure("GetChatHistory_TIMEOUT")
        },StopToken())
        try { port.history(privateChat,0,100);fail("Timeout must not become empty history") }
        catch(e:ChatUnavailable) { assertEquals("GetChatHistory_TIMEOUT",e.code) }
        assertEquals(2,calls)
    }
    @Test fun stopDuringHistoryRetryPreventsSecondRequest() {
        val stop=StopToken()
        var calls=0
        val port=TdScanPort({_,_ ->
            calls++;throw ScanFailure("GetChatHistory_TIMEOUT")
        },stop)
        port.onHistoryRetry { stop.cancel() }
        try { port.history(privateChat,0,100);fail("Stop must be respected") }
        catch(_:ScanStopped) {}
        assertEquals(1,calls)
    }
    @Test fun nonHistoryTimeoutIsNotSwallowed() {
        val port=TdScanPort({_,_ -> throw ScanFailure("SESSION") },StopToken())
        try { port.history(privateChat,0,100);fail("Session failure must propagate") }
        catch(e:ScanFailure) { assertEquals("SESSION",e.code) }
    }
    @Test fun cancellationBeforeMutationStopsDeletion() {
        val stop=StopToken()
        val port=TdScanPort({q,m ->
            assertFalse(m)
            when(q) {
                is TdApi.GetChat -> chat()
                is TdApi.GetMessage -> message()
                is TdApi.GetMessageProperties -> { stop.cancel(); props(true) }
                else -> error("Mutation reached")
            }
        },stop)
        try {
            port.authorizeCleanup(setOf(ChatKind.PRIVATE))
            port.remove(privateChat,candidate(),Action.CLEAN_ALL,stop)
            fail("Stop not respected")
        } catch(_:ScanStopped) {}
    }
    @Test fun candidateDeletionChecksFingerprintVersionAndNeverReadsHistory() {
        for(case in 0..5) {
            val stop=StopToken();var mutations=0;var intents=0
            val port=TdScanPort({q,m ->
                assertFalse(q is TdApi.GetChatHistory)
                when(q) {
                    is TdApi.GetMe -> TdApi.User().apply {id=1}
                    is TdApi.GetChat -> chat(channel=case==3)
                    is TdApi.GetMessage -> message(edited=if(case==2) 7 else 0)
                    is TdApi.GetMessageProperties -> props(case!=4)
                    is TdApi.DeleteMessages -> {
                        assertTrue(m);assertEquals(1,intents);mutations++;assertTrue(q.revoke)
                        if(case==5) TdApi.Error(403,"synthetic refusal") else TdApi.Ok()
                    }
                    else -> error("Unexpected request")
                }
            },stop)
            port.authorizeCleanup(setOf(ChatKind.PRIVATE))
            val c=Candidate(1,10,101,ChatKind.PRIVATE,800,0,if(case==1) "different" else "protected","run")
            val r=port.deleteCandidate(c,{"protected"}) {intents++}
            assertEquals(if(case==0) Removal.DELETED else if(case in listOf(1,2)) Removal.CHANGED else Removal.FORBIDDEN,r)
            assertEquals(if(case in listOf(0,5)) 1 else 0,mutations)
        }
    }


    @Test fun explicit429IsNotPermissionSkipAndNeverRetried() {
        val stop=StopToken();var mutations=0
        val port=TdScanPort({q,m ->
            when(q) {
                is TdApi.GetChat -> chat()
                is TdApi.GetMessage -> message()
                is TdApi.GetMessageProperties -> props(true)
                is TdApi.DeleteMessages -> { assertTrue(m);mutations++;TdApi.Error(429,"synthetic rate limit") }
                else -> error("Unexpected request")
            }
        },stop)
        port.authorizeCleanup(setOf(ChatKind.PRIVATE))
        try {
            port.remove(privateChat,candidate(),Action.CLEAN_ALL,stop)
            fail("Rate limit must stop the operation")
        } catch(_:DeleteRateLimited) {}
        assertEquals(1,mutations)
    }
}
