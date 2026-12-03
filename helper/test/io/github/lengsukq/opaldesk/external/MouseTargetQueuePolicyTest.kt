package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Timing regressions from the P1 review: the serialized mouse-target queue must not let pin
 * lifecycle and target selection cancel each other, must validate an automatic switch at send time,
 * must not replay automatic intent, and must only release routing for the live owner.
 */
class MouseTargetQueuePolicyTest {
    private val manual = MouseTargetQueuePolicy.IntentKind.MANUAL_TARGET
    private val auto = MouseTargetQueuePolicy.IntentKind.AUTO_TARGET
    private val pin = MouseTargetQueuePolicy.IntentKind.PIN_LIFECYCLE

    @Test
    fun pinLifecycleIsNeverDroppedByTargetIntentGeneration() {
        // DesktopActivity.onPause may fire right after a SET was queued. The UNPIN must still run,
        // and the queued SET must not be cancelled by it either (separate domains, serial order).
        assertTrue(MouseTargetQueuePolicy.shouldSend(pin, generationCurrent = false, autoValiditySatisfied = false))
        assertTrue(MouseTargetQueuePolicy.shouldSend(pin, generationCurrent = true, autoValiditySatisfied = true))
        assertTrue(MouseTargetQueuePolicy.shouldSend(manual, generationCurrent = true, autoValiditySatisfied = false))
        assertTrue(MouseTargetQueuePolicy.shouldSend(auto, generationCurrent = true, autoValiditySatisfied = true))
    }

    @Test
    fun targetIntentIsDroppedOnlyByItsOwnGeneration() {
        assertFalse(MouseTargetQueuePolicy.shouldSend(manual, generationCurrent = false, autoValiditySatisfied = true))
        assertFalse(MouseTargetQueuePolicy.shouldSend(auto, generationCurrent = false, autoValiditySatisfied = true))
    }

    @Test
    fun autoSwitchIsDroppedWhenSessionOwnerBecameInvalidBeforeSend() {
        // invalidate()/manual selection/detached presentation happen between enqueue and send.
        assertFalse(MouseTargetQueuePolicy.shouldSend(auto, generationCurrent = true, autoValiditySatisfied = false))
    }

    @Test
    fun autoIntentIsNeverPersistedForReplayButManualIs() {
        assertFalse(MouseTargetQueuePolicy.shouldPersistForReplay(auto))
        assertTrue(MouseTargetQueuePolicy.shouldPersistForReplay(manual))
        // Pin lifecycle state has its own persisted flag (localDesktopMousePinned), not the replay slot.
        assertTrue(MouseTargetQueuePolicy.shouldPersistForReplay(pin))
    }

    @Test
    fun invalidatingAutoKeepsManualAndPin() {
        assertTrue(MouseTargetQueuePolicy.invalidateAutoKeeps(manual))
        assertTrue(MouseTargetQueuePolicy.invalidateAutoKeeps(pin))
        assertFalse(MouseTargetQueuePolicy.invalidateAutoKeeps(auto))
    }

    @Test
    fun staleOwnerOnSameDisplayDoesNotReleaseRouting() {
        // A rebuilt presentation host on the SAME external display owns the session now; the old
        // host tearing down must not send RELEASE_EXTERNAL (previously compared displayId only).
        assertFalse(
            MouseTargetQueuePolicy.shouldReleaseOnTeardown(
                ownsLiveSession = false,
                anotherPhysicalHostActive = true,
            ),
        )
        // The live owner always releases its own routing.
        assertTrue(
            MouseTargetQueuePolicy.shouldReleaseOnTeardown(
                ownsLiveSession = true,
                anotherPhysicalHostActive = true,
            ),
        )
        // No other host: the last one out must clean up.
        assertTrue(
            MouseTargetQueuePolicy.shouldReleaseOnTeardown(
                ownsLiveSession = false,
                anotherPhysicalHostActive = false,
            ),
        )
    }
}
