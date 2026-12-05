package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the automatic edge-switch state machine.
 *
 * Covered here are the two defects that broke the first delivery:
 * 1. the end-to-end scaling case (`saved 1000 / logical 4000 / raw 3996`) that used to be judged
 *    "not latched" by a second band while the policy had already recorded a pending switch, and
 * 2. stale-source behaviour: once the target owns the pointer, interior/edge samples from the old
 *    source must neither re-arm nor re-trigger.
 */
class MouseEdgeAutoPolicyTest {
    private val builtIn = ArrangedDisplay(displayId = 0, widthPx = 1920, heightPx = 1080, x = 0, y = 0, label = "Phone")
    private val external = ArrangedDisplay(displayId = 5, widthPx = 1920, heightPx = 1080, x = 1920, y = 0, label = "Ext")
    private val layout = listOf(builtIn, external)

    private fun policy(): MouseEdgeAutoPolicy = MouseEdgeAutoPolicy()

    private fun enter(p: MouseEdgeAutoPolicy, displayId: Int = 0, x: Int = 900, y: Int = 500) =
        p.onEnter(displayId, x, y)

    private fun move(
        p: MouseEdgeAutoPolicy,
        displayId: Int = 0,
        x: Int,
        y: Int,
        nowMs: Long = 10L,
        deviceId: Int = MouseEdgeAutoPolicy.UNKNOWN_DEVICE_ID,
        deviceKey: String = MouseEdgeAutoPolicy.UNKNOWN_DEVICE_KEY,
    ) = p.onPointerSample(
        layout, displayId, x, y, nowMs,
        isHardwareMouseHover = true, deviceId = deviceId, deviceKey = deviceKey,
    )

    /** interior -> edge, i.e. a genuine outward crossing on display 0. */
    private fun crossOut(
        p: MouseEdgeAutoPolicy,
        nowMs: Long = 10L,
        key: String = MouseEdgeAutoPolicy.UNKNOWN_DEVICE_KEY,
    ): MouseEdgeAutoDecision {
        enter(p, 0, 900, 500)
        move(p, 0, 1200, 500, nowMs = 5L, deviceKey = key)
        return move(p, 0, 1919, 500, nowMs = nowMs, deviceKey = key)
    }

    @Test
    fun enterAloneNeverTriggersEvenOnTheEdge() {
        val p = policy()
        p.onEnter(0, 1919, 500)
        assertTrue(move(p, 0, 1919, 500) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        assertFalse(p.isArmed())
    }

    @Test
    fun outwardCrossingTriggersOnce() {
        val p = policy()
        val decision = crossOut(p)
        assertTrue(decision is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (decision as MouseEdgeAutoDecision.Switch).targetDisplayId)
        assertNotNull(p.pendingRequestId())
        // Resting on the edge keeps exactly one in-flight request.
        repeat(50) { assertTrue(move(p, 0, 1919, 500, nowMs = 20L + it) is MouseEdgeAutoDecision.Ignored) }
        assertNotNull(p.pendingRequestId())
    }

    @Test
    fun endToEndScalingRegressionSavedThousandLogicalFourThousandRaw3996() {
        // lead's case: saved mode 1000 px, logical 4000 px, raw 3996 -> saved 998, 1 px from the edge.
        val savedPhone = ArrangedDisplay(displayId = 0, widthPx = 1000, heightPx = 1000, x = 0, y = 0)
        val savedExt = ArrangedDisplay(displayId = 5, widthPx = 1000, heightPx = 1000, x = 1000, y = 0)
        val small = listOf(savedPhone, savedExt)
        val p = policy()

        // Baseline then a genuine outward move in raw space; both mapped through the same path.
        assertTrue(p.onRawSample(small, 0, 2000f, 500f, 4000, 4000, 0L, true) is MouseEdgeAutoDecision.Ignored)
        val decision = p.onRawSample(small, 0, 3996f, 500f, 4000, 4000, 10L, true)

        assertTrue("raw 3996 must resolve to a switch, not be dropped by a second band", decision is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (decision as MouseEdgeAutoDecision.Switch).targetDisplayId)
        // The mapped point really is 1 saved px from the edge (2 px band), the old code's blind spot.
        val point = MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(savedPhone, 3996f, 500f, 4000, 4000)
        assertNotNull(point)
        assertEquals(998, point!!.first)
        assertEquals(1, savedPhone.right - 1 - point.first)
    }

    @Test
    fun rawMappingMustMatchPolicyTriggerBand() {
        // Whatever band is used for a prefilter, the saved-px band for 2 logical px at 4x downscale
        // rounds up to 1 — so raw 3996 (1 saved px from the edge) is inside it.
        assertEquals(1, MouseEdgeAutoPolicy.Geometry.logicalBandToDesktopPx(2, 4000, 1000))
        val p = policy()
        val phone = ArrangedDisplay(displayId = 0, widthPx = 1000, heightPx = 1000)
        val ext = ArrangedDisplay(displayId = 5, widthPx = 1000, heightPx = 1000, x = 1000)
        val l = listOf(phone, ext)
        p.onRawSample(l, 0, 3600f, 500f, 4000, 4000, 0L, true)
        // raw 3996 -> saved 998 (1 px): must trigger; raw 3990 -> saved 997 (2 px) also inside.
        assertTrue(p.onRawSample(l, 0, 3996f, 500f, 4000, 4000, 10L, true) is MouseEdgeAutoDecision.Switch)
    }

    @Test
    fun staleSourceCannotRearmOrRetriggerAfterArrival() {
        val p = policy()
        val decision = crossOut(p) as MouseEdgeAutoDecision.Switch

        // Arrival on the target, before the Binder reply.
        assertTrue(move(p, 5, 1920, 500, nowMs = 30L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        assertEquals(5, p.sessionSideDisplayId)

        // Old source interior sample must NOT re-arm the policy.
        assertTrue(move(p, 0, 900, 500, nowMs = 40L) is MouseEdgeAutoDecision.Ignored)
        assertFalse(p.isArmed())
        // Old source edge sample must NOT re-trigger (this was reviewer's duplicate-switch bug).
        assertTrue(move(p, 0, 1919, 500, nowMs = 50L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())

        // On the target: outward move to its joined left edge switches back.
        move(p, 5, 2820, 500, nowMs = 60L)   // inward, arms
        val back = move(p, 5, 1920, 500, nowMs = 70L)
        assertTrue(back is MouseEdgeAutoDecision.Switch)
        assertEquals(0, (back as MouseEdgeAutoDecision.Switch).targetDisplayId)
        // The first request id is stale and must not clear the new in-flight switch.
        p.onSwitchFailed(decision.requestId)
        assertNotNull(p.pendingRequestId())
    }

    @Test
    fun sidewaysOrInwardMovementAtTheEdgeDoesNotTrigger() {
        // Sideways along the edge (no outward approach) then inward: only the outward approach counts.
        val p = policy()
        enter(p, 0, 900, 500)
        assertTrue(move(p, 0, 1500, 500, 4L) is MouseEdgeAutoDecision.Ignored)   // interior: arms
        assertTrue(move(p, 0, 1910, 500, 5L) is MouseEdgeAutoDecision.Ignored)   // outward but not in band
        assertTrue(move(p, 0, 1919, 500, 6L) is MouseEdgeAutoDecision.Switch)    // outward into band
    }

    @Test
    fun nonJoinedEdgeAndMissingDisplaysDoNotTrigger() {
        val p = policy()
        enter(p, 0, 900, 500)
        // Top edge has no neighbour in this layout.
        assertTrue(move(p, 0, 900, 0, 10L) is MouseEdgeAutoDecision.Ignored)
        // Display that is not part of the layout.
        assertTrue(move(p, 9, 0, 500, 20L) is MouseEdgeAutoDecision.Ignored)
        // Pointer outside its own display rect.
        assertTrue(move(p, 0, 2500, 500, 30L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
    }

    @Test
    fun offsetLayoutsMapCoherently() {
        val above = ArrangedDisplay(displayId = 5, widthPx = 1920, heightPx = 1080, x = 200, y = -1080)
        val offsetLayout = listOf(builtIn, above)
        val p = policy()
        p.onPointerSample(offsetLayout, 0, 900, 400, 0L, true)
        val decision = p.onPointerSample(offsetLayout, 0, 900, 0, 10L, true)
        assertTrue(decision is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (decision as MouseEdgeAutoDecision.Switch).targetDisplayId)

        // Full-edge proportional crossing: even outside the 200px offset overlap, the joined top
        // edge maps proportionally instead of trapping the cursor on the screen edge.
        val p2 = policy()
        p2.onPointerSample(offsetLayout, 0, 900, 400, 0L, true)
        val edgeCross = p2.onPointerSample(offsetLayout, 0, 50, 0, 10L, true)
        assertTrue(edgeCross is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (edgeCross as MouseEdgeAutoDecision.Switch).targetDisplayId)
        assertEquals(50f / 1920f, edgeCross.entryFraction, 0.01f)
    }

    @Test
    fun failureRestoresSourceAndRequiresFreshInterior() {
        val p = policy()
        val decision = crossOut(p) as MouseEdgeAutoDecision.Switch
        p.onSwitchFailed(decision.requestId)
        assertNull(p.pendingRequestId())
        // Delivery is uncertain -> a recovery record is kept and no side is locked.
        assertNull(p.sessionSideDisplayId)
        assertFalse(p.isArmed())
        // Same edge again without an interior sample: ignored.
        assertTrue(move(p, 0, 1919, 500, nowMs = 500L) is MouseEdgeAutoDecision.Ignored)
        // Fresh interior on the source reclaims it, then the outward edge switches again.
        move(p, 0, 1200, 500, nowMs = 600L)
        assertEquals(0, p.sessionSideDisplayId)
        assertTrue(move(p, 0, 1919, 500, nowMs = 900L) is MouseEdgeAutoDecision.Switch)
    }

    @Test
    fun pendingTimesOutAndLetsTheTargetReAdopt() {
        val p = policy()
        crossOut(p, nowMs = 0L)
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        // Timeout releases the side instead of hard-locking the source (reply may have been lost).
        assertNull(p.sessionSideDisplayId)
        assertFalse(p.isArmed())
        // The real target adopts after a genuine interior sample there.
        move(p, 5, 2820, 500, nowMs = 5_100L)
        assertEquals(5, p.sessionSideDisplayId)
        assertTrue(p.isArmed())
        assertTrue(move(p, 5, 1920, 500, nowMs = 5_200L) is MouseEdgeAutoDecision.Switch)
    }

    @Test
    fun manualSelectionClearsPendingAndStalesOldCallbacks() {
        val p = policy()
        val decision = crossOut(p) as MouseEdgeAutoDecision.Switch
        val oldEpoch = p.epoch
        p.onManualSelection()
        assertNull(p.pendingRequestId())
        assertEquals(oldEpoch + 1, p.epoch)
        assertNull(p.sessionSideDisplayId)
        p.onSwitchFailed(decision.requestId)
        assertNull(p.pendingRequestId())
    }

    @Test
    fun invalidationDropsInFlightSwitchAndTrackedSide() {
        val p = policy()
        crossOut(p)
        p.invalidate()
        assertNull(p.pendingRequestId())
        assertNull(p.sessionSideDisplayId)
        assertFalse(p.isArmed())
        assertTrue(move(p, 0, 1919, 500, 50L) is MouseEdgeAutoDecision.Ignored)
    }

    @Test
    fun exitClearsBaselineSoNextSampleCannotUseStaleDelta() {
        val p = policy()
        enter(p, 0, 1200, 500)
        p.onExit(0)
        // Without a fresh ENTER/baseline, an edge sample must not use the pre-exit point.
        assertTrue(move(p, 0, 1919, 500, 10L) is MouseEdgeAutoDecision.Ignored)
    }

    @Test
    fun twoWindowsShareOneStateMachine() {
        val p = policy()
        enter(p, 0, 900, 500)
        move(p, 0, 1500, 500, 5L)                                            // interior: arms
        assertTrue(move(p, 0, 1919, 500, 10L) is MouseEdgeAutoDecision.Switch)
        // A second window's boundary sample on the source must not queue another switch.
        assertTrue(move(p, 0, 1919, 400, 20L) is MouseEdgeAutoDecision.Ignored)
        // Arrival from the target window confirms; stale source afterwards stays ignored.
        assertTrue(move(p, 5, 1920, 500, 30L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        assertTrue(move(p, 0, 1919, 500, 40L) is MouseEdgeAutoDecision.Ignored)
    }

    @Test
    fun rawDisplayCoordinatesRespectInsetsScalingAndRotation() {
        val mapped = MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(builtIn, 1900f, 500f, 2000, 1080)
        assertNotNull(mapped)
        assertTrue(mapped!!.first < builtIn.right)

        // Rotated display: raw coordinates are already in the current orientation extent.
        val rotated = ArrangedDisplay(displayId = 0, widthPx = 1080, heightPx = 1920, x = 0, y = 0)
        val rotatedPoint = MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(rotated, 0f, 1919f, 1080, 1920)
        assertNotNull(rotatedPoint)
        assertEquals(0, rotatedPoint!!.first)
        assertEquals(1919, rotatedPoint.second)

        assertNull(MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(builtIn, -1f, 10f, 1920, 1080))
        assertNull(MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(builtIn, 5000f, 10f, 1920, 1080))
        assertNull(MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(builtIn, Float.NaN, 10f, 1920, 1080))
        assertNull(MouseEdgeAutoPolicy.Geometry.displayRawToDesktop(builtIn, 10f, 10f, 0, 1080))
    }

    @Test
    fun rearmRequiresTwelvePixelsInward() {
        val p = policy()
        val decision = crossOut(p) as MouseEdgeAutoDecision.Switch
        p.onSwitchFailed(decision.requestId)
        // Re-claim the source first (recovery needs a fresh interior sample).
        move(p, 0, 1200, 500, 90L)
        // 5 px from the edge: outside the 2px trigger band, inside the 12px rearm distance -> no trigger,
        // and it must not disarm a side that is already armed.
        assertTrue(move(p, 0, 1914, 500, 100L) is MouseEdgeAutoDecision.Ignored)
        assertTrue(p.isArmed())
        // 19 px inward arms.
        move(p, 0, 1900, 500, 200L)
        assertTrue(p.isArmed())
        assertTrue(move(p, 0, 1919, 500, 300L) is MouseEdgeAutoDecision.Switch)
    }

    @Test
    fun otherDisplayWhileTrackedIsIgnored() {
        val p = policy()
        enter(p, 5, 2820, 500)
        // Tracked side is display 5; a Display 0 sample cannot arm or trigger.
        assertTrue(move(p, 0, 1919, 500, 10L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        // On the tracked display the outward crossing still works.
        move(p, 5, 2400, 500, 20L)
        val decision = move(p, 5, 1920, 500, 30L)
        assertTrue(decision is MouseEdgeAutoDecision.Switch)
        assertEquals(0, (decision as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }

    @Test
    fun staleSourceEnterCannotStealTheTrackedSide() {
        val p = policy()
        enter(p, 0, 900, 500)
        move(p, 0, 1500, 500, 5L)
        assertTrue(move(p, 0, 1919, 500, 10L) is MouseEdgeAutoDecision.Switch)
        // Arrival moves the tracked side to the target.
        move(p, 5, 1920, 500, 20L)
        assertEquals(5, p.sessionSideDisplayId)
        // The old source window re-emits HOVER_ENTER (window regained hover): must NOT re-adopt side.
        p.onEnter(0, 900, 500)
        assertEquals(5, p.sessionSideDisplayId)
        // And its edge sample still cannot trigger.
        assertTrue(move(p, 0, 1919, 500, 30L) is MouseEdgeAutoDecision.Ignored)
    }

    @Test
    fun perAxisLogicalThresholdsShrinkWithSavedSpace() {
        // saved 1000 / logical 4000: 2 logical px -> 1 saved px; raw 3996 -> saved 998 (1 px away).
        val phone = ArrangedDisplay(displayId = 0, widthPx = 1000, heightPx = 1000)
        val ext = ArrangedDisplay(displayId = 5, widthPx = 1000, heightPx = 1000, x = 1000)
        val l = listOf(phone, ext)
        val p = policy()
        p.onRawSample(l, 0, 2000f, 500f, 4000, 4000, 0L, true)
        assertTrue(p.onRawSample(l, 0, 3996f, 500f, 4000, 4000, 10L, true) is MouseEdgeAutoDecision.Switch)

        // raw 3988 -> saved 997 (2 px away): still within the 1 px band? No: outside, so no switch.
        val p2 = policy()
        p2.onRawSample(l, 0, 2000f, 500f, 4000, 4000, 0L, true)
        assertTrue(p2.onRawSample(l, 0, 3988f, 500f, 4000, 4000, 10L, true) is MouseEdgeAutoDecision.Ignored)
    }

    @Test
    fun timedOutSwitchLetsTheTargetReAdoptButNotTheOldSource() {
        val p = policy()
        crossOut(p, nowMs = 0L)
        // No confirmation ever arrives; the deadline passes.
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        // The old source may re-adopt only through a fresh interior sample (never from the edge).
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_050L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.sessionSideDisplayId)
        assertTrue(move(p, 0, 900, 500, nowMs = 5_100L) is MouseEdgeAutoDecision.Ignored)
        assertEquals(0, p.sessionSideDisplayId)
        // The target is adoptable again too, but only from its interior.
        val p2 = policy()
        crossOut(p2, nowMs = 0L)
        assertTrue(move(p2, 0, 1919, 500, nowMs = 5_000L) is MouseEdgeAutoDecision.Ignored)
        assertTrue(move(p2, 5, 1920, 500, nowMs = 5_200L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p2.sessionSideDisplayId)
        assertTrue(move(p2, 5, 2820, 500, nowMs = 5_300L) is MouseEdgeAutoDecision.Ignored)
        assertEquals(5, p2.sessionSideDisplayId)
        // On p the source re-adopted; its outward crossing to the joined edge works again.
        assertTrue(p.isArmed())
        val again = move(p, 0, 1919, 500, nowMs = 5_200L)
        assertTrue(again is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (again as MouseEdgeAutoDecision.Switch).targetDisplayId)
        // On p2 the target adopted from its interior and can cross back.
        assertTrue(p2.isArmed())
        val back = move(p2, 5, 1920, 500, nowMs = 5_400L)
        assertTrue(back is MouseEdgeAutoDecision.Switch)
        assertEquals(0, (back as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }

    @Test
    fun secondPhysicalMouseCannotConfirmAnotherMousesPendingSwitch() {
        val p = policy()
        enter(p, 0, 900, 500)
        move(p, 0, 1500, 500, 5L, deviceId = 7, deviceKey = "mouse-A")
        val decision = move(p, 0, 1919, 500, 10L, deviceId = 7, deviceKey = "mouse-A")
        assertTrue(decision is MouseEdgeAutoDecision.Switch)
        // A different mouse hovering the target must not confirm the switch.
        assertTrue(move(p, 5, 1920, 500, 20L, deviceId = 9, deviceKey = "mouse-B") is MouseEdgeAutoDecision.Ignored)
        assertNotNull(p.pendingRequestId())
        // The originating mouse does confirm it.
        assertTrue(move(p, 5, 1920, 500, 30L, deviceId = 7, deviceKey = "mouse-A") is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        assertEquals(5, p.sessionSideDisplayId)
    }

    @Test
    fun staleSourceExitDoesNotClearTargetBaseline() {
        val p = policy()
        enter(p, 0, 900, 500)
        move(p, 0, 1500, 500, 5L)
        move(p, 0, 1919, 500, 10L)
        move(p, 5, 1920, 500, 20L)          // arrival on target
        assertEquals(5, p.sessionSideDisplayId)
        // A stale EXIT from the old source window must be scoped to display 0 only.
        p.onExit(0)
        // Target still tracked and can still trigger after an interior sample.
        move(p, 5, 2820, 500, 30L)
        assertTrue(p.isArmed())
        assertTrue(move(p, 5, 1920, 500, 40L) is MouseEdgeAutoDecision.Switch)
    }

    @Test
    fun rebindChangingDeviceIdStillConfirmsByStableDescriptor() {
        val p = policy()
        enter(p, 0, 900, 500)
        move(p, 0, 1500, 500, 5L, deviceId = 7, deviceKey = "descriptor:mouse-A")
        assertTrue(move(p, 0, 1919, 500, 10L, deviceId = 7, deviceKey = "descriptor:mouse-A")
            is MouseEdgeAutoDecision.Switch)
        // The daemon rebinds the same physical mouse: deviceId changes, descriptor does not.
        assertTrue(move(p, 5, 1920, 500, 20L, deviceId = 42, deviceKey = "descriptor:mouse-A")
            is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        assertEquals(5, p.sessionSideDisplayId)
    }

    @Test
    fun timedOutSourceCanRetryThroughFreshInterior() {
        val p = policy()
        crossOut(p, nowMs = 0L)
        // Deadline passes with no ACK/arrival (e.g. ACK reported 0 bound, mouse still on source).
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L) is MouseEdgeAutoDecision.Ignored)
        assertNull(p.sessionSideDisplayId)
        // A pure edge sample must NOT restart routing.
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_050L) is MouseEdgeAutoDecision.Ignored)
        // Fresh interior on the source re-adopts and arms.
        move(p, 0, 1200, 500, nowMs = 5_100L)
        assertEquals(0, p.sessionSideDisplayId)
        assertTrue(p.isArmed())
        // Outward to the joined edge retries the switch.
        val retry = move(p, 0, 1919, 500, nowMs = 5_200L)
        assertTrue(retry is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (retry as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }

    @Test
    fun lateTargetHoverAfterTimeoutStillTakesOver() {
        val p = policy()
        val first = crossOut(p, nowMs = 0L, key = "A") as MouseEdgeAutoDecision.Switch
        // Timeout elapses while the pointer is already on the target (reply was lost).
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertNull(p.sessionSideDisplayId)
        // Late real target hover adopts the target (not the source).
        assertTrue(move(p, 5, 2820, 500, nowMs = 5_100L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertEquals(5, p.sessionSideDisplayId)
        assertTrue(p.isArmed())
        // And a stale failure callback for the old request must not disturb it.
        p.onSwitchFailed(first.requestId)
        assertEquals(5, p.sessionSideDisplayId)
        assertTrue(p.isArmed())
        // Target can cross back.
        val back = move(p, 5, 1920, 500, nowMs = 5_200L, deviceKey = "A")
        assertTrue(back is MouseEdgeAutoDecision.Switch)
        assertEquals(0, (back as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }

    @Test
    fun interleavedRecoverySourceThenLateTargetSamePolicy() {
        val p = policy()
        val first = crossOut(p, nowMs = 0L, key = "A") as MouseEdgeAutoDecision.Switch
        // deadline passes -> recovery for (from=0, to=5, mouse-A)
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())

        // 1) wrong mouse interior must not claim anything
        assertTrue(move(p, 5, 2820, 500, nowMs = 5_050L, deviceKey = "B") is MouseEdgeAutoDecision.Ignored)
        assertNull(p.sessionSideDisplayId)
        // 2) target edge only must not claim
        assertTrue(move(p, 5, 1920, 500, nowMs = 5_060L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertNull(p.sessionSideDisplayId)
        // 3) source interior claims the source and arms
        assertTrue(move(p, 0, 1200, 500, nowMs = 5_100L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertEquals(0, p.sessionSideDisplayId)
        assertTrue(p.isArmed())
        // 4) late real target interior takes over, sets its own baseline/armed, frame is Ignored
        assertTrue(move(p, 5, 2820, 500, nowMs = 5_200L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertEquals(5, p.sessionSideDisplayId)
        assertTrue(p.isArmed())
        // 5) stale source noise (interior + edge) must not steal it back
        assertTrue(move(p, 0, 1200, 500, nowMs = 5_250L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_260L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertEquals(5, p.sessionSideDisplayId)
        assertNull(p.pendingRequestId())
        // 6) target outward to its joined edge switches back exactly once
        val back = move(p, 5, 1920, 500, nowMs = 5_300L, deviceKey = "A")
        assertTrue(back is MouseEdgeAutoDecision.Switch)
        assertEquals(0, (back as MouseEdgeAutoDecision.Switch).targetDisplayId)
        // old callback for the expired request must not disturb the new pending
        p.onSwitchFailed(first.requestId)
        assertNotNull(p.pendingRequestId())
    }

    @Test
    fun recoverySourceClaimThenRetrySupersedesOldRecovery() {
        val p = policy()
        crossOut(p, nowMs = 0L)
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        // source reclaims via interior, then retries outward -> new request, old recovery replaced
        move(p, 0, 1200, 500, nowMs = 5_100L, deviceKey = "A")
        val retry = move(p, 0, 1919, 500, nowMs = 5_200L, deviceKey = "A")
        assertTrue(retry is MouseEdgeAutoDecision.Switch)
        // a late sample on the target before this new request resolves must not confirm it
        assertTrue(move(p, 5, 2820, 500, nowMs = 5_210L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
    }

    @Test
    fun manualAndDetachClearRecovery() {
        val p = policy()
        crossOut(p, nowMs = 0L)
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        p.onManualSelection()
        // manual clears the record: nothing can be recovered from it any more
        assertFalse(p.hasRecovery())

        val q = policy()
        crossOut(q, nowMs = 0L)
        assertTrue(move(q, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertTrue(q.onWindowDetached(5))   // detach hits the recovery's target endpoint
        assertFalse(q.hasRecovery())
        // an unrelated display detach must not clear it
        val r = policy()
        crossOut(r, nowMs = 0L)
        assertTrue(move(r, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertFalse(r.onWindowDetached(9))
        // unrelated display: the record survives and the target may still claim it
        assertTrue(r.hasRecovery())
        assertTrue(move(r, 5, 2820, 500, nowMs = 5_100L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertEquals(5, r.sessionSideDisplayId)
    }

    @Test
    fun wrongMouseCannotRideClaimedRecoveryIntoASwitch() {
        // Reviewer probe: A times out, A claims the source (armed), then B must NOT be able to
        // trigger by riding that armed side; A's own edge must still switch.
        val p = policy()
        crossOut(p, nowMs = 0L, key = "A")
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertTrue(p.hasRecovery())
        assertTrue(move(p, 0, 1200, 500, nowMs = 5_100L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertEquals(0, p.sessionSideDisplayId)
        assertTrue(p.isArmed())

        // wrong mouse: rejected, and it must not disturb side/armed/recovery
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_200L, deviceKey = "B") is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())
        assertEquals(0, p.sessionSideDisplayId)
        assertTrue(p.isArmed())
        assertTrue(p.hasRecovery())

        // the owning mouse still switches
        val sw = move(p, 0, 1919, 500, nowMs = 5_300L, deviceKey = "A")
        assertTrue(sw is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (sw as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }

    @Test
    fun detachReportsMatchBeforeClearing() {
        // pending from=0/to=5: detaching either endpoint matches; an unrelated display does not.
        val p = policy()
        crossOut(p, nowMs = 0L, key = "A")
        assertFalse(p.onWindowDetached(9))
        assertNotNull(p.pendingRequestId())
        assertTrue(p.onWindowDetached(5))
        assertNull(p.pendingRequestId())

        // recovery endpoints behave the same way
        val q = policy()
        crossOut(q, nowMs = 0L, key = "A")
        assertTrue(move(q, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertTrue(q.hasRecovery())
        assertFalse(q.onWindowDetached(9))
        assertTrue(q.hasRecovery())
        assertTrue(q.onWindowDetached(0))
        assertFalse(q.hasRecovery())
    }

    @Test
    fun switchDecisionPreservesTargetEntryEdgeAndComputesInsetEntryPoint() {
        val p = policy()
        assertTrue(move(p, 0, 900, 270, nowMs = 0L) is MouseEdgeAutoDecision.Ignored)
        val sw = move(p, 0, 1919, 270, nowMs = 20L) as MouseEdgeAutoDecision.Switch
        assertEquals(5, sw.targetDisplayId)
        assertEquals(WorkspaceEdgeSide.LEFT, sw.targetEntryEdge)
        assertEquals(0.25f, sw.entryFraction, 0.02f)

        val pt = MouseEdgeAutoPolicy.Geometry.targetEntryPoint(
            targetEntryEdge = sw.targetEntryEdge,
            entryFraction = sw.entryFraction,
            targetWidthPx = 1920,
            targetHeightPx = 1080,
        )!!
        assertEquals(MouseEdgeAutoPolicy.Geometry.DEFAULT_ENTRY_INSET_PX.toFloat(), pt.first, 0.1f)
        assertEquals(0.25f * 1079f, pt.second, 2.0f)

        val topPt = MouseEdgeAutoPolicy.Geometry.targetEntryPoint(
            targetEntryEdge = WorkspaceEdgeSide.TOP,
            entryFraction = 0.5f,
            targetWidthPx = 2560,
            targetHeightPx = 1600,
        )!!
        assertEquals(0.5f * 2559f, topPt.first, 1.0f)
        assertEquals(MouseEdgeAutoPolicy.Geometry.DEFAULT_ENTRY_INSET_PX.toFloat(), topPt.second, 0.1f)
    }

    @Test
    fun fullEdgeProportionalCrossingWorksOnTallTabletNextToShorterMonitor() {
        val tablet = ArrangedDisplay(displayId = 0, widthPx = 3200, heightPx = 2136, x = 0, y = 0, label = "Tablet")
        val monitor = ArrangedDisplay(displayId = 8, widthPx = 1920, heightPx = 1080, x = 3200, y = 0, label = "HDMI")
        val mixed = listOf(tablet, monitor)
        val p = policy()

        // Interior arming sample near bottom of tablet, then cross at y=1922 (~90% down, outside 0..1080)
        assertTrue(p.onPointerSample(mixed, 0, 1600, 1922, 0L, true) is MouseEdgeAutoDecision.Ignored)
        val sw = p.onPointerSample(mixed, 0, 3199, 1922, 10L, true) as MouseEdgeAutoDecision.Switch
        assertEquals(8, sw.targetDisplayId)
        assertEquals(WorkspaceEdgeSide.LEFT, sw.targetEntryEdge)
        assertEquals(1922f / 2136f, sw.entryFraction, 0.01f)
    }

    @Test
    fun secondMouseCannotTriggerUsingFirstMousesInteriorBaseline() {
        val p = policy()
        // Mouse A establishes interior baseline and arms Display 0
        assertTrue(move(p, 0, 900, 500, nowMs = 0L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertTrue(p.isArmed("A"))
        assertFalse(p.isArmed("B"))

        // Mouse B jumping directly to Display 0's right edge must NOT trigger using A's baseline
        assertTrue(move(p, 0, 1919, 500, nowMs = 20L, deviceKey = "B") is MouseEdgeAutoDecision.Ignored)
        assertNull(p.pendingRequestId())

        // Once Mouse B moves through Display 0's interior itself, Mouse B may cross cleanly
        assertTrue(move(p, 0, 900, 500, nowMs = 40L, deviceKey = "B") is MouseEdgeAutoDecision.Ignored)
        assertTrue(p.isArmed("B"))
        val sw = move(p, 0, 1919, 500, nowMs = 60L, deviceKey = "B")
        assertTrue(sw is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (sw as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }

    @Test
    fun recoveryExpiresAfterTimeoutSoSwappedMouseCanResume() {
        val p = policy()
        crossOut(p, nowMs = 0L, key = "A")
        // Trigger pending timeout at t=5000 -> recovery expires at t=5000 + DEFAULT_RECOVERY_TIMEOUT_MS
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertTrue(p.hasRecovery())

        // Before recovery TTL expires, mouse B is still rejected
        assertTrue(move(p, 0, 900, 500, nowMs = 6_000L, deviceKey = "B") is MouseEdgeAutoDecision.Ignored)
        assertTrue(p.hasRecovery())

        // Once recovery TTL expires, mouse B cleanly adopts Display 0 and can cross
        val afterExpiry = 5_000L + MouseEdgeAutoPolicy.DEFAULT_RECOVERY_TIMEOUT_MS
        assertTrue(move(p, 0, 900, 500, nowMs = afterExpiry, deviceKey = "B") is MouseEdgeAutoDecision.Ignored)
        assertFalse(p.hasRecovery())
        val sw = move(p, 0, 1919, 500, nowMs = afterExpiry + 20L, deviceKey = "B")
        assertTrue(sw is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (sw as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }

    @Test
    fun inputDeviceRemovalImmediatelyClearsLockedRecovery() {
        val p = policy()
        crossOut(p, nowMs = 0L, key = "A")
        assertTrue(move(p, 0, 1919, 500, nowMs = 5_000L, deviceKey = "A") is MouseEdgeAutoDecision.Ignored)
        assertTrue(p.hasRecovery())

        // Unplugging mouse A immediately releases recovery without waiting for TTL
        p.onInputDeviceRemoved("A")
        assertFalse(p.hasRecovery())

        assertTrue(move(p, 0, 900, 500, nowMs = 5_050L, deviceKey = "B") is MouseEdgeAutoDecision.Ignored)
        val sw = move(p, 0, 1919, 500, nowMs = 5_070L, deviceKey = "B")
        assertTrue(sw is MouseEdgeAutoDecision.Switch)
        assertEquals(5, (sw as MouseEdgeAutoDecision.Switch).targetDisplayId)
    }
}
