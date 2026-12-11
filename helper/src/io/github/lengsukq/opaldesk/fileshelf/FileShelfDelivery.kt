package io.github.lengsukq.opaldesk.fileshelf

import android.app.ActivityOptions
import android.app.ActivityManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.CompositorWindow

internal object FileShelfDelivery {
    enum class Result { REQUESTED, TARGET_CHANGED, NOT_ALLOWED, UNAVAILABLE, UNVERIFIED }

    fun isEligible(window: CompositorWindow): Boolean =
        window.isLive && !window.isMinimized && window.displayId > 0 && window.taskId > 0 &&
            window.userId == Process.myUid() / 100000

    private fun intent(items: List<ShelfFile>): Intent? {
        if (items.isEmpty() || items.any { it.uri.scheme != "content" }) return null
        val uris = items.map { it.uri }
        return Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = FileShelfPolicy.shareMime(items.map { it.mime })
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.single())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = ClipData.newRawUri(items.first().name, uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun share(ctx: Context, items: List<ShelfFile>): Boolean {
        val request = intent(items) ?: return false
        return runCatching {
            ctx.startActivity(Intent.createChooser(request, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    /** Verify the live identity again; never silently redirect a targeted drop to another display. */
    private fun sameTarget(live: CompositorWindow, target: CompositorWindow) =
        isEligible(live) && live.displayId == target.displayId && live.pkg == target.pkg &&
            live.userId == target.userId && live.taskId == target.taskId && live.windowId == target.windowId &&
            live.displayUniqueId == target.displayUniqueId

    suspend fun readable(ctx: Context, items: List<ShelfFile>): Boolean = withContext(Dispatchers.IO) {
        items.isNotEmpty() && items.all { item ->
            runCatching { ctx.contentResolver.openFileDescriptor(item.uri, "r")?.use { true } ?: false }
                .getOrDefault(false)
        }
    }

    suspend fun shareTo(ctx: Context, target: CompositorWindow, items: List<ShelfFile>): Result {
        withContext(Dispatchers.IO) { BridgeClient.holdResourceReclaim(20_000) }
        if (!readable(ctx, items)) return Result.UNAVAILABLE
        val snapshot = withContext(Dispatchers.IO) { BridgeClient.refreshSceneSnapshot() }
        val live = snapshot.windows.firstOrNull { it.windowId == target.windowId }
            ?: return Result.TARGET_CHANGED
        if (!BridgeClient.statusFlow.value.connected || !sameTarget(live, target)) return Result.TARGET_CHANGED
        val request = intent(items)?.setPackage(live.pkg) ?: return Result.UNAVAILABLE
        val dispatched = runCatching {
            val manager = ctx.getSystemService(ActivityManager::class.java) ?: return Result.NOT_ALLOWED
            if (!manager.isActivityStartAllowedOnDisplay(ctx, live.displayId, request)) return Result.NOT_ALLOWED
            ctx.startActivity(request, ActivityOptions.makeBasic().setLaunchDisplayId(live.displayId).toBundle())
            true
        }.getOrDefault(false)
        if (!dispatched) return Result.NOT_ALLOWED
        val after = withContext(Dispatchers.IO) { BridgeClient.refreshSceneSnapshot() }
        return if (BridgeClient.statusFlow.value.connected && after.windows.any { sameTarget(it, target) })
            Result.REQUESTED else Result.UNVERIFIED
    }
}
