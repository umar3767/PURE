package app.pure.cleaner.scan

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import app.pure.cleaner.SecureStore
import app.pure.cleaner.ChatKind
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.util.UUID

/** SQLite transactions + per-record AEAD; only domain-separated HMAC index tokens are clear.
 * Lives in noBackupFilesDir. RC7 preferences/session/alias are never rewritten by migration.
 */
class CandidateDatabase(context: Context) : ScanStore, CandidateStore, AutoCloseable {
    private val secure = SecureStore(context)
    private val db = SQLiteDatabase.openOrCreateDatabase(File(context.noBackupFilesDir, "pure-v2.db"), null)
    private val staged = linkedMapOf<String, Candidate>()
    val run = UUID.randomUUID().toString()
    private var committedTotal: Long? = null
    /** Updated only after a successful page transaction. Includes quarantined rows. */
    fun committedCandidateTotal():Long = checkNotNull(committedTotal)
    init {
        try {
            require(db.version in 0..1) { "STORE_VERSION" }
            // secure_delete assignment returns a row, unlike ordinary DDL.
            // Android execSQL rejects statements that return result rows.
            db.rawQuery("PRAGMA secure_delete=ON", null).use { cursor ->
                check(cursor.moveToFirst() && cursor.getInt(0) == 1) { "STORE_SECURE_DELETE" }
            }
            db.execSQL("PRAGMA synchronous=FULL")
            db.rawQuery("PRAGMA synchronous", null).use { cursor ->
                check(cursor.moveToFirst() && cursor.getInt(0) >= 2) { "STORE_SYNC" }
            }
            db.beginTransaction()
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS records (token TEXT PRIMARY KEY, owner TEXT NOT NULL, category TEXT NOT NULL, payload BLOB NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS by_owner ON records(owner,category)")
                if (db.version == 0) db.version = 1
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            db.close()
            throw e
        }
    }
    private fun owner(account: Long) = secure.token("account:$account")
    private fun key(account: Long, chat: Long, message: Long) = secure.token("candidate:$account:$chat:$message")
    private fun stateKey(account: Long) = secure.token("state:$account:filter-v2")
    fun fingerprint(text: String) = secure.token("content:$text")
    private fun put(token: String, account: Long, category: String, json: JSONObject) {
        val values = ContentValues().apply {
            put("token", token); put("owner", owner(account)); put("category", category)
            put("payload", secure.seal(token, json.toString().toByteArray(Charsets.UTF_8)))
        }
        check(db.insertWithOnConflict("records", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }
    private fun get(token: String): JSONObject? = db.rawQuery("SELECT payload FROM records WHERE token=?", arrayOf(token)).use {
        if (!it.moveToFirst()) null else JSONObject(String(secure.open(token, it.getBlob(0)), Charsets.UTF_8))
    }
    private fun encode(c: Candidate) = JSONObject().put("v",1).put("account",c.account).put("chat",c.chat)
        .put("message",c.message).put("kind",c.kind.name).put("date",c.date).put("edited",c.edited)
        .put("fingerprint",c.fingerprint).put("run",c.run).put("status",c.status).put("code",c.code)
    private fun decode(j: JSONObject): Candidate {
        check(j.getInt("v") == 1)
        return Candidate(j.getLong("account"),j.getLong("chat"),j.getLong("message"),ChatKind.valueOf(j.getString("kind")),
            j.getLong("date"),j.getLong("edited"),j.getString("fingerprint"),j.getString("run"),j.getString("status"),j.getString("code"))
    }
    fun stage(account: Long, chat: ChatRef, message: ScanMessage) {
        val token = key(account,chat.id,message.id)
        val previous = get(token)?.let(::decode)
        // Uncertain mutations remain quarantined, even if rediscovered. No silent retry.
        if (previous?.status in setOf("IN_FLIGHT", "UNCONFIRMED")) return
        staged[token] = Candidate(account,chat.id,message.id,chat.kind,message.date,message.edited,fingerprint(message.text!!),run)
    }
    override fun candidates(account: Long): List<Candidate> {
        val result = ArrayList<Candidate>()
        db.rawQuery("SELECT token,payload FROM records WHERE owner=? AND category='candidate' ORDER BY token", arrayOf(owner(account))).use { cursor ->
            while (cursor.moveToNext()) {
                val token = cursor.getString(0)
                val c = decode(JSONObject(String(secure.open(token,cursor.getBlob(1)),Charsets.UTF_8)))
                check(c.account == account && key(c.account,c.chat,c.message) == token)
                if (c.status == "PENDING") result.add(c)
                if(result.size>100000) throw ScanFailure("QUEUE_LIMIT")
            }
        }
        return result
    }
    fun uncertain(account: Long): Long {
        var n=0L
        db.rawQuery("SELECT token,payload FROM records WHERE owner=? AND category='candidate'",arrayOf(owner(account))).use { c ->
            while(c.moveToNext()) {
                val record=decode(JSONObject(String(secure.open(c.getString(0),c.getBlob(1)),Charsets.UTF_8)))
                check(record.account==account)
                if(record.status in setOf("IN_FLIGHT","UNCONFIRMED")) n++
            }
        }
        return n
    }
    override fun update(candidate: Candidate) {
        val token=key(candidate.account,candidate.chat,candidate.message)
        check(get(token)?.let(::decode)?.account == candidate.account)
        // Completed sensitive identifiers are pruned; uncertain intents remain quarantined.
        if(candidate.status in setOf("DELETED","SKIPPED")) db.delete("records","token=?", arrayOf(token))
        else put(token,candidate.account,"candidate",encode(candidate))
    }
    override fun load(account: Long, action: Action): Saved {
        check(action == Action.PREVIEW)
        val j = get(stateKey(account)) ?: return Saved()
        check(j.getLong("account") == account && j.getInt("v") == 1)
        fun ids(a: JSONArray) = (0 until a.length()).map { a.getLong(it) }.toSet()
        val success=j.optJSONObject("success")?.let { Checkpoint(it.getLong("time"),ids(it.getJSONArray("chats"))) }
        val pending=j.optJSONObject("pending")?.let { Pending(ScanMode.valueOf(it.getString("mode")),it.getLong("started"),ids(it.getJSONArray("chats")),Counts(checked=it.optLong("checked"),visited=it.optLong("visited"),matched=it.optLong("matched"),chats=it.optInt("chatCount"),errors=it.optInt("errors"))) }
        return Saved(success,pending)
    }
    override fun save(account: Long, action: Action, state: Saved) {
        check(action == Action.PREVIEW)
        val j=JSONObject().put("v",1).put("account",account)
        state.success?.let { j.put("success",JSONObject().put("time",it.time).put("chats",JSONArray(it.chats.toList()))) }
        state.pending?.let { j.put("pending",JSONObject().put("mode",it.mode.name).put("started",it.started).put("chats",JSONArray(it.finishedChats.toList())).put("checked",it.counts.checked).put("visited",it.counts.visited).put("matched",it.counts.matched).put("chatCount",it.counts.chats).put("errors",it.counts.errors)) }
        var total=0L
        db.beginTransaction()
        try {
            for ((token,c) in staged) { check(c.account==account); put(token,account,"candidate",encode(c)) }
            db.rawQuery("SELECT COUNT(*) FROM records WHERE owner=? AND category='candidate'",arrayOf(owner(account))).use {
                check(it.moveToFirst());total=it.getLong(0);if(total>100000) throw ScanFailure("QUEUE_LIMIT")
            }
            put(stateKey(account),account,"state",j)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        committedTotal=total
        staged.clear()
    }
    fun saveResult(account:Long, result:ScanResult) {
        put(secure.token("result:$account"),account,"result",JSONObject().put("account",account).put("outcome",result.outcome.name)
            .put("checked",result.counts.checked).put("chats",result.counts.chats).put("errors",result.counts.errors).put("code",result.code ?: ""))
    }
    fun result(account:Long): ScanResult? = get(secure.token("result:$account"))?.let {
        check(it.getLong("account")==account)
        ScanResult(Outcome.valueOf(it.getString("outcome")),Counts(checked=it.getLong("checked"),chats=it.getInt("chats"),errors=it.getInt("errors")),it.getString("code").ifEmpty { null })
    }
    override fun close() { db.close() }
}
