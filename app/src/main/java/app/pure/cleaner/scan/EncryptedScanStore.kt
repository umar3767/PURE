package app.pure.cleaner.scan

import app.pure.cleaner.SecureStore
import org.json.JSONArray
import org.json.JSONObject

class EncryptedScanStore(private val secure: SecureStore): ScanStore {
    private fun key(account: Long, action: Action) = (if(action==Action.CLEAN_ALL) "scan_v2_" else "scan_v1_")+account+"_"+action.name
    private fun ids(array: JSONArray): Set<Long> = (0 until array.length()).map { array.getLong(it) }.toSet()
    private fun array(ids: Set<Long>) = JSONArray(ids.toList())
    override fun load(account: Long, action: Action): Saved {
        val bytes = secure.get(key(account, action)) ?: return Saved()
        val json = JSONObject(bytes.toString(Charsets.UTF_8))
        val s = json.optJSONObject("success")?.let { Checkpoint(it.getLong("time"), ids(it.getJSONArray("chats"))) }
        val p = json.optJSONObject("pending")?.let {
            val c = it.getJSONObject("counts")
            Pending(ScanMode.valueOf(it.getString("mode")), it.getLong("started"), ids(it.getJSONArray("finished")),
                Counts(c.getInt("chats"),c.getLong("visited"),c.getLong("checked"),c.getLong("matched"),
                    c.getLong("deleted"),c.getLong("wouldDelete"),c.getLong("skipped"),c.optInt("errors",0)))
        }
        return Saved(s,p)
    }
    override fun save(account: Long, action: Action, state: Saved) {
        val json = JSONObject()
        state.success?.let { json.put("success", JSONObject().put("time",it.time).put("chats",array(it.chats))) }
        state.pending?.let { p ->
            val c = p.counts
            json.put("pending", JSONObject().put("mode",p.mode.name).put("started",p.started)
                .put("finished",array(p.finishedChats)).put("counts",JSONObject().put("chats",c.chats)
                    .put("visited",c.visited).put("checked",c.checked).put("matched",c.matched)
                    .put("deleted",c.deleted).put("wouldDelete",c.wouldDelete).put("skipped",c.skipped).put("errors",c.errors)))
        }
        secure.put(key(account, action), json.toString().toByteArray(Charsets.UTF_8))
    }
}
