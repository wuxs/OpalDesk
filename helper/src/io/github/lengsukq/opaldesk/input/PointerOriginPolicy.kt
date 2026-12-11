package io.github.lengsukq.opaldesk.input

import android.view.InputDevice
import android.view.MotionEvent
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol

/**
 * Classifies the physical device behind a raw [MotionEvent] so the daemon can treat an external
 * mouse right-click differently from a hardware touchpad right-click.
 *
 * [classify] is a pure function over the numeric MotionEvent/InputDevice fields and is unit-tested
 * on the JVM. [resolve] only performs the Android `InputDevice` lookup.
 */
enum class PointerOrigin(val wireValue: Int) {
    UNKNOWN(BridgeProtocol.InputOrigin.UNKNOWN),
    EXTERNAL_MOUSE(BridgeProtocol.InputOrigin.EXTERNAL_MOUSE),
    HARDWARE_TOUCHPAD(BridgeProtocol.InputOrigin.HARDWARE_TOUCHPAD),
    SYNTHETIC_TOUCH(BridgeProtocol.InputOrigin.SYNTHETIC_TOUCH),
}

object PointerOriginPolicy {
    fun resolve(ev: MotionEvent): PointerOrigin {
        val deviceId = ev.deviceId
        if (deviceId <= 0) return PointerOrigin.SYNTHETIC_TOUCH
        if (ev.pointerCount > 0 && ev.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
            return PointerOrigin.UNKNOWN
        }
        val device = InputDevice.getDevice(deviceId) ?: return PointerOrigin.UNKNOWN
        return classify(
            source = ev.source,
            deviceSources = device.sources,
            isExternal = device.isExternal,
        )
    }

    /**
     * Pure classification:
     * - `SOURCE_TOUCHPAD` anywhere -> hardware touchpad (Pogo-Pin / BT / USB trackpad).
     * - `SOURCE_MOUSE` on an external device -> external mouse.
     * - `SOURCE_MOUSE` on a built-in device -> built-in touchpad (e.g. Xiaomi Touch).
     * - everything else -> unknown.
     */
    fun classify(source: Int, deviceSources: Int, isExternal: Boolean): PointerOrigin {
        val combined = source or deviceSources
        val hasTouchpad = (combined and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD
        if (hasTouchpad) return PointerOrigin.HARDWARE_TOUCHPAD
        val hasMouse = (combined and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
        if (!hasMouse) return PointerOrigin.UNKNOWN
        return if (isExternal) PointerOrigin.EXTERNAL_MOUSE else PointerOrigin.HARDWARE_TOUCHPAD
    }
}
