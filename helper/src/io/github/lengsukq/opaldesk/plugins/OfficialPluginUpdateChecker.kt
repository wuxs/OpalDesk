package io.github.lengsukq.opaldesk.plugins

import android.content.Context
import android.os.SystemClock
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.officialPluginState
import io.github.lengsukq.opaldesk.verifyOfficialPluginManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class OfficialPluginRelease(val version: Long, private val signedHeader: ByteArray?, val checkedAt: Long) {
    fun header(): ByteArray? = signedHeader?.copyOf()
}

/** Shared version discovery and operation ownership for both settings surfaces. */
internal object OfficialPluginUpdateChecker {
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private const val RETRY_INTERVAL_MS = 60_000L
    private val checkLock = Mutex()
    private val reminderLock = Mutex()
    private val operationLock = Mutex()
    private val releases = MutableStateFlow<Map<String, OfficialPluginRelease>>(emptyMap())
    val releaseFlow = releases.asStateFlow()
    private val active = MutableStateFlow<String?>(null)
    val activeOperation = active.asStateFlow()
    private var lastAutomaticCheck = -1L

    fun tryBeginOperation(id: String): Boolean {
        if (!operationLock.tryLock()) return false
        active.value = id
        return true
    }

    fun endOperation() {
        active.value = null
        operationLock.unlock()
    }

    suspend fun check(ctx: Context, id: String, force: Boolean = false): Long = checkLock.withLock {
        val now = SystemClock.elapsedRealtime()
        val previous = releases.value[id]
        val interval = if (previous?.version == OfficialPluginVersion.UNKNOWN) RETRY_INTERVAL_MS else CHECK_INTERVAL_MS
        if (!force && previous != null && now - previous.checkedAt < interval) return@withLock previous.version
        val latest = withContext(Dispatchers.IO) {
            try {
                val header = OfficialPluginDownloads.manifest(ctx, id)
                val version = BridgeClient.verifyOfficialPluginManifest(id, header)
                if (version in 1..OfficialPluginVersion.MAX_CODE) OfficialPluginRelease(version, header.copyOf(), now)
                else OfficialPluginRelease(OfficialPluginVersion.UNKNOWN, null, now)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                OfficialPluginRelease(if (e.message == "not_published") OfficialPluginVersion.NOT_PUBLISHED
                    else OfficialPluginVersion.UNKNOWN, null, now)
            }
        }
        releases.value = releases.value + (id to latest)
        latest.version
    }

    /** Foreground console reminder; only one prompt per verified version. */
    suspend fun automaticReminder(ctx: Context): List<String> = reminderLock.withLock {
        val now = SystemClock.elapsedRealtime()
        if (lastAutomaticCheck >= 0 && now - lastAutomaticCheck < CHECK_INTERVAL_MS) return@withLock emptyList()
        val state = withContext(Dispatchers.IO) { BridgeClient.officialPluginState() }
        val installed = OfficialPluginCatalog.entries.filter { it.supported(state) && it.version(state) > 0 }
        if (installed.isEmpty()) return@withLock emptyList()
        val prefs = ctx.getSharedPreferences("official_plugin_update_reminders", Context.MODE_PRIVATE)
        val updates = mutableListOf<String>()
        var failed = false
        for (descriptor in installed) {
            val id = descriptor.id
            val version = descriptor.version(state)
            val latest = check(ctx, id)
            if (latest == OfficialPluginVersion.UNKNOWN) failed = true
            if (OfficialPluginVersion.hasUpdate(version, latest) && prefs.getLong(id, 0) < latest) {
                updates.add(descriptor.title(ctx.resources.configuration.locales[0].language == "zh") + " " + OfficialPluginVersion.name(latest))
                prefs.edit().putLong(id, latest).apply()
            }
        }
        lastAutomaticCheck = if (failed) -1L else now
        updates
    }
}
