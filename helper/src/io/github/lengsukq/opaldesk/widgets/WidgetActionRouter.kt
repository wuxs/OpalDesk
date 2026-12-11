package io.github.lengsukq.opaldesk.widgets

import android.app.ActivityOptions
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.widget.Toast
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.writeDesktopGrant
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import kotlinx.coroutines.*

/** The RemoteViews inflation context delegates startIntentSender to this wrapper.
 *  Preserve the original token, fill-in intent, flags and options; no app-side hidden API. */
internal class WidgetActionRouter(
    private val host: Context,
    private val providerPackage: String,
    private val providerUser: UserHandle,
) : ContextWrapper(host) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main.immediate)
    private var active = true
    var editing = false
    // Accepted clicks may finish after opening a fullscreen window unmounts the desktop.
    // The coroutine is bounded by the launch wait and owns no persistent listener.
    fun dispose() { active = false; job.complete() }

    override fun startIntentSender(intent: IntentSender, fillInIntent: Intent?, flagsMask: Int,
                                   flagsValues: Int, extraFlags: Int) {
        startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, null)
    }

    override fun startIntentSender(
        intent: IntentSender, fillInIntent: Intent?, flagsMask: Int,
        flagsValues: Int, extraFlags: Int, options: Bundle?,
    ) {
        if (!active || editing) return
        // Only route a provider's own activity actions in the current Android user.
        // Cross-package and cross-profile actions remain standard Android operations.
        val sameProvider = runCatching {
            intent.creatorPackage == providerPackage && intent.creatorUserHandle == providerUser &&
                providerUser == Process.myUserHandle()
        }.getOrDefault(false)
        if (!sameProvider || !BridgeClient.isBinderAliveFast()) {
            super.startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, options)
            return
        }
        val payload = fillInIntent?.let(::Intent)
        val originalOptions = options?.let(::Bundle)
        val grant = DesktopSessionCoordinator.commandGrant()
        if (grant == null || !DesktopSessionCoordinator.isCurrent(grant)) return
        scope.launch {
            try {
                val binder = BridgeClient.currentBinderIdentity()
                val id = withContext(Dispatchers.IO) {
                    val service = BridgeClient.getService()
                    if (service == null || service !== binder || !DesktopSessionCoordinator.isCurrent(grant)) return@withContext -1
                    BridgeClient.transact(service, BridgeProtocol.Tx.PREPARE_WIDGET_ACTION, false,
                        { parcel ->
                            parcel.writeDesktopGrant(grant)
                            parcel.writeString(providerPackage)
                            parcel.writeInt(1)
                            intent.writeToParcel(parcel, 0)
                        }, { it.readInt() }) ?: -1
                }
                if (!DesktopSessionCoordinator.isCurrent(grant)) return@launch
                if (!DesktopSessionCoordinator.isCurrent(grant)) return@launch
                if (!DesktopSessionCoordinator.isCurrent(grant)) return@launch
                if (id <= 0 || BridgeClient.currentBinderIdentity() !== binder) {
                    dispatch(intent, payload, flagsMask, flagsValues, extraFlags, originalOptions)
                    return@launch
                }
                val userId = Process.myUid() / 100000
                val target = withContext(Dispatchers.IO) {
                    if (BridgeClient.currentBinderIdentity() !== binder || !DesktopSessionCoordinator.isCurrent(grant)) return@withContext null
                    BridgeClient.holdResourceReclaim(20_000)
                    if (BridgeClient.currentBinderIdentity() !== binder) return@withContext null
                    withTimeoutOrNull(3500) {
                        while (BridgeClient.currentBinderIdentity() === binder && DesktopSessionCoordinator.isCurrent(grant)) {
                            val window = BridgeClient.refreshSceneSnapshot().windows.firstOrNull { it.windowId == id }
                            if (window != null && eligible(window, providerPackage, userId)) return@withTimeoutOrNull window
                            delay(100)
                        }
                        null
                    }
                }
                if (target == null || BridgeClient.currentBinderIdentity() !== binder) {
                    // No action has been sent yet: keep the standard behavior.
                    dispatch(intent, payload, flagsMask, flagsValues, extraFlags, originalOptions)
                    return@launch
                }
                val verified = withContext(Dispatchers.IO) {
                    BridgeClient.currentBinderIdentity() === binder && DesktopSessionCoordinator.isCurrent(grant) &&
                        BridgeClient.refreshSceneSnapshot().windows.any { sameWindow(it, target) }
                }
                if (!verified || BridgeClient.currentBinderIdentity() !== binder) {
                    dispatch(intent, payload, flagsMask, flagsValues, extraFlags, originalOptions)
                    return@launch
                }
                // Override only the destination display. Preserve original launch metadata.
                val routed = Bundle(originalOptions ?: Bundle()).apply {
                    putAll(ActivityOptions.makeBasic().setLaunchDisplayId(target.displayId).toBundle())
                }
                dispatch(intent, payload, flagsMask, flagsValues, extraFlags, routed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never retry an already attempted PendingIntent: it may be one-shot.
                showFailure()
            }
        }
    }

    private fun dispatch(intent: IntentSender, payload: Intent?, mask: Int, values: Int, extra: Int, options: Bundle?) {
        host.startIntentSender(intent, payload, mask, values, extra, options)
    }

    private fun showFailure() {
        OpalLogStore.w("Widget", "Widget activity launch unavailable")
        Toast.makeText(host, if (host.resources.configuration.locales[0].language == "zh")
            "暂时无法打开小组件操作" else "Unable to open widget action", Toast.LENGTH_SHORT).show()
    }

    companion object {
        internal fun eligible(window: CompositorWindow, pkg: String, userId: Int): Boolean =
            window.isLive && window.displayUniqueId.isNotBlank() &&
                ((window.taskVerified && window.taskId > 0) || window.widgetActionPending) &&
                window.pkg == pkg && window.userId == userId

        internal fun sameWindow(live: CompositorWindow, expected: CompositorWindow): Boolean =
            eligible(live, expected.pkg, expected.userId) &&
                live.windowId == expected.windowId &&
                (if (expected.taskVerified) live.taskVerified && live.taskId == expected.taskId else live.widgetActionPending) &&
                live.displayId == expected.displayId && live.displayUniqueId == expected.displayUniqueId
    }
}
