package io.github.lengsukq.opalcast.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.*
import io.github.lengsukq.opalcast.R
import io.github.lengsukq.opalcast.net.BackgroundDevicePool
import io.github.lengsukq.opalcast.net.BulkTransferGate
import io.github.lengsukq.opalcast.net.RemoteFileSession
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors

/** An independent document-style file workspace. Every operation captures the
 * original fingerprint and session, including system document-picker returns. */
class RemoteFilesActivity : Activity() {
    private lateinit var host: String
    private var port = 19878
    private lateinit var fingerprint: String
    private lateinit var peerName: String
    private var path = "/sdcard"
    private var entries = emptyList<RemoteFileSession.Entry>()
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var titleLabel: TextView
    private lateinit var pathLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var list: ListView
    private lateinit var retry: TextView
    private lateinit var discard: TextView
    private lateinit var upload: TextView
    private lateinit var queueButton: TextView
    private var busy = false
    private var job: JSONObject? = null
    private val queue = mutableListOf<JSONObject>()
    private var saveJobId: String? = null
    private var uploadDirectory = "/sdcard"
    private val prefs by lazy { getSharedPreferences("remote-file-jobs", MODE_PRIVATE) }
    private val transferDir by lazy { File(filesDir, "remote-transfers").apply { mkdirs() } }
    private val connectionListener: () -> Unit = { if (!busy) renderStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        host = intent.getStringExtra("host").orEmpty()
        port = intent.getIntExtra("port", 19878)
        fingerprint = intent.getStringExtra("fingerprint").orEmpty()
        peerName = intent.getStringExtra("name").orEmpty()
        if (host.isBlank() || !fingerprint.matches(Regex("[0-9a-fA-F]{64}"))) { finish(); return }
        path = savedInstanceState?.getString("path") ?: "/sdcard"
        uploadDirectory = savedInstanceState?.getString("uploadDirectory") ?: path
        saveJobId = savedInstanceState?.getString("saveJobId")
        val stored = prefs.getString(fingerprint, null).orEmpty()
        val restored = runCatching { JSONArray(stored) }.getOrNull()
        if (restored != null) {
            for (i in 0 until minOf(restored.length(), MAX_JOBS)) restored.optJSONObject(i)?.let { queue.add(it) }
        } else runCatching { JSONObject(stored) }.getOrNull()?.let { queue.add(it) }
        queue.forEach { if (it.optString("id").isBlank()) it.put("id", UUID.randomUUID().toString()) }
        job = queue.firstOrNull { it.optString("id") == (savedInstanceState?.getString("selectedJobId")
            ?: intent.getStringExtra("jobId")) } ?: queue.firstOrNull()
        val pal = OpalCastTheme.resolve(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = OpalCastTheme.ambientCanvasBackground(this@RemoteFilesActivity, pal)
        }
        val headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpalCastTheme.homeSurface(this@RemoteFilesActivity, pal)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        titleLabel = TextView(this).apply {
            text = peerName; textSize = 20f; setTextColor(pal.inkPrimary)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        headerCard.addView(titleLabel)
        pathLabel = TextView(this).apply { setTextColor(pal.inkSecondary); textSize = 12.5f }
        headerCard.addView(pathLabel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: Int, callback: () -> Unit): TextView =
            OpalCastTheme.buildPillButton(this, getString(label), pal.chipBg, pal.inkPrimary, pal.border, onClick = callback)
        fun rowMargins(view: TextView) = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }.also { view.layoutParams = it }
        bar.addView(action(R.string.remote_files_up) { if (!busy && path != "/sdcard") navigate(path.substringBeforeLast('/').ifEmpty { "/sdcard" }) }.also { rowMargins(it) })
        bar.addView(action(R.string.remote_files_refresh) { refresh() }.also { rowMargins(it) })
        bar.addView(action(R.string.remote_files_folder) { if (!busy) promptName(null) }.also { rowMargins(it) })
        upload = action(R.string.remote_files_upload) {
            if (!busy && queue.size < MAX_JOBS && session() != null) {
                uploadDirectory = path
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }, PICK_UPLOAD)
            }
        }.also { rowMargins(it) }
        bar.addView(upload)
        headerCard.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(bar) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        statusLabel = TextView(this).apply { setTextColor(pal.inkSecondary); textSize = 12.5f }
        headerCard.addView(statusLabel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val jobs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        retry = action(R.string.remote_files_retry) { if (!busy) resumeJob() }.also { rowMargins(it) }
        discard = action(R.string.remote_files_discard) { if (!busy) discardJob() }.also { rowMargins(it) }
        queueButton = action(R.string.remote_files_queue) { if (!busy) showQueue() }.also { rowMargins(it) }
        jobs.addView(queueButton); jobs.addView(retry); jobs.addView(discard)
        headerCard.addView(jobs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        root.addView(headerCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        list = ListView(this).apply {
            divider = null
            dividerHeight = dp(10)
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(12))
        }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        list.setOnItemClickListener { _, _, pos, _ ->
            if (!busy) entries.getOrNull(pos)?.let { entry ->
                if (entry.directory) navigate(entry.path)
                else if (queue.size < MAX_JOBS) {
                    val startNow = queue.isEmpty()
                    val existing = queue.firstOrNull { it.optString("kind") == "download" &&
                        it.optString("path") == entry.path && it.optLong("size") == entry.size &&
                        it.optLong("modifiedMs",-1) == entry.modifiedMs }
                    if (existing != null) { job = existing; renderStatus(); return@setOnItemClickListener }
                    persist(JSONObject().put("kind", "download").put("path", entry.path)
                        .put("name", entry.name).put("size", entry.size)
                        .put("modifiedMs", entry.modifiedMs)
                        .put("id", UUID.randomUUID().toString()))
                    if (startNow) resumeJob()
                }
            }
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            if (busy) return@setOnItemLongClickListener true
            val entry = entries.getOrNull(pos) ?: return@setOnItemLongClickListener true
            AlertDialog.Builder(this).setTitle(entry.name)
                .setItems(arrayOf(getString(R.string.remote_files_rename), getString(R.string.remote_files_delete))) { _, which ->
                    if (which == 0) promptName(entry)
                    else AlertDialog.Builder(this).setMessage(getString(R.string.remote_files_delete_confirm, entry.name))
                        .setPositiveButton(android.R.string.ok) { _, _ -> mutate { it.delete(entry.path) } }
                        .setNegativeButton(android.R.string.cancel, null).show()
                }.show()
            true
        }
        setContentView(root)
        BackgroundDevicePool.addListener(connectionListener)
        renderStatus()
        refresh()
    }
    private fun completeJob() {
        val current=job ?: return
        RemoteTransferOverview.completed(this,fingerprint,current,peerName)
        discardJob()
    }

    private fun dp(value: Int) = OpalCastTheme.dp(this, value)
    private fun session(): RemoteFileSession? {
        val target = BackgroundDevicePool.fileTarget(fingerprint) ?: return null
        return BackgroundDevicePool.fileSession(target.host,target.port,target.fingerprint)
    }
    private fun persist(next: JSONObject?) {
        if (next == null) {
            val id = job?.optString("id")
            queue.removeAll { it.optString("id") == id }
            job = queue.firstOrNull()
        } else {
            if (next.optString("id").isBlank()) next.put("id", UUID.randomUUID().toString())
            next.put("device",peerName).put("host",host).put("port",port)
                .put("updated",System.currentTimeMillis())
            val index = queue.indexOfFirst { it.optString("id") == next.optString("id") }
            if (index >= 0) queue[index] = next
            else if (queue.size < MAX_JOBS) queue.add(next) else return
            job = next
        }
        prefs.edit().apply {
            if (queue.isEmpty()) remove(fingerprint)
            else putString(fingerprint, JSONArray().apply { queue.forEach { put(it) } }.toString())
        }.apply()
        renderStatus()
    }
    private fun showQueue() {
        val snapshot = queue.toList()
        if (snapshot.isEmpty()) return
        val labels = snapshot.map {
            val direction = if (it.optString("kind") == "upload") "↑" else "↓"
            val ready = if (it.optBoolean("ready")) " ✓" else ""
            "$direction ${it.optString("name")}$ready"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle(R.string.remote_files_queue)
            .setItems(labels) { _, index ->
                if (!busy) { job = snapshot[index]; renderStatus() }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }
    private fun renderStatus() {
        if (!::statusLabel.isInitialized) return
        val connected = session() != null
        val current = job
        pathLabel.text = path
        if (!busy) statusLabel.text = when {
            current != null -> getString(R.string.remote_files_pending, current.optString("name"))
            connected -> getString(R.string.background_online)
            else -> getString(R.string.remote_files_offline)
        }
        retry.isEnabled = !busy && current != null && (connected || current.optBoolean("ready"))
        discard.isEnabled = !busy && current != null
        queueButton.text = "${getString(R.string.remote_files_queue)} (${queue.size})"
        queueButton.isEnabled = !busy && queue.isNotEmpty()
        upload.isEnabled = !busy && queue.size < MAX_JOBS && connected
    }
    private fun navigate(destination: String) {
        if (destination == "/sdcard" || destination.startsWith("/sdcard/") ||
            destination.startsWith("/storage/emulated/0")) {
            path = destination; refresh()
        }
    }
    private fun refresh() {
        if (busy) return
        val channel = session() ?: run { renderStatus(); return }
        val requestedPath = path
        runJob({ channel.list(requestedPath) }) { result ->
            entries = result
            val pal = OpalCastTheme.resolve(this)
            list.adapter = object : BaseAdapter() {
                override fun getCount() = result.size
                override fun getItem(position: Int) = result[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                    val entry = result[position]
                    val card = (convertView as? LinearLayout) ?: LinearLayout(this@RemoteFilesActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        background = OpalCastTheme.homeSurface(this@RemoteFilesActivity, pal, interactive = true)
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                    }
                    card.removeAllViews()
                    card.addView(OpalCastTheme.buildBadge(
                        this@RemoteFilesActivity,
                        if (entry.directory) "DIR" else "FILE",
                        if (entry.directory) pal.accentSoft else pal.chipBg,
                        if (entry.directory) pal.accent else pal.inkSecondary,
                        if (entry.directory) pal.accentBorder else pal.border,
                    ), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(12) })
                    card.addView(TextView(this@RemoteFilesActivity).apply {
                        text = entry.name
                        setTextColor(pal.inkPrimary)
                        textSize = 14.5f
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    return card
                }
            }
        }
    }
    private fun mutate(operation: (RemoteFileSession) -> Unit) {
        val channel = session() ?: return
        runJob({ operation(channel) }) { refresh() }
    }
    private fun promptName(entry: RemoteFileSession.Entry?) {
        val input = EditText(this).apply { setText(entry?.name.orEmpty()); isSingleLine = true }
        AlertDialog.Builder(this).setTitle(if (entry == null) R.string.remote_files_folder else R.string.remote_files_rename)
            .setView(input).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && !name.startsWith(".") && '/' !in name && '\\' !in name) {
                    val parent = entry?.path?.substringBeforeLast('/') ?: path
                    val target = "$parent/$name"
                    mutate { if (entry == null) it.mkdir(target) else it.rename(entry.path, target) }
                }
            }.show()
    }
    private fun part(current: JSONObject): File {
        val id = UUID.fromString(current.getString("id")).toString()
        return File(transferDir, "$id.part")
    }
    private fun resumeJob() {
        val current = job ?: return
        if (current.optString("kind") == "download" && current.optBoolean("ready")) {
            chooseDestination(current); return
        }
        val channel = session() ?: run { renderStatus(); return }
        if (current.optString("kind") == "download") {
            val target = part(current)
            runJob({
                val remote=current.getString("path")
                val listed=channel.list(remote.substringBeforeLast('/').ifEmpty { "/" }).firstOrNull { it.path==remote && !it.directory }
                if(listed==null || listed.size!=current.getLong("size") ||
                    (current.has("modifiedMs") && listed.modifiedMs!=current.optLong("modifiedMs")))
                    throw IOException("Original remote file changed")
                channel.download(remote, target, current.getLong("size"), ::progress)
            }, bulk = true) {
                current.put("ready", true); persist(current); chooseDestination(current)
            }
        } else if (current.optString("kind") == "upload") {
            val uri = Uri.parse(current.getString("uri"))
            val first = !current.optBoolean("attempted")
            runJob({ channel.upload(current.getString("path"),
                { contentResolver.openInputStream(uri) ?: throw IOException("Source unavailable") },
                current.getString("token"), first, ::progress) }, bulk = true,
                beforeStart = { current.put("attempted", true); persist(current) }) {
                completeJob(); refresh()
            }
        }
    }
    private fun chooseDestination(current: JSONObject) {
        saveJobId = current.optString("id")
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"; putExtra(Intent.EXTRA_TITLE, current.optString("name"))
        }, PICK_SAVE)
    }
    @Deprecated("Android document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || busy) return
        val uri = data?.data ?: return
        if (requestCode == PICK_UPLOAD && queue.size < MAX_JOBS) {
            val startNow = queue.isEmpty()
            val metadata = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) to (if(it.isNull(1)) 0L else it.getLong(1)) else null
            } ?: return
            val name = metadata.first.takeIf { it.isNotBlank() && '/' !in it && '\\' !in it && !it.startsWith(".") } ?: return
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            persist(JSONObject().put("kind", "upload").put("path", "$uploadDirectory/$name")
                .put("name", name).put("size",metadata.second.coerceAtLeast(0)).put("uri", uri.toString()).put("token", RemoteFileSession.newToken()))
            if (startNow) resumeJob()
        } else if (requestCode == PICK_SAVE) {
            val current = queue.firstOrNull { it.optString("id") == saveJobId } ?: return
            saveJobId = null
            job = current
            if (current.optString("kind") != "download" || !current.optBoolean("ready")) return
            val file = part(current)
            runJob({
                if (!file.isFile || file.length() != current.getLong("size")) throw IOException("Missing downloaded file")
                file.inputStream().use { input ->
                    (contentResolver.openOutputStream(uri, "w") ?: throw IOException("Destination unavailable")).use { output ->
                        input.copyTo(output, 256 * 1024)
                    }
                }
            }) { completeJob() }
        }
    }
    private fun discardJob() {
        val current = job ?: return
        if (current.optString("kind") == "download") runCatching { part(current).delete() }
        // URI permission may be shared with another queued task or another
        // device. Keep it until no persisted upload refers to that URI.
        else {
            val uri = current.optString("uri")
            val referenced = prefs.all.any { (key, value) ->
                if (key == fingerprint) queue.any { it !== current && it.optString("uri") == uri }
                else {
                    val records = runCatching { JSONArray(value as? String ?: "") }.getOrNull()
                    if (records != null) (0 until records.length()).any { records.optJSONObject(it)?.optString("uri") == uri }
                    else runCatching { JSONObject(value as? String ?: "").optString("uri") == uri }.getOrDefault(false)
                }
            }
            if (!referenced) runCatching { contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        persist(null)
    }
    private fun progress(received: Long, total: Long) {
        // Bounded UI events for large transfers.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastProgress < 150 && received < total) return
        lastProgress = now
        runOnUiThread {
            if (!isDestroyed && busy) {
                statusLabel.text = "$received / $total"
                job?.let {
                    it.put("size",total)
                    RemoteTransferOverview.progress(fingerprint,it.optString("id"),received,total)
                }
            }
        }
    }
    @Volatile private var lastProgress = 0L
    private class LeasedJob(private val lease: Closeable?, private val block: () -> Unit) : Runnable {
        override fun run() { try { block() } finally { lease?.close() } }
        fun cancelPending() { lease?.close() }
    }
    private fun <T> runJob(operation: () -> T, bulk: Boolean = false,
                           beforeStart: () -> Unit = {}, success: (T) -> Unit) {
        if (busy || isDestroyed) return
        val lease = if (bulk) bulkGate.acquire(fingerprint) else null
        if (bulk && lease == null) {
            statusLabel.text = getString(R.string.remote_files_transfer_busy)
            return
        }
        busy = true; renderStatus()
        val runningJob = if(bulk) job else null
        runningJob?.let {
            it.put("attempted",true).remove("lastError")
            persist(it)
            RemoteTransferOverview.start(fingerprint,it.optString("id"),it.optLong("size"))
        }
        statusLabel.text = getString(R.string.remote_files_working)
        val runnable = LeasedJob(lease) {
            val result = runCatching(operation)
            runOnUiThread {
                runningJob?.let { RemoteTransferOverview.finish(fingerprint,it.optString("id")) }
                if (isDestroyed) return@runOnUiThread
                busy = false; renderStatus()
                result.onSuccess(success).onFailure {
                    runningJob?.put("lastError",it.message ?: getString(R.string.remote_files_failed))?.let { item -> persist(item) }
                    statusLabel.text = it.message ?: getString(R.string.remote_files_failed)
                }
            }
        }
        try {
            beforeStart()
            worker.execute(runnable)
        } catch (e: Exception) {
            runnable.cancelPending()
            runningJob?.let { RemoteTransferOverview.finish(fingerprint,it.optString("id")) }
            busy = false; renderStatus()
            statusLabel.text = e.message ?: getString(R.string.remote_files_failed)
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("path", path)
        outState.putString("uploadDirectory", uploadDirectory)
        outState.putString("saveJobId", saveJobId)
        outState.putString("selectedJobId", job?.optString("id"))
        super.onSaveInstanceState(outState)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra("fingerprint") != fingerprint || busy) return
        setIntent(intent)
        val id=intent.getStringExtra("jobId") ?: return
        queue.firstOrNull { it.optString("id")==id }?.let { job=it;renderStatus() }
    }
    override fun onDestroy() {
        BackgroundDevicePool.removeListener(connectionListener)
        val pending=worker.shutdownNow().filterIsInstance<LeasedJob>()
        pending.forEach { it.cancelPending() }
        if(pending.isNotEmpty()) job?.let { RemoteTransferOverview.finish(fingerprint,it.optString("id")) }
        super.onDestroy()
    }
    companion object {
        private val bulkGate = BulkTransferGate()
        private const val MAX_JOBS = 16
        private const val PICK_UPLOAD = 7101
        private const val PICK_SAVE = 7102
    }
}
