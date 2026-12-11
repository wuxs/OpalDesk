package io.github.lengsukq.opaldesk.fileshelf

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import io.github.lengsukq.opaldesk.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

/** Explicit file selection or a user-confirmed Android share destination. */
class FileShelfImportActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var importJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            val uris = incomingUris(intent)
            if (uris.isEmpty()) { finish(); return }
            scope.launch {
                val names = withContext(Dispatchers.IO) {
                    uris.take(8).map { uri ->
                        runCatching {
                            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                                if (it.moveToFirst()) it.getString(0) else null
                            }
                        }.getOrNull()?.let(FileShelfPolicy::safeName) ?: getString(R.string.file_shelf_unknown_file)
                    }
                }
                AlertDialog.Builder(this@FileShelfImportActivity)
                    .setTitle(R.string.file_shelf_title)
                    .setMessage(getString(R.string.file_shelf_import_confirm, uris.size) + "\n\n" + names.joinToString("\n") +
                        if (uris.size > names.size) "\n…" else "")
                    .setPositiveButton(android.R.string.ok) { _, _ -> import(uris, false) }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
                    .setOnCancelListener { finish() }.show()
            }
        } else {
            if (savedInstanceState != null) return
            try {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }, PICK)
            } catch (_: Exception) {
                Toast.makeText(this, R.string.file_shelf_failed, Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    @Deprecated("Activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK) return
        if (resultCode != RESULT_OK || data == null) { finish(); return }
        import(incomingUris(data), data.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0)
    }

    private fun import(uris: List<Uri>, persistable: Boolean) {
        if (importJob?.isActive == true) return
        @Suppress("DEPRECATION")
        val progress = ProgressDialog(this).apply {
            setTitle(R.string.file_shelf_title)
            setMessage(getString(R.string.file_shelf_import_progress, 1, uris.size, 0L))
            setCancelable(true)
            setCanceledOnTouchOutside(false)
            setOnCancelListener { importJob?.cancel(); finish() }
            show()
        }
        importJob = scope.launch {
            val protection = launch(Dispatchers.IO) {
                while (true) {
                    io.github.lengsukq.opaldesk.BridgeClient.holdResourceReclaim(20_000)
                    kotlinx.coroutines.delay(10_000)
                }
            }
            try {
                val added = try {
                    FileShelfStore.add(this@FileShelfImportActivity, uris, persistable) { index, bytes ->
                        runOnUiThread {
                            if (!isFinishing && progress.isShowing)
                                progress.setMessage(getString(R.string.file_shelf_import_progress, index, uris.size, bytes / 1024 / 1024))
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { 0 }
                Toast.makeText(this@FileShelfImportActivity,
                    getString(R.string.file_shelf_import_result, added, uris.size), Toast.LENGTH_LONG).show()
                finish()
            } finally {
                protection.cancel()
                if (progress.isShowing) progress.dismiss()
            }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val PICK = 1
        @Suppress("DEPRECATION")
        private fun incomingUris(intent: Intent): List<Uri> = buildList {
            intent.data?.let(::add)
            intent.clipData?.let { clip ->
                repeat(minOf(clip.itemCount, FileShelfPolicy.MAX_ITEMS)) { i -> clip.getItemAt(i).uri?.let(::add) }
            }
            runCatching {
                if (intent.action == Intent.ACTION_SEND_MULTIPLE)
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.take(FileShelfPolicy.MAX_ITEMS)?.forEach(::add)
                else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let(::add)
            }
        }.filter { it.scheme == "content" }.distinct().take(FileShelfPolicy.MAX_ITEMS)
    }
}
