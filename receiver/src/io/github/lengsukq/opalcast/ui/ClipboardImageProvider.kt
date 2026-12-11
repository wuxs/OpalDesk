package io.github.lengsukq.opalcast.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import io.github.lengsukq.opalcast.net.ClipboardPng
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/** Read-only, private provider for the last explicitly copied PNG.
 * Only the exact granted URI is accessible; no arbitrary filesystem paths. */
class ClipboardImageProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = resolve(uri)?.let { "image/png" }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        val file = resolve(uri) ?: throw FileNotFoundException("Clipboard image expired")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val file = resolve(uri) ?: return null
        val columns = projection?.map { it }?.toTypedArray()
            ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(columns.map { when (it) {
                OpenableColumns.DISPLAY_NAME -> "OpalCast.png"
                OpenableColumns.SIZE -> file.length()
                else -> null
            } })
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    private fun resolve(uri: Uri): File? {
        val ctx = context ?: return null
        if (uri.authority != ctx.packageName + ".clipboard" || uri.pathSegments.size != 1) return null
        val name = uri.lastPathSegment ?: return null
        if (!name.matches(Regex("[a-f0-9-]{36}\\.png"))) return null
        val file = File(File(ctx.cacheDir, "scoped-clipboard"), name)
        return file.takeIf { it.isFile && it.length() in 24L..ClipboardPng.MAX_BYTES.toLong() }
    }
    companion object {
        @Synchronized fun publish(context: Context, png: ByteArray): Uri {
            require(ClipboardPng.valid(png))
            val directory = File(context.cacheDir, "scoped-clipboard")
            check(directory.isDirectory || directory.mkdirs())
            val name = UUID.randomUUID().toString() + ".png"
            val file = File(directory, name)
            file.outputStream().use { it.write(png) }
            directory.listFiles()?.filter { it.name != name && it.name.matches(Regex("[a-f0-9-]{36}\\.png")) }
                ?.forEach { it.delete() }
            return Uri.Builder().scheme("content").authority(context.packageName + ".clipboard").appendPath(name).build()
        }
    }
}
