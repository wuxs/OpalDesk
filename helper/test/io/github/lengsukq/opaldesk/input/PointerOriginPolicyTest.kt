package io.github.lengsukq.opaldesk.input

import android.view.InputDevice
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import org.junit.Assert.assertEquals
import org.junit.Test

class PointerOriginPolicyTest {

    @Test
    fun externalMouseIsClassifiedAsExternalMouse() {
        assertEquals(
            PointerOrigin.EXTERNAL_MOUSE,
            PointerOriginPolicy.classify(
                source = InputDevice.SOURCE_MOUSE,
                deviceSources = InputDevice.SOURCE_MOUSE,
                isExternal = true,
            ),
        )
    }

    @Test
    fun touchpadSourceWinsEvenWhenExternal() {
        assertEquals(
            PointerOrigin.HARDWARE_TOUCHPAD,
            PointerOriginPolicy.classify(
                source = InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHPAD,
                deviceSources = InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_TOUCHPAD,
                isExternal = true,
            ),
        )
    }

    @Test
    fun builtInMouseWithoutExternalFlagIsTreatedAsTouchpad() {
        assertEquals(
            PointerOrigin.HARDWARE_TOUCHPAD,
            PointerOriginPolicy.classify(
                source = InputDevice.SOURCE_MOUSE,
                deviceSources = InputDevice.SOURCE_MOUSE,
                isExternal = false,
            ),
        )
    }

    @Test
    fun touchscreenOnlyIsUnknown() {
        assertEquals(
            PointerOrigin.UNKNOWN,
            PointerOriginPolicy.classify(
                source = InputDevice.SOURCE_TOUCHSCREEN,
                deviceSources = InputDevice.SOURCE_TOUCHSCREEN,
                isExternal = true,
            ),
        )
    }

    @Test
    fun wireValuesMatchProtocol() {
        assertEquals(BridgeProtocol.InputOrigin.UNKNOWN, PointerOrigin.UNKNOWN.wireValue)
        assertEquals(BridgeProtocol.InputOrigin.EXTERNAL_MOUSE, PointerOrigin.EXTERNAL_MOUSE.wireValue)
        assertEquals(BridgeProtocol.InputOrigin.HARDWARE_TOUCHPAD, PointerOrigin.HARDWARE_TOUCHPAD.wireValue)
        assertEquals(BridgeProtocol.InputOrigin.SYNTHETIC_TOUCH, PointerOrigin.SYNTHETIC_TOUCH.wireValue)
    }
}
