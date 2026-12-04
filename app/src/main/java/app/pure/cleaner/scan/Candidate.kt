package app.pure.cleaner.scan

import app.pure.cleaner.ChatKind

/** No message text; consent is transient and covers exact encrypted-record versions. */
data class Candidate(val account: Long, val chat: Long, val message: Long, val kind: ChatKind,
    val date: Long, val edited: Long, val fingerprint: String, val run: String,
    val status: String = "PENDING", val code: String = "")
data class DeleteConsent(val account: Long, val candidates: List<Candidate>)
interface CandidateStore {
    fun candidates(account: Long): List<Candidate>
    fun update(candidate: Candidate)
}
interface CandidatePort {
    fun account(): Long
    fun delete(candidate: Candidate, beforeSend: () -> Unit): Removal
}
data class DeleteResult(val outcome: Outcome, val deleted: Long = 0, val skipped: Long = 0,
    val errors: Int = 0, val unconfirmed: Long = 0, val code: String? = null,
    val forbidden: Long = 0, val changed: Long = 0)

/** Explicit server rejection, not a timeout: retain candidate for fresh manual consent. */
class DeleteRateLimited : RuntimeException("DELETE_RATE_LIMIT")

/** No history interface and no retry of a mutation or uncertain intent. */
class CandidateDeletion(private val port: CandidatePort, private val store: CandidateStore) {
    fun run(consent: DeleteConsent?, stop: StopToken, event: (DeleteResult) -> Unit = {}): DeleteResult {
        var result = DeleteResult(Outcome.DONE)
        try {
            if (consent == null || consent.candidates.isEmpty()) throw ScanFailure("CONSENT_REQUIRED")
            if (consent.candidates.distinctBy { it.chat to it.message }.size != consent.candidates.size)
                throw ScanFailure("CONSENT_DUPLICATE")
            val current = store.candidates(consent.account).associateBy { it.chat to it.message }
            if (consent.candidates.any { it.account != consent.account || current[it.chat to it.message] != it || it.status != "PENDING" })
                throw ScanFailure("CONSENT_CHANGED")
            for (candidate in consent.candidates) {
                stop.check()
                if (port.account() != consent.account) throw ScanFailure("ACCOUNT_CHANGED")
                var sent = false
                try {
                    val removal = port.delete(candidate) {
                        stop.check()
                        store.update(candidate.copy(status = "IN_FLIGHT"))
                        sent = true
                    }
                    when (removal) {
                        Removal.DELETED -> {
                            check(sent)
                            store.update(candidate.copy(status = "DELETED", code = "OK"))
                            result = result.copy(deleted = result.deleted + 1)
                        }
                        Removal.CHANGED, Removal.FORBIDDEN -> {
                            store.update(candidate.copy(status = "SKIPPED", code = removal.name))
                            result = result.copy(skipped = result.skipped + 1,
                                forbidden = result.forbidden + if(removal == Removal.FORBIDDEN) 1 else 0,
                                changed = result.changed + if(removal == Removal.CHANGED) 1 else 0)
                        }
                        else -> throw ScanFailure("DELETE_PROTOCOL")
                    }
                } catch (e: DeleteRateLimited) {
                    if (!sent) throw ScanFailure("DELETE_PROTOCOL")
                    // TDLib explicitly rejected the request with 429. Do not retry automatically
                    // or count this as a permission skip. Require new consent on another run.
                    store.update(candidate.copy(status = "PENDING"))
                    return result.copy(outcome = Outcome.FAILED, errors = result.errors + 1, code = "DELETE_RATE_LIMIT")
                } catch (e: Exception) {
                    if (sent) {
                        // A crash or a failed acknowledgement is never an automatic retry.
                        store.update(candidate.copy(status = "UNCONFIRMED", code = "DELETE_UNCONFIRMED"))
                        result = result.copy(unconfirmed = result.unconfirmed + 1)
                    }
                    throw e
                }
                event(result)
            }
            stop.check()
            return result
        } catch (_: ScanStopped) { return result.copy(outcome = Outcome.STOPPED) }
        catch (e: ScanFailure) { return result.copy(outcome = Outcome.FAILED, errors = result.errors + 1, code = e.code) }
        catch (_: Exception) { return result.copy(outcome = Outcome.FAILED, errors = result.errors + 1, code = "STORE_OR_INTERNAL") }
    }
}
