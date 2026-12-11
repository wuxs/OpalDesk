package io.github.lengsukq.opaldesk.fileshelf

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext

internal data class ShelfFile(
    val id: String, val name: String, val mime: String, val uri: Uri,
    val cachedBytes: Long = 0, val cached: Boolean = false, val ownsGrant: Boolean = false,
)

/** App-private bounded shelf. Persistable document grants are reused; transient shares are copied. */
internal object FileShelfStore {
    private val lock = Mutex()
    private val state = MutableStateFlow<List<ShelfFile>>(emptyList())
    val files = state.asStateFlow()
    private var loaded = false
    private data class Retired(val file: ShelfFile, val expiresAt: Long)
    private var retired = emptyList<Retired>()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val RETENTION_MS = 15 * 60 * 1000L

    private fun root(ctx: Context) = File(ctx.cacheDir, "file_shelf")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("opal_file_shelf", Context.MODE_PRIVATE)

    suspend fun load(ctx: Context) = withContext(Dispatchers.IO) {
        lock.withLock { loadLocked(ctx.applicationContext); pruneLocked(ctx.applicationContext) }
    }

    private fun loadLocked(ctx: Context) {
        if (loaded) return
        val json = runCatching { JSONArray(prefs(ctx).getString("items", "[]")) }.getOrDefault(JSONArray())
        fun read(obj: JSONObject): ShelfFile? {
            val id = obj.optString("id")
            if (runCatching { UUID.fromString(id) }.isFailure) return null
            val name = FileShelfPolicy.safeName(obj.optString("name"))
            val cached = obj.optBoolean("cached")
            val uri = Uri.parse(obj.optString("uri"))
            val file = File(File(root(ctx), id), name)
            if (cached && !file.isFile) return null
            if (!cached && ctx.contentResolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission }) return null
            if (uri.scheme != "content") return null
            return ShelfFile(id, name, obj.optString("mime", "application/octet-stream"), uri,
                if (cached) file.length() else 0, cached, obj.optBoolean("ownsGrant"))
        }
        val restored = (0 until minOf(json.length(), FileShelfPolicy.MAX_ITEMS)).mapNotNull { json.optJSONObject(it)?.let(::read) }
        val old = runCatching { JSONArray(prefs(ctx).getString("retired", "[]")) }.getOrDefault(JSONArray())
        retired = (0 until minOf(old.length(), 128)).mapNotNull { i ->
            val obj = old.optJSONObject(i) ?: return@mapNotNull null
            read(obj)?.let { Retired(it, obj.optLong("expiresAt")) }
        }.filter { r -> restored.none { it.id == r.file.id } }
        state.value = restored
        val retained = (restored + retired.map { it.file }).filter { it.cached }.map { it.id }.toSet()
        root(ctx).listFiles()?.filter { it.name !in retained }?.forEach { it.deleteRecursively() }
        saveLocked(ctx, restored)
        loaded = true
    }

    private fun encode(item: ShelfFile) = JSONObject().put("id", item.id).put("name", item.name).put("mime", item.mime)
        .put("uri", item.uri.toString()).put("cached", item.cached).put("ownsGrant", item.ownsGrant)

    private fun saveLocked(ctx: Context, items: List<ShelfFile>, removed: List<Retired> = retired): Boolean {
        val array = JSONArray()
        items.forEach { array.put(encode(it)) }
        val deferred = JSONArray()
        removed.forEach { deferred.put(encode(it.file).put("expiresAt", it.expiresAt)) }
        return prefs(ctx).edit().putString("items", array.toString()).putString("retired", deferred.toString()).commit()
    }

    private fun pruneLocked(ctx: Context) {
        val now = System.currentTimeMillis()
        val expired = retired.filter { it.expiresAt <= now }
        if (expired.isEmpty()) return
        val next = retired - expired.toSet()
        if (saveLocked(ctx, state.value, next)) {
            retired = next
            expired.forEach { r ->
                if (state.value.none { it.uri == r.file.uri } && retired.none { it.file.uri == r.file.uri }) dispose(ctx, r.file)
            }
        }
    }

    suspend fun add(ctx: Context, uris: List<Uri>, persistable: Boolean,
        progress: (Int, Long) -> Unit = { _, _ -> }): Int = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        lock.withLock {
            loadLocked(app)
            pruneLocked(app)
            var added = 0
            for ((index, uri) in uris.distinct().take(FileShelfPolicy.MAX_ITEMS).withIndex()) {
                coroutineContext.ensureActive()
                progress(index + 1, 0)
                val before = state.value
                if (before.size >= FileShelfPolicy.MAX_ITEMS || before.size + retired.size >= 128) break
                if (uri.scheme != "content" || uri.authority == "${app.packageName}.fileprovider" ||
                    before.any { !it.cached && it.uri == uri }) continue
                val existing = retired.firstOrNull { !it.file.cached && it.file.uri == uri }
                val item = try { existing?.file ?: prepare(app, uri, persistable,
                    before.sumOf { it.cachedBytes } + retired.sumOf { it.file.cachedBytes }) { progress(index + 1, it) } }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null } ?: continue
                val next = before + item
                val remaining = retired.filterNot { it == existing }
                if (saveLocked(app, next, remaining)) {
                    retired = remaining
                    state.value = next
                    added++
                } else {
                    if (existing == null) dispose(app, item)
                }
            }
            added
        }
    }

    private suspend fun prepare(ctx: Context, uri: Uri, persistable: Boolean, cachedBytes: Long,
        progress: (Long) -> Unit): ShelfFile? {
        val resolver = ctx.contentResolver
        val rawName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        val name = FileShelfPolicy.safeName(rawName)
        val mime = runCatching { resolver.getType(uri) }.getOrNull() ?: "application/octet-stream"
        val id = UUID.randomUUID().toString()
        if (persistable) {
            val hadGrant = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
            val granted = hadGrant || runCatching {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            }.getOrDefault(false)
            if (granted) return ShelfFile(id, name, mime, uri, ownsGrant = !hadGrant)
        }
        val allowance = FileShelfPolicy.copyAllowance(cachedBytes)
        if (allowance <= 0) return null
        val dir = File(root(ctx), id)
        val destination = File(dir, name)
        if (!dir.mkdirs()) return null
        var completed = false
        try {
            var bytes = 0L
            var lastProgress = 0L
            resolver.openInputStream(uri)?.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (bytes > allowance) return null
                        output.write(buffer, 0, count)
                        if (bytes - lastProgress >= 1024 * 1024) { progress(bytes); lastProgress = bytes }
                    }
                }
            } ?: return null
            val local = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", destination)
            completed = true
            return ShelfFile(id, name, mime, local, bytes, cached = true)
        } finally {
            if (!completed) dir.deleteRecursively()
        }
    }

    suspend fun remove(ctx: Context, ids: Set<String>) = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        lock.withLock {
            loadLocked(app)
            val old = state.value
            val next = old.filterNot { it.id in ids }
            val expiry = System.currentTimeMillis() + RETENTION_MS
            val deferred = retired + old.filter { it.id in ids }.map { Retired(it, expiry) }
            if (saveLocked(app, next, deferred)) {
                retired = deferred
                state.value = next
                cleanupScope.launch {
                    delay(RETENTION_MS)
                    lock.withLock { pruneLocked(app) }
                }
            }
        }
    }

    private fun dispose(ctx: Context, item: ShelfFile) {
        if (item.cached) File(root(ctx), item.id).deleteRecursively()
        else if (item.ownsGrant) runCatching {
            ctx.contentResolver.releasePersistableUriPermission(item.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
