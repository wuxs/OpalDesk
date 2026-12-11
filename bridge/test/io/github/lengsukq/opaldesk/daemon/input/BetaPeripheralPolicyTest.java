package io.github.lengsukq.opaldesk.daemon.input;

import android.view.InputDevice;
import org.junit.Test;
import static org.junit.Assert.*;
import static io.github.lengsukq.opaldesk.daemon.input.BetaPeripheralPolicy.Kind.*;

public class BetaPeripheralPolicyTest {
    @Test public void nativeModeTrustsSourceMasksWithoutAxisOrBrandRequirements() {
        assertEquals(TABLET, BetaPeripheralPolicy.classify("Unknown HID", InputDevice.SOURCE_STYLUS | InputDevice.SOURCE_TOUCHSCREEN, 0, false, true));
        assertEquals(TOUCHSCREEN, BetaPeripheralPolicy.classify("Panel", InputDevice.SOURCE_TOUCHSCREEN, 0, false, true));
        assertEquals(OTHER, BetaPeripheralPolicy.classify("Unknown", 0, 0, false, true));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Built-in", InputDevice.SOURCE_STYLUS, 0, false, false));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Virtual", InputDevice.SOURCE_STYLUS, 0, true, true));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Mouse", InputDevice.SOURCE_MOUSE | InputDevice.SOURCE_STYLUS, 0, false, true));
        assertEquals(5, BetaPeripheralPolicy.desiredTarget(TABLET, true, 5, 8, true, false));
        assertEquals(-1, BetaPeripheralPolicy.desiredTarget(TABLET, true, 5, 8, false, true));
        assertEquals(5, BetaPeripheralPolicy.desiredTarget(TOUCHSCREEN, true, 5, 8, false, true));
        assertEquals(-1, BetaPeripheralPolicy.desiredTarget(TOUCHSCREEN, true, 5, 8, true, false));
        assertEquals(-1, BetaPeripheralPolicy.desiredTarget(TABLET, true, -1, 8, true, true));
    }

    @Test public void compositeUsesSingleTargetAndPreservesLegacyMode() {
        assertEquals(5, NativePeripheralCapabilities.compositeTarget(true, true, true, false, true, false, 5, 0));
        assertEquals(0, NativePeripheralCapabilities.compositeTarget(true, true, true, false, false, true, 5, 5));
        assertEquals(5, NativePeripheralCapabilities.compositeTarget(true, false, true, false, false, true, 5, 0));
        assertEquals(0, NativePeripheralCapabilities.compositeTarget(false, true, true, false, true, true, 5, 0));
        assertEquals(0, NativePeripheralCapabilities.compositeTarget(true, true, true, true, true, true, 5, 0));
        assertEquals(0, NativePeripheralCapabilities.compositeTarget(true, true, true, false, true, true, -1, 0));
    }
    @Test public void acceptsExternalCapabilitiesButPreservesExistingOwners() {
        assertEquals(TABLET, BetaPeripheralPolicy.classify("Tablet", InputDevice.SOURCE_STYLUS, 0, false, true));
        assertEquals(GAMEPAD, BetaPeripheralPolicy.classify("Pad", InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK, 1, false, true));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Built-in pen", InputDevice.SOURCE_STYLUS, 0, false, false));
        assertEquals(TABLET, BetaPeripheralPolicy.classify("Pen buttons", InputDevice.SOURCE_STYLUS, 0, false, true));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Hybrid", InputDevice.SOURCE_STYLUS | InputDevice.SOURCE_MOUSE, 0, false, true));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Keyboard", InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_KEYBOARD, InputDevice.KEYBOARD_TYPE_ALPHABETIC, false, true));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Virtual", InputDevice.SOURCE_GAMEPAD, 0, true, true));
        assertEquals(TOUCHSCREEN, BetaPeripheralPolicy.classify("Touchscreen", InputDevice.SOURCE_TOUCHSCREEN, 0, false, true));
        assertEquals(NONE, BetaPeripheralPolicy.classify("Mouse", InputDevice.SOURCE_MOUSE, 0, false, true));
    }

    @Test public void staleLifecycleSnapshotsCannotReactivateAClosedSession() {
        assertTrue(BetaPeripheralPolicy.acceptsSnapshot(100, 101));
        assertFalse(BetaPeripheralPolicy.acceptsSnapshot(101, 100));
        assertFalse(BetaPeripheralPolicy.acceptsSnapshot(101, 101));
    }

    @Test public void targetNeverUsesHostDisplayAndRequiresActiveDex() {
        for (BetaPeripheralPolicy.Kind kind : BetaPeripheralPolicy.Kind.values()) {
            assertEquals(-1, BetaPeripheralPolicy.desiredTarget(kind, false, 5, 8, true, true));
        }
        assertEquals(5, BetaPeripheralPolicy.desiredTarget(TABLET, true, 5, 8, true, true));
        assertEquals(-1, BetaPeripheralPolicy.desiredTarget(TABLET, true, 0, 8, true, true));
        assertEquals(8, BetaPeripheralPolicy.desiredTarget(GAMEPAD, true, 5, 8, true, true));
        assertEquals(-1, BetaPeripheralPolicy.desiredTarget(GAMEPAD, true, 5, 0, true, true));
        assertEquals(-1, BetaPeripheralPolicy.desiredTarget(NONE, true, 5, 8, true, true));
        assertEquals(5, BetaPeripheralPolicy.desiredTarget(OTHER, true, 5, 8, true, true));
        assertTrue(BetaPeripheralPolicy.validDescriptor("ab12cd34"));
        assertFalse(BetaPeripheralPolicy.validDescriptor("a\nb"));
    }

    @Test public void neverOverwritesExistingExternalAssociation() {
        assertTrue(BetaPeripheralPolicy.canBind(-1));
        assertTrue(BetaPeripheralPolicy.canBind(0));
        assertFalse(BetaPeripheralPolicy.canBind(8));
        assertFalse(BetaPeripheralPolicy.canBind(null));
    }

    @Test public void listeningRequiresExplicitOptInAndActiveDex() {
        assertFalse(BetaPeripheralPolicy.shouldListen(false, false));
        assertFalse(BetaPeripheralPolicy.shouldListen(false, true));
        assertFalse(BetaPeripheralPolicy.shouldListen(true, false));
        assertTrue(BetaPeripheralPolicy.shouldListen(true, true));
    }
}
