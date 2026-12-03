package io.github.lengsukq.opaldesk.external

import android.app.Activity
import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.WeakHashMap

/**
 * App-wide coordinator for the third mouse-target option ("自动切换").
 *
 * One instance (this object) owns one [MouseEdgeAutoPolicy] and one set of install points; windows
 * only *report* hardware-hover samples, they never keep their own switch state. That keeps the
 * single-in-flight / re-arm / tracked-side rules global, matching the daemon's global routing.
 *
 * Scope is deliberately bounded to OpalDesk's own windows on the built-in display and the active
 * **physical** external display session (Direct Extended or Presentation). Remote/peer cast sessions
 * are excluded, and no system-wide pointer tracking or extra permission is used anywhere.
 */
object MouseEdgeAutoController {
    private const val TAG = "OpalAutoEdge"

    /** 1-2 whole-screen logical pixels: a real boundary touch, not the 18dp hint band. */
    private const val TRIGGER_LOGICAL_BAND_PX = 2

    private val policy = MouseEdgeAutoPolicy()
    private val mainHandler = Handler(Looper.getMainLooper())
    /**
     * Live wrappers, each holding its own delegate. No `WeakHashMap<Window, Callback>`: a weak key
     * with a strong value capturing the Activity leaks it until the window is collected. The wrapper
     * is the only strong reference, and removing it drops both sides.
     */
    private val liveWrappers = Collections.synchronizedList(ArrayList<WindowWrapper>())

    /** One installed observer; restoring is conditional on still being the window's callback. */
    private class WindowWrapper(
        val window: Window,
        val delegate: Window.Callback,
        val hostTag: String,
    ) : Window.Callback by delegate {
        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
            MouseEdgeAutoController.onWrapperEvent(window, hostTag, event)
            return delegate.dispatchGenericMotionEvent(event)
        }

        fun restore() {
            if (window.callback === this) window.callback = delegate
        }
    }
    private var displayListenerRegistered = false
    private var flowsObserved = false

    /** Application context only; the wrapper must never capture an Activity. */
    @Volatile
    private var appContextRef: Context? = null
    private var lastSessionKey: String = ""
    private var lastDaemonConnected: Boolean = false

    /**
     * Owner token of the live physical session, used to prove the session is still the same one when
     * the queued switch reaches the worker. Captured from [ExternalTrackpadBridge] on publish/changes.
     */
    private var sessionOwnerToken: Any? = null

    /** True when auto switching is enabled, a physical session exists, and no remote cast is live. */
    private fun isActive(ctx: Context): Boolean {
        if (!AppPrefs.isMouseAutoEdgeEnabled(ctx)) return false
        if (BridgeClient.remoteStatusFlow.value.hasActiveDesktopCast) return false
        val session = ExternalTrackpadBridge.sessionFlow.value
        if (session.isRemoteCastDisplay || !session.isPhysicalActive) return false
        return session.displayId > Display.DEFAULT_DISPLAY
    }

    /**
     * True when the display pair this sample belongs to is actually part of the saved arrangement.
     * A connected-but-unarranged or just-unplugged display must not produce a switch.
     */
    private fun relevantLayout(ctx: Context): Pair<List<ArrangedDisplay>, Int>? {
        val session = ExternalTrackpadBridge.sessionFlow.value
        val extId = session.displayId
        if (!session.isPhysicalActive || extId <= Display.DEFAULT_DISPLAY) return null
        val saved = AppPrefs.getDisplayArrangement(ctx)
        val connected = readConnectedArrangementDisplays(ctx)
        val layout = DisplayArrangementPolicy.reconcile(saved, connected)
            .filter { it.displayId == Display.DEFAULT_DISPLAY || it.displayId == extId }
        if (layout.none { it.displayId == extId } || layout.none { it.displayId == Display.DEFAULT_DISPLAY }) {
            return null
        }
        return layout to extId
    }

    /** Installs observation once per window; delegating wrappers keep every existing behavior. */
    fun install(activity: Activity) {
        val displayId = activity.display?.displayId ?: Display.DEFAULT_DISPLAY
        installOnWindow(activity.window, activity.applicationContext, displayId, activity.javaClass.simpleName)
    }

    /**
     * Immediate invalidation sources (P2): a saved-layout edit, session change, remote-cast switch or
     * daemon disconnect must advance the epoch **now**, not on the next hover. A command already
     * queued in the worker is voided at the BridgeClient layer at the same moment, so it can never
     * route a stale session even if no further hover ever arrives.
     */
    private fun observeFlowsOnce(ctx: Context) {
        if (flowsObserved) return
        flowsObserved = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch {
            AppPrefs.displayArrangementFlow.collect { invalidate("saved arrangement changed") }
        }
        scope.launch {
            ExternalTrackpadBridge.sessionFlow.collect { invalidate("session changed") }
        }
        scope.launch {
            BridgeClient.remoteStatusFlow.collect { invalidate("remote status changed") }
        }
        scope.launch {
            BridgeClient.statusFlow.collect { status ->
                if (lastDaemonConnected && !status.connected) invalidate("daemon disconnected")
                lastDaemonConnected = status.connected
            }
        }
    }

    /**
     * For windows that are not activities (e.g. `ExternalMonitorPresentation`, or the standalone
     * `Dialog` fallback of the modal portal), the caller passes the window it owns plus the display
     * that window is currently attached to.
     *
     * The `displayId` here is only a fallback: each event re-reads the decor view's **current**
     * display, because a host window can move between displays (Direct Extended vs Display 0 host).
     */
    fun installOnWindow(window: Window?, ctx: Context?, displayId: Int, hostTag: String) {
        val win = window ?: return
        val appCtx = ctx?.applicationContext ?: return
        appContextRef = appCtx
        ensureDisplayListener(appCtx)
        observeFlowsOnce(appCtx)
        synchronized(liveWrappers) {
            val existing = liveWrappers.firstOrNull { it.window === win }
            if (existing != null) {
                // Still installed and still ours: keep it. If something replaced the callback,
                // re-install over the new delegate instead of silently losing observation.
                if (win.callback === existing) return
                liveWrappers.remove(existing)
            }
            val wrapper = WindowWrapper(win, win.callback, hostTag)
            liveWrappers.add(wrapper)
            win.callback = wrapper
        }
        OpalLogStore.i(TAG, "observer installed host=$hostTag fallbackDisplayId=$displayId")
    }

    private fun onWrapperEvent(window: Window, hostTag: String, event: MotionEvent) {
        val ctx = appContextRef ?: return
        onMotionEvent(ctx, window, hostTag, event)
    }

    /**
     * Resolves the real `Window` behind a Compose `Dialog` fallback by walking the decor view's
     * parent chain for a `DialogWindowProvider` (implemented by Compose's DialogWrapper).
     */
    fun findDialogWindow(view: android.view.View?): Window? {
        var parent: android.view.ViewParent? = view?.parent
        while (parent != null) {
            if (parent is androidx.compose.ui.window.DialogWindowProvider) {
                return runCatching { parent.window }.getOrNull()
            }
            parent = (parent as? android.view.View)?.parent
        }
        return null
    }

    /** Removes our wrapper when the owning window goes away, restoring the original callback. */
    fun uninstallFromWindow(window: Window?) {
        val win = window ?: return
        synchronized(liveWrappers) {
            val wrapper = liveWrappers.firstOrNull { it.window === win } ?: return
            liveWrappers.remove(wrapper)
            wrapper.restore()
        }
        OpalLogStore.i(TAG, "observer uninstalled")
    }

    /** Symmetric teardown for an activity/host: removes every wrapper whose delegate is that owner. */
    fun uninstallForOwner(owner: Any?) {
        if (owner == null) return
        synchronized(liveWrappers) {
            val owned = liveWrappers.filter { it.delegate === owner }
            owned.forEach {
                liveWrappers.remove(it)
                it.restore()
            }
        }
        OpalLogStore.i(TAG, "observer uninstalled for owner")
    }

    /**
     * Standalone modal `Dialog` fallback: its window is not reachable as a `Window.Callback`, but a
     * transparent child View receives the **real** `MotionEvent`. It goes through exactly the same
     * hardware filter and sample path as every other window (no synthetic samples).
     */
    fun onDialogWindowHover(ctx: Context?, displayId: Int, event: MotionEvent) {
        val appCtx = ctx?.applicationContext ?: return
        if (!admit(appCtx, displayId, event)) return
        syncSessionInvalidation()
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                val mapped = mapPoint(appCtx, displayId, event.rawX, event.rawY) ?: return
                policy.onEnter(displayId, mapped.first, mapped.second)
            }
            MotionEvent.ACTION_HOVER_EXIT -> policy.onExit(displayId)
            MotionEvent.ACTION_HOVER_MOVE ->
                observeSample(
                    appCtx, displayId, event.rawX, event.rawY, SystemClock.uptimeMillis(),
                    deviceId = event.deviceId,
                    deviceKey = hardwareMouseKey(event.deviceId),
                )
            else -> Unit
        }
    }

    /**
     * Selecting the auto option must not disturb a running automatic session: re-tapping the already
     * selected option keeps the tracked side and any queued request. Only the persisted flag matters.
     */
    fun onAutoOptionSelected(ctx: Context?) {
        OpalLogStore.i(TAG, "auto option selected (state preserved)")
    }

    /** Manual mouse-target selection (or auto toggle) always supersedes an in-flight switch. */
    fun onManualTargetSelection(ctx: Context?) {
        policy.onManualSelection()
        BridgeClient.invalidateAutoMouseTargetIntentsNow()
        BridgeClient.beginAutoRequest()
        OpalLogStore.i(TAG, "manual selection -> epoch=${policy.epoch} pending cleared")
    }

    /** Explicit invalidation, also used when a host window goes away. */
    fun invalidate(reason: String) {
        policy.invalidate()
        // Also void anything already queued in the worker but not yet sent: a detached session must
        // never route. Manual intents and reconnect replay are intentionally untouched.
        BridgeClient.invalidateAutoMouseTargetIntentsNow()
        BridgeClient.beginAutoRequest() // invalidate the not-yet-started request too
        OpalLogStore.i(TAG, "invalidate reason=$reason epoch=${policy.epoch}")
    }

    fun detachWindow(displayId: Int, reason: String) {
        // The policy reports whether this detach actually hit a pending/recovery endpoint, computed
        // before it clears state. Only then is the queued (not yet sent) automatic command voided;
        // an unrelated window's detach must leave a live request alone.
        val matched = policy.onWindowDetached(displayId)
        if (matched) {
            BridgeClient.invalidateAutoMouseTargetIntentsNow()
            BridgeClient.beginAutoRequest()
        }
        OpalLogStore.i(TAG, "window detached displayId=$displayId reason=$reason matched=$matched")
    }

    /**
     * The one gate every entry point must pass before writing anything into the policy:
     * hardware identity, auto enabled, no remote/peer cast, and the display being either the built-in
     * panel or the session's current **physical** external display.
     */
    private fun admit(ctx: Context, displayId: Int, event: MotionEvent): Boolean {
        if (!isEligibleHardwareHover(event)) return false
        return admitDisplay(ctx, displayId)
    }

    private fun admitDisplay(ctx: Context, displayId: Int): Boolean {
        if (!isActive(ctx)) return false
        val (layout, extId) = relevantLayout(ctx) ?: return false
        if (displayId != Display.DEFAULT_DISPLAY && displayId != extId) return false
        return layout.any { it.displayId == displayId }
    }

    private fun onMotionEvent(ctx: Context, window: Window, hostTag: String, event: MotionEvent) {
        if (!isEligibleHardwareHover(event)) return
        // The decor view knows the display it is currently attached to; the install-time id can be
        // stale after a host moves between the external display and Display 0.
        val currentDisplayId = runCatching { window.decorView.display?.displayId }.getOrNull()
            ?: Display.DEFAULT_DISPLAY
        // Enter/exit/move must all pass the same gate; otherwise a stale window can still clear or
        // seed the tracked baseline of an unrelated session.
        if (!admit(ctx, currentDisplayId, event)) return
        // Session invalidation must run before ENTER as well; otherwise a stale manual ENTER from an
        // old window can seed the tracked side for a different session.
        syncSessionInvalidation()

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                val mapped = mapPoint(ctx, currentDisplayId, event.rawX, event.rawY) ?: return
                policy.onEnter(currentDisplayId, mapped.first, mapped.second)
                return
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                // Scoped: a stale source window's EXIT must not wipe the target's baseline/armed.
                policy.onExit(currentDisplayId)
                return
            }
            MotionEvent.ACTION_HOVER_MOVE -> Unit
            else -> return
        }
        observeSample(
            ctx, currentDisplayId, event.rawX, event.rawY, SystemClock.uptimeMillis(),
            deviceId = event.deviceId,
            deviceKey = hardwareMouseKey(event.deviceId),
        )
    }

    private fun observeSample(
        ctx: Context,
        displayId: Int,
        rawX: Float,
        rawY: Float,
        nowMs: Long,
        deviceId: Int = MouseEdgeAutoPolicy.UNKNOWN_DEVICE_ID,
        deviceKey: String = MouseEdgeAutoPolicy.UNKNOWN_DEVICE_KEY,
    ) {
        if (!admitDisplay(ctx, displayId)) return
        syncSessionInvalidation()
        val (layout, _) = relevantLayout(ctx) ?: return

        val extent = displayPixelExtent(ctx, displayId) ?: return
        // Single authority: the policy converts raw -> saved desktop and decides interior/edge with
        // its own trigger band. Never pre-classify with a second, differently scaled band.
        val decision = policy.onRawSample(
            layout = layout,
            displayId = displayId,
            rawX = rawX,
            rawY = rawY,
            logicalWidth = extent.first,
            logicalHeight = extent.second,
            nowMs = nowMs,
            isHardwareMouseHover = true,
            deviceId = deviceId,
            deviceKey = deviceKey,
        )
        when (decision) {
            is MouseEdgeAutoDecision.Switch -> {
                OpalLogStore.i(
                    TAG,
                    "edge trigger from=$displayId to=${decision.targetDisplayId} " +
                        "rawX=$rawX rawY=$rawY extent=${extent.first}x${extent.second} req=${decision.requestId}",
                )
                executeSwitch(ctx, from = displayId, to = decision.targetDisplayId, requestId = decision.requestId)
            }
            MouseEdgeAutoDecision.Ignored -> Unit
        }
    }

    private fun mapPoint(ctx: Context, displayId: Int, rawX: Float, rawY: Float): Pair<Int, Int>? {
        val extent = displayPixelExtent(ctx, displayId) ?: return null
        val (layout, _) = relevantLayout(ctx) ?: return null
        val active = layout.firstOrNull { it.displayId == displayId } ?: return null
        return MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(active, rawX, rawY, extent.first, extent.second)
    }

    private fun syncSessionInvalidation() {
        val session = ExternalTrackpadBridge.sessionFlow.value
        val sessionKey = "${session.mode}:${session.displayId}:${session.isRemoteCastDisplay}"
        if (sessionKey != lastSessionKey) {
            lastSessionKey = sessionKey
            policy.invalidate()
        }
        sessionOwnerToken = ExternalTrackpadBridge.currentOwner()
        val connected = BridgeClient.statusFlow.value.connected
        if (lastDaemonConnected && !connected) {
            policy.invalidate()
            OpalLogStore.i(TAG, "daemon disconnected -> invalidate")
        }
        lastDaemonConnected = connected
    }

    private fun executeSwitch(ctx: Context, from: Int, to: Int, requestId: Long) {
        val toExternal = to != Display.DEFAULT_DISPLAY
        val mode = if (toExternal) {
            BridgeProtocol.MouseTarget.EXTERNAL
        } else {
            BridgeProtocol.MouseTarget.LOCAL
        }
        // Both directions carry the real physical external display id (>0) so the daemon keeps
        // `observedExternalDisplayId` set; LOCAL then legitimately returns count 0.
        val externalDisplayId = if (toExternal) to else from
        if (externalDisplayId <= Display.DEFAULT_DISPLAY) {
            policy.onSwitchFailed(requestId)
            return
        }
        val session = ExternalTrackpadBridge.sessionFlow.value
        // Claim the auto-request slot now: a later invalidate/timeout/manual selection bumps it, so
        // this queued command is refused in the worker even if it has not started yet.
        val autoRequestId = BridgeClient.beginAutoRequest()
        val validity = BridgeClient.AutoEdgeValidity(
            ownerToken = sessionOwnerToken,
            externalDisplayId = externalDisplayId,
            epoch = policy.epoch,
            requestId = autoRequestId,
            deadlineUptimeMs = policy.pendingDeadlineMs() ?: Long.MAX_VALUE,
            currentEpoch = { policy.epoch },
        )
        BridgeClient.setAutoMouseTargetAsync(mode, externalDisplayId, validity) { result ->
            mainHandler.post {
                when (result) {
                    is BridgeClient.MouseTargetResult.Acknowledged -> {
                        policy.onSwitchAccepted(requestId)
                        OpalLogStore.i(
                            TAG,
                            "switch accepted req=$requestId mode=$mode extId=$externalDisplayId bound=${result.boundMouseCount}",
                        )
                    }
                    BridgeClient.MouseTargetResult.Unavailable,
                    BridgeClient.MouseTargetResult.Stale,
                    -> {
                        policy.onSwitchFailed(requestId)
                        OpalLogStore.w(TAG, "switch not applied req=$requestId result=$result")
                    }
                }
            }
        }
    }

    private fun ensureDisplayListener(ctx: Context) {
        if (displayListenerRegistered) return
        val manager = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = invalidate("display added $displayId")
            override fun onDisplayRemoved(displayId: Int) = invalidate("display removed $displayId")
            override fun onDisplayChanged(displayId: Int) = invalidate("display changed $displayId")
        }
        runCatching { manager.registerDisplayListener(listener, mainHandler) }
            .onSuccess { displayListenerRegistered = true }
    }

    @Suppress("DEPRECATION")
    private fun displayPixelExtent(ctx: Context, displayId: Int): Pair<Int, Int>? {
        val manager = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return null
        val display = manager.getDisplay(displayId) ?: return null
        val point = Point()
        display.getRealSize(point)
        if (point.x <= 0 || point.y <= 0) {
            display.getSize(point)
        }
        if (point.x <= 0 || point.y <= 0) return null
        return point.x to point.y
    }

    /**
     * Only real hardware **absolute** mouse hover with no buttons can drive a switch.
     *
     * Rejected: touch/stylus, synthetic trackpad injection (deviceId <= 0 or virtual descriptor), the
     * virtual UHID devices this project itself creates, relative-only mice (no absolute display
     * position), and any press/drag sample.
     */
    private fun isEligibleHardwareHover(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_HOVER_MOVE &&
            action != MotionEvent.ACTION_HOVER_ENTER &&
            action != MotionEvent.ACTION_HOVER_EXIT
        ) {
            return false
        }
        if (event.deviceId <= 0) return false
        if (event.buttonState != 0) return false
        if (event.pointerCount != 1) return false
        val source = event.source
        if ((source and InputDevice.SOURCE_MOUSE) != InputDevice.SOURCE_MOUSE) return false
        if ((source and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE) return false
        if (event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) return false
        val device = InputDevice.getDevice(event.deviceId) ?: return false
        if (isVirtualDevice(device)) return false
        val descriptor = device.descriptor.orEmpty()
        if (descriptor.startsWith("virtual:")) return false
        if (device.name.orEmpty().contains("OpalDesk", ignoreCase = true)) return false
        return true
    }

    /**
     * Stable physical-mouse identity. `InputDevice.getId()` changes when the daemon rebinds the same
     * device, so the descriptor (which encodes vendor/product/unique id) is the comparable key.
     */
    private fun hardwareMouseKey(deviceId: Int): String {
        if (deviceId <= 0) return MouseEdgeAutoPolicy.UNKNOWN_DEVICE_KEY
        val device = InputDevice.getDevice(deviceId) ?: return MouseEdgeAutoPolicy.UNKNOWN_DEVICE_KEY
        val descriptor = device.descriptor.orEmpty()
        if (descriptor.isNotEmpty()) return descriptor
        return "${device.vendorId}:${device.productId}:${device.name.orEmpty()}"
    }

    /**
     * `InputDevice.isVirtual()` is not part of the public SDK surface on every level, so probe it
     * reflectively and treat a failure as "not virtual" (other filters still apply).
     */
    private fun isVirtualDevice(device: InputDevice): Boolean {
        val viaReflection = runCatching {
            InputDevice::class.java.getMethod("isVirtual").invoke(device) as? Boolean
        }.getOrNull()
        return viaReflection ?: false
    }

    /** Read-only status for UI copy / diagnostics: whether a physical external session exists. */
    fun hasPhysicalSession(): Boolean {
        val session = ExternalTrackpadBridge.sessionFlow.value
        return session.isPhysicalActive && session.displayId > Display.DEFAULT_DISPLAY
    }

    /** Convenience read for UI copy / diagnostics. */
    fun isEnabled(ctx: Context): Boolean = AppPrefs.isMouseAutoEdgeEnabled(ctx)
}
