package io.github.lengsukq.opalcast.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Shared UI metadata only; upload tokens, URI grants and checkpoints stay
 * in the original private device-specific job store. */
internal object RemoteTransferOverview {
    data class Progress(val bytes: Long, val total: Long)
    private val active = ConcurrentHashMap<String, Progress>()
    private fun key(fingerprint: String, id: String) = "$fingerprint:$id"
    fun start(fingerprint: String, id: String, total: Long) {
        active[key(fingerprint,id)] = Progress(0,total)
    }
    fun progress(fingerprint: String, id: String, bytes: Long, total: Long) {
        active.replace(key(fingerprint,id), Progress(bytes,total))
    }
    fun finish(fingerprint: String, id: String) { active.remove(key(fingerprint,id)) }
    fun current(fingerprint: String, id: String): Progress? = active[key(fingerprint,id)]

    data class Row(val fingerprint: String, val id: String, val name: String, val kind: String,
                   val device: String, val host: String, val port: Int, val path: String,
                   val state: String, val progress: Progress, val updated: Long)

    fun completed(context: Context, fingerprint: String, job: JSONObject, device: String) {
        val prefs = context.getSharedPreferences("remote-file-history", Context.MODE_PRIVATE)
        val rows = runCatching { JSONArray(prefs.getString("rows", "[]")) }.getOrDefault(JSONArray())
        val total = job.optLong("size").coerceAtLeast(0)
        val result = JSONArray().put(JSONObject().put("fingerprint",fingerprint)
            .put("id",job.optString("id")).put("name",job.optString("name"))
            .put("kind",job.optString("kind")).put("device",device)
            .put("path",job.optString("path")).put("size",total)
            .put("updated",System.currentTimeMillis()))
        for (i in 0 until minOf(rows.length(),63)) rows.optJSONObject(i)?.let { result.put(it) }
        prefs.edit().putString("rows",result.toString()).apply()
    }

    fun rows(context: Context): List<Row> {
        val result = mutableListOf<Row>()
        for ((fingerprint,value) in context.getSharedPreferences("remote-file-jobs",Context.MODE_PRIVATE).all) {
            if (!fingerprint.matches(Regex("[a-fA-F0-9]{64}"))) continue
            val raw=value as? String ?: continue
            val list=runCatching { JSONArray(raw) }.getOrNull() ?:
                runCatching { JSONArray().put(JSONObject(raw)) }.getOrNull() ?: continue
            for(i in 0 until minOf(list.length(),16)) {
                val job=list.optJSONObject(i) ?: continue
                val id=job.optString("id")
                val p=current(fingerprint,id)
                val total=job.optLong("size").coerceAtLeast(0)
                val part=if(job.optString("kind")=="download" && id.matches(Regex("[a-fA-F0-9-]{36}")))
                    java.io.File(context.filesDir,"remote-transfers/$id.part").length() else 0L
                val state=when {
                    p!=null -> "active"
                    job.optBoolean("ready") -> "ready"
                    job.optString("lastError").isNotBlank() -> "failed"
                    job.optBoolean("attempted") || part>0 -> "interrupted"
                    else -> "queued"
                }
                result.add(Row(fingerprint,id,job.optString("name"),job.optString("kind"),
                    job.optString("device",fingerprint.take(8)),job.optString("host"),job.optInt("port",19878),
                    job.optString("path"),state,p?:Progress(part.coerceAtMost(total),total),job.optLong("updated")))
            }
        }
        val history=runCatching { JSONArray(context.getSharedPreferences("remote-file-history",Context.MODE_PRIVATE)
            .getString("rows","[]")) }.getOrDefault(JSONArray())
        for(i in 0 until minOf(history.length(),64)) {
            val job=history.optJSONObject(i) ?: continue
            val total=job.optLong("size").coerceAtLeast(0)
            result.add(Row(job.optString("fingerprint"),job.optString("id"),job.optString("name"),
                job.optString("kind"),job.optString("device"),"",0,job.optString("path"),
                "completed",Progress(total,total),job.optLong("updated")))
        }
        return result.sortedByDescending { it.updated }
    }
}
