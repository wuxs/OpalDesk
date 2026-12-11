package io.github.lengsukq.opaldesk.daemon.input;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.lengsukq.opaldesk.daemon.ipc.BridgeProtocol;

import org.junit.Test;

/**
 * Right-click behavior split between a real external mouse (long-press fallback on the cursorless
 * UHID backend) and a hardware touchpad / legacy caller (historical Back mapping).
 */
public class SecondaryClickOriginPolicyTest {

    @Test
    public void externalMouseSecondaryClickMapsToLongPress() {
        assertTrue(MouseRoutingPolicy.shouldMapSecondaryClickToLongPress(
                BridgeProtocol.INPUT_ORIGIN_EXTERNAL_MOUSE));
    }

    @Test
    public void hardwareTouchpadKeepsBackBehavior() {
        assertFalse(MouseRoutingPolicy.shouldMapSecondaryClickToLongPress(
                BridgeProtocol.INPUT_ORIGIN_HARDWARE_TOUCHPAD));
    }

    @Test
    public void syntheticTouchKeepsBackBehavior() {
        assertFalse(MouseRoutingPolicy.shouldMapSecondaryClickToLongPress(
                BridgeProtocol.INPUT_ORIGIN_SYNTHETIC_TOUCH));
    }

    @Test
    public void unknownLegacyCallerKeepsBackBehavior() {
        assertFalse(MouseRoutingPolicy.shouldMapSecondaryClickToLongPress(
                BridgeProtocol.INPUT_ORIGIN_UNKNOWN));
    }
}
