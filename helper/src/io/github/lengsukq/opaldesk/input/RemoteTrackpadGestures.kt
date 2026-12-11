package io.github.lengsukq.opaldesk.input

import android.os.SystemClock
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.injectRemoteTrackpadChord
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.protocol.CompositorGeometry
import io.github.lengsukq.opaldesk.ui.WorkstationKeyDispatcher

/** HyperOS 手势语义不变；默认采用 Linux/XFCE 常见快捷键，允许按窗口覆盖。 */
internal enum class RemoteTrackpadGesture(val defaultShortcutText: String) {
    LEFT("Alt+Shift+Tab"), RIGHT("Alt+Tab"), HOME("Ctrl+Alt+D"),
    RECENTS("Alt+Tab"), SCREENSHOT("Print");

    val defaultShortcut: RemoteTrackpadShortcut
        get() = requireNotNull(RemoteTrackpadShortcut.parse(defaultShortcutText))

    fun resolveShortcut(override: String?): RemoteTrackpadShortcut =
        override?.let(RemoteTrackpadShortcut::parse) ?: defaultShortcut

    companion object {
        fun fromWire(value: String?): RemoteTrackpadGesture? = entries.firstOrNull { it.name == value }

        /** 只保留与默认值不同的合法组合，旧配置自然使用新默认值。 */
        fun normalizeOverrides(raw: Map<String, String>): Map<String, String> = buildMap {
            for ((action, text) in raw) {
                val gesture = fromWire(action) ?: continue
                val shortcut = RemoteTrackpadShortcut.parse(text) ?: continue
                if (shortcut.text != gesture.defaultShortcut.text) put(gesture.name, shortcut.text)
            }
        }
    }
}

internal data class RemoteGestureKey(val action: Int, val keyCode: Int, val metaState: Int)

internal object RemoteTrackpadGestures {
    fun handle(displayId: Int, windowId: Int, x: Float, y: Float, action: String?, uptimeMs: Long): Boolean {
        val gesture = RemoteTrackpadGesture.fromWire(action) ?: return false
        if (SystemClock.uptimeMillis() - uptimeMs !in 0L..500L || !x.isFinite() || !y.isFinite()) return false
        val session = ExternalTrackpadBridge.sessionFlow.value
        if (!session.isPhysicalActive || session.displayId != displayId || session.widthPx <= 0 || session.heightPx <= 0) return false
        if (WorkstationKeyDispatcher.hasActiveLocalOverlay()) return false
        val scene = BridgeClient.sceneFlow.value
        val win = scene.windows.firstOrNull { it.windowId == windowId && it.focused && it.isLive } ?: return false
        val profile = ProfileConfigStore.workingConfig
        if (!profile.remoteTrackpadGesturesFor(win.pkg) || profile.remoteTrackpadShortcutFor(win.pkg, gesture).isDisabled) return false
        val cx = x * scene.canvasWidth / session.widthPx
        val cy = y * scene.canvasHeight / session.heightPx
        val header = if (win.isFullscreen) 0f else CompositorGeometry.HEADER_HEIGHT_DP * (scene.canvasDpi / 160f)
        if (cx < win.frame.left || cx >= win.frame.right || cy < win.frame.top + header || cy >= win.frame.bottom) return false
        if (CompositorGeometry.isPointOccludedByHigherWindow(win, cx, cy, scene.visibleWindows)) return false
        BridgeClient.injectRemoteTrackpadChord(windowId, win.displayId, gesture, uptimeMs)
        OpalLogStore.i("TrackpadGesture", "远程三指手势=${gesture.name} 窗口=$windowId")
        return true
    }
}
