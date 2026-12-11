package io.github.lengsukq.opalcast.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import io.github.lengsukq.opalcast.R
import io.github.lengsukq.opalcast.net.BackgroundDevicePool

class RemoteTransfersActivity : Activity() {
    private lateinit var list: ListView
    private var rows = emptyList<RemoteTransferOverview.Row>()
    private val stableIds = linkedMapOf<Pair<String, String>, Long>()
    private var nextStableId = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() { render(); handler.postDelayed(this,1000) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pal = OpalCastTheme.resolve(this)
        val dp = { v: Int -> OpalCastTheme.dp(this, v) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = OpalCastTheme.ambientCanvasBackground(this@RemoteTransfersActivity, pal)
        }
        val headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = OpalCastTheme.homeSurface(this@RemoteTransfersActivity, pal)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        headerCard.addView(TextView(this).apply {
            text = getString(R.string.remote_files_all_tasks); textSize = 20f; setTextColor(pal.inkPrimary)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        })
        headerCard.addView(TextView(this).apply {
            text = getString(R.string.remote_files_all_hint); setTextColor(pal.inkSecondary); textSize = 12.5f
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(headerCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        list = ListView(this).apply {
            divider = null
            dividerHeight = dp(10)
            clipToPadding = false
            setPadding(0, dp(2), 0, dp(12))
        }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        list.setOnItemClickListener { _, _, pos, _ ->
            val row = rows.getOrNull(pos) ?: return@setOnItemClickListener
            if (row.state == "completed" || row.state == "active") return@setOnItemClickListener
            val online = BackgroundDevicePool.fileTarget(row.fingerprint)
            val host = online?.host ?: row.host
            val port = online?.port ?: row.port
            if (host.isBlank() || port !in 1..65535) {
                Toast.makeText(this, R.string.remote_files_offline, Toast.LENGTH_SHORT).show()
                return@setOnItemClickListener
            }
            startActivity(Intent(this, RemoteFilesActivity::class.java).apply {
                putExtra("host", host); putExtra("port", port)
                putExtra("name", online?.name ?: row.device); putExtra("fingerprint", row.fingerprint)
                putExtra("jobId", row.id)
                data = Uri.parse("opalcast-files://device/${row.fingerprint}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            })
        }
        setContentView(root)
    }
    override fun onStart() { super.onStart(); handler.post(refresh) }
    override fun onStop() { handler.removeCallbacks(refresh); super.onStop() }
    private fun render() {
        val latest = RemoteTransferOverview.rows(this)
        if (rows == latest && list.adapter != null) return
        rows = latest
        fun identity(row: RemoteTransferOverview.Row) = row.fingerprint to row.id
        stableIds.keys.retainAll(rows.map(::identity).toSet())
        rows.forEach { stableIds.getOrPut(identity(it)) { ++nextStableId } }
        (list.adapter as? BaseAdapter)?.let { it.notifyDataSetChanged(); return }
        val pal = OpalCastTheme.resolve(this)
        val dp = { v: Int -> OpalCastTheme.dp(this, v) }
        list.adapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int) = rows[position]
            override fun hasStableIds() = true
            override fun getItemId(position: Int) = stableIds[identity(rows[position])] ?: -1L
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val row = rows[position]
                val state = when (row.state) {
                    "active" -> R.string.remote_files_working
                    "ready" -> R.string.remote_files_task_ready
                    "completed" -> R.string.remote_files_task_completed
                    "failed" -> R.string.remote_files_failed
                    "interrupted" -> R.string.remote_files_task_interrupted
                    else -> R.string.remote_files_task_queued
                }
                val direction = if (row.kind == "upload") "↑" else "↓"
                val progress = if (row.progress.total > 0) " · ${row.progress.bytes}/${row.progress.total}" else ""
                val card = (convertView as? LinearLayout) ?: LinearLayout(this@RemoteTransfersActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = OpalCastTheme.homeSurface(this@RemoteTransfersActivity, pal, interactive = true)
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                }
                card.removeAllViews()
                card.addView(TextView(this@RemoteTransfersActivity).apply {
                    text = "$direction ${row.name}"
                    setTextColor(pal.inkPrimary)
                    textSize = 15f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                })
                card.addView(TextView(this@RemoteTransfersActivity).apply {
                    text = "${row.device} · ${getString(state)}$progress"
                    setTextColor(pal.inkSecondary)
                    textSize = 12.5f
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
                return card
            }
        }
    }
}
