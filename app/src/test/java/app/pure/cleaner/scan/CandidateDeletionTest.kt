package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind
import org.junit.Assert.*
import org.junit.Test

class CandidateDeletionTest {
    private val candidate=Candidate(1,2,3,ChatKind.PRIVATE,10,0,"hmac","run")
    private class Store(var rows:MutableList<Candidate>):CandidateStore {
        var fail=false
        override fun candidates(account:Long)=rows.filter {it.account==account && it.status=="PENDING"}
        override fun update(candidate:Candidate) {
            if(fail) throw IllegalStateException()
            rows.removeAll {it.chat==candidate.chat && it.message==candidate.message};rows.add(candidate)
        }
    }
    @Test fun noConsentNoMutation() {
        val store=Store(mutableListOf(candidate));var calls=0
        val port=object:CandidatePort {
            override fun account()=1L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal {calls++;return Removal.DELETED}
        }
        assertEquals("CONSENT_REQUIRED",CandidateDeletion(port,store).run(null,StopToken()).code)
        assertEquals(0,calls)
    }
    @Test fun intentDurableBeforeSendAndOnlyAcknowledgedSuccess() {
        val store=Store(mutableListOf(candidate));var calls=0
        val port=object:CandidatePort {
            override fun account()=1L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal {
                assertEquals("PENDING",store.rows.single().status)
                beforeSend();assertEquals("IN_FLIGHT",store.rows.single().status);calls++;return Removal.DELETED
            }
        }
        val r=CandidateDeletion(port,store).run(DeleteConsent(1,listOf(candidate)),StopToken())
        assertEquals(1L,r.deleted);assertEquals(1,calls);assertEquals("DELETED",store.rows.single().status)
        assertEquals("CONSENT_CHANGED",CandidateDeletion(port,store).run(DeleteConsent(1,listOf(candidate)),StopToken()).code)
        assertEquals(1,calls)
    }
    @Test fun timeoutNeverRetriedAndNeverCountedSuccessful() {
        val store=Store(mutableListOf(candidate));var calls=0
        val port=object:CandidatePort {
            override fun account()=1L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal {beforeSend();calls++;throw ScanFailure("DELETE_UNCONFIRMED")}
        }
        val deletion=CandidateDeletion(port,store);val consent=DeleteConsent(1,listOf(candidate))
        val r=deletion.run(consent,StopToken());assertEquals(1L,r.unconfirmed);assertEquals(0L,r.deleted)
        assertEquals("UNCONFIRMED",store.rows.single().status)
        deletion.run(consent,StopToken());assertEquals(1,calls)
    }
    @Test fun accountAndSnapshotIsolation() {
        val store=Store(mutableListOf(candidate));var calls=0
        val port=object:CandidatePort {
            override fun account()=9L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal {calls++;return Removal.DELETED}
        }
        assertEquals("ACCOUNT_CHANGED",CandidateDeletion(port,store).run(DeleteConsent(1,listOf(candidate)),StopToken()).code)
        assertEquals("CONSENT_CHANGED",CandidateDeletion(port,store).run(DeleteConsent(1,listOf(candidate.copy(edited=20))),StopToken()).code)
        assertEquals(0,calls)
    }
    @Test fun writeFailureStopsBeforeMutation() {
        val store=Store(mutableListOf(candidate)).apply {fail=true};var calls=0
        val port=object:CandidatePort {
            override fun account()=1L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal {beforeSend();calls++;return Removal.DELETED}
        }
        val r=CandidateDeletion(port,store).run(DeleteConsent(1,listOf(candidate)),StopToken())
        assertEquals(Outcome.FAILED,r.outcome);assertEquals(0,calls)
    }
    @Test fun stopDuringRequestAcknowledgesOnlyFirst() {
        val second=candidate.copy(message=4);val store=Store(mutableListOf(candidate,second));val stop=StopToken();var calls=0
        val port=object:CandidatePort {
            override fun account()=1L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal {beforeSend();calls++;stop.cancel();return Removal.DELETED}
        }
        val r=CandidateDeletion(port,store).run(DeleteConsent(1,listOf(candidate,second)),stop)
        assertEquals(Outcome.STOPPED,r.outcome);assertEquals(1L,r.deleted);assertEquals(1,calls)
    }
    @Test fun changedAndForbiddenSkipWithoutIntent() {
        for(removal in listOf(Removal.CHANGED,Removal.FORBIDDEN)) {
            val store=Store(mutableListOf(candidate))
            val port=object:CandidatePort {
                override fun account()=1L
                override fun delete(candidate:Candidate,beforeSend:()->Unit)=removal
            }
            val r=CandidateDeletion(port,store).run(DeleteConsent(1,listOf(candidate)),StopToken())
            assertEquals(1L,r.skipped);assertEquals(0L,r.deleted)
        }
    }

    @Test fun skipReasonsAreExactAndSeparateFromAcknowledgedDeletes() {
        val rows=(1L..20L).map { candidate.copy(message=it) }
        val store=Store(rows.toMutableList())
        val port=object:CandidatePort {
            override fun account()=1L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal =
                when {
                    candidate.message<=5 -> {beforeSend();Removal.DELETED}
                    candidate.message<=17 -> Removal.FORBIDDEN
                    else -> Removal.CHANGED
                }
        }
        val r=CandidateDeletion(port,store).run(DeleteConsent(1,rows),StopToken())
        assertEquals(Outcome.DONE,r.outcome)
        assertEquals(5L,r.deleted);assertEquals(15L,r.skipped)
        assertEquals(12L,r.forbidden);assertEquals(3L,r.changed)
        assertEquals(0L,r.unconfirmed)
    }
    @Test fun explicitRateLimitStopsAndKeepsPendingForNewConsent() {
        val rows=listOf(candidate,candidate.copy(message=4))
        val store=Store(rows.toMutableList());var calls=0
        val port=object:CandidatePort {
            override fun account()=1L
            override fun delete(candidate:Candidate,beforeSend:()->Unit):Removal {
                beforeSend();calls++;throw DeleteRateLimited()
            }
        }
        val r=CandidateDeletion(port,store).run(DeleteConsent(1,rows),StopToken())
        assertEquals("DELETE_RATE_LIMIT",r.code)
        assertEquals(Outcome.FAILED,r.outcome)
        assertEquals(0L,r.skipped);assertEquals(0L,r.deleted);assertEquals(0L,r.unconfirmed)
        assertEquals(1,calls)
        assertEquals(rows.toSet(),store.candidates(1).toSet())
    }
}
