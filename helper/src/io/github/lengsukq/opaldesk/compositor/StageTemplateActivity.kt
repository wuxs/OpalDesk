package io.github.lengsukq.opaldesk.compositor

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.prefs.SavedStageWorkspace
import io.github.lengsukq.opaldesk.prefs.StageTemplateCodec
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

/** A system document picker with explicit confirmation before restoring an imported layout. */
class StageTemplateActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val export = intent.getStringExtra(EXTRA_LAYOUT) != null
        try {
            startActivityForResult(Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (export) "application/json" else "*/*"
                if (export) putExtra(Intent.EXTRA_TITLE, "OpalDesk.opalstage.json")
            }, if (export) EXPORT else IMPORT)
        } catch (_: Exception) { fail() }
    }

    @Deprecated("Activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { finish(); return }
        scope.launch {
            try {
                if (requestCode == EXPORT) {
                    val encoded = intent.getStringExtra(EXTRA_LAYOUT) ?: error("Missing template")
                    withContext(Dispatchers.IO) {
                        contentResolver.openOutputStream(uri, "wt")?.use { it.write(encoded.toByteArray(Charsets.UTF_8)) }
                            ?: error("Unavailable document")
                    }
                    Toast.makeText(this@StageTemplateActivity, R.string.stage_template_exported, Toast.LENGTH_SHORT).show()
                    finish()
                } else if (requestCode == IMPORT) {
                    val snapshot = withContext(Dispatchers.IO) {
                        val bytes = contentResolver.openInputStream(uri)?.use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(4096)
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                if (out.size() + n > StageTemplateCodec.MAX_BYTES) error("Template too large")
                                out.write(buf, 0, n)
                            }
                            out.toByteArray()
                        } ?: error("Unavailable document")
                        StageTemplateCodec.decode(bytes)
                    } ?: error("Invalid template")
                    val apps = AppCatalogRepository.loadLaunchableApps(this@StageTemplateActivity)
                    chooseProfiles(snapshot, apps)
                } else finish()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { fail() }
        }
    }

    /** Explicitly remap secondary identities; numeric user IDs are local to a device. */
    private fun chooseProfiles(snapshot: SavedStageWorkspace, apps: List<InstalledAppEntry>) {
        val secondary = snapshot.groups.flatMap { it.windows }.filter { it.userId > 0 }
            .distinctBy { it.pkg to it.userId }
        if (secondary.isEmpty()) { confirm(snapshot, apps); return }
        val mapping = linkedMapOf<Pair<String, Int>, InstalledAppEntry>()
        fun next(index: Int) {
            if (index >= secondary.size) {
                val mapped = snapshot.copy(groups = snapshot.groups.map { group ->
                    val entries = group.windows.map { entry ->
                        mapping[entry.pkg to entry.userId]?.let { entry.copy(userId = it.userId, activityClass = it.activityClass) } ?: entry
                    }
                    val focus = group.windows.firstOrNull { StageSlotPolicy.key(it) == group.focusAppKey }
                    val mappedFocus = focus?.let { entry -> mapping[entry.pkg to entry.userId]?.appKey } ?: group.focusAppKey
                    group.copy(windows = entries.distinctBy { it.pkg to it.userId }, focusAppKey = mappedFocus)
                })
                confirm(mapped, apps); return
            }
            val entry = secondary[index]
            val reserved = mapping.filterKeys { it.first == entry.pkg }.values.map { it.userId }.toSet() +
                snapshot.groups.flatMap { it.windows }.filter { it.pkg == entry.pkg && it.userId == 0 }.map { it.userId }
            val candidates = apps.filter { it.pkg == entry.pkg }.distinctBy { it.userId }
            val options = candidates.filter { it.userId !in reserved }
            if (options.isEmpty() && candidates.isNotEmpty()) { fail(); return }
            if (options.isEmpty()) { next(index + 1); return }
            val labels = options.map { app ->
                app.label + " · " + AppCatalogRepository.formatProfileBadge(this, app.profileType, app.userId)
                    .ifBlank { getString(R.string.stage_template_primary) } + " (${app.userId})"
            }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.stage_template_choose_profile_desc, entry.pkg, entry.userId))
                .setItems(labels) { _, chosen ->
                    mapping[entry.pkg to entry.userId] = options[chosen]
                    next(index + 1)
                }
                .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
                .setOnCancelListener { finish() }.show()
        }
        next(0)
    }

    private fun confirm(snapshot: SavedStageWorkspace, apps: List<InstalledAppEntry>) {
        val groups = snapshot.groups.joinToString("\n") { "${it.name} (${it.windows.size})" }
        val unavailable = snapshot.groups.flatMap { it.windows }.filter { entry ->
            apps.none { it.pkg == entry.pkg && it.userId == entry.userId }
        }.distinctBy { it.pkg to it.userId }
        val details = if (unavailable.isEmpty()) "" else "\n\n" +
            getString(R.string.stage_template_missing, unavailable.size) + "\n" +
            unavailable.take(8).joinToString("\n") { "${it.pkg} (${it.userId})" }
        AlertDialog.Builder(this)
            .setTitle(R.string.stage_template_import)
            .setMessage(getString(R.string.stage_template_confirm, snapshot.groups.size, snapshot.windowCount, groups) + details)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (!BridgeClient.statusFlow.value.connected || !ProfileConfigStore.requestStageTemplateRestore(snapshot)) fail()
                else finish()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }.show()
    }

    private fun fail() {
        Toast.makeText(this, R.string.stage_template_failed, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val EXTRA_LAYOUT = "layout"
        private const val IMPORT = 1
        private const val EXPORT = 2
        internal fun open(ctx: Context, snapshot: SavedStageWorkspace? = null): Boolean {
            val intent = Intent(ctx, StageTemplateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (snapshot != null) intent.putExtra(EXTRA_LAYOUT, StageTemplateCodec.encode(snapshot) ?: return false)
            return runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
        }
    }
}
