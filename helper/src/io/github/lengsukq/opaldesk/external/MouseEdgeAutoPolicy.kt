package io.github.lengsukq.opaldesk.external

import kotlin.math.roundToInt

/**
 * Decision produced by [MouseEdgeAutoPolicy] for one hardware-mouse hover sample.
 *
 * The policy never touches Android or Binder: the caller converts a real display-space hover
 * position into the saved arrangement's desktop pixel space, feeds it in, and performs the
 * returned [Switch] through the existing `SET_MOUSE_TARGET` path.
 */
sealed interface MouseEdgeAutoDecision {
    /** No switch: interior movement, already-handled edge, in-flight switch, or non-triggering input. */
    object Ignored : MouseEdgeAutoDecision

    /**
     * Pointer reached a joined screen boundary: switch routing to [targetDisplayId] and enter from
     * [targetEntryEdge] at [entryFraction] (0..1 along that opposite edge).
     */
    class Switch(
        val targetDisplayId: Int,
        val requestId: Long,
        val targetEntryEdge: WorkspaceEdgeSide = WorkspaceEdgeSide.LEFT,
        val entryFraction: Float = 0.5f,
    ) : MouseEdgeAutoDecision
}

/**
 * Pure, deterministic state machine for the third mouse-target option ("自动切换").
 *
 * **Single authority**: this is the only place that decides "interior vs boundary". Callers must
 * never pre-classify samples with a second, differently-scaled band — doing that previously let a
 * boundary sample be dropped after the policy had already recorded an in-flight switch, which then
 * suppressed every later real edge.
 *
 * Guarantees (all JVM-testable):
 * - One *tracked side* at a time ([sessionSideDisplayId]): only samples from the display that
 *   currently owns the pointer may arm or trigger, so an old source window cannot re-fire after the
 *   switch (and cannot re-arm while the target already owns the pointer).
 * - A switch requires a previous absolute sample on the same display and an **outward** move toward
 *   the joined edge. ENTER only builds that baseline.
 * - Resting on an edge switches at most once; re-arming requires moving [rearmInwardPx] inward.
 * - Exactly one switch in flight ([pending]); arrival is confirmed by a real hardware sample on the
 *   target (which may beat the Binder reply) and also moves the tracked side.
 * - Failure / timeout restores the tracked side to the source and demands a fresh interior -> edge.
 * - [invalidate] bumps the epoch; callers must drop older callbacks.
 */
class MouseEdgeAutoPolicy(
    /** Boundary tolerance in **whole-screen logical pixels** (converted per axis, per display). */
    private val triggerLogicalBandPx: Int = DEFAULT_TRIGGER_LOGICAL_BAND_PX,
    /** Inward distance in **whole-screen logical pixels** required before re-arming. */
    private val rearmInwardLogicalPx: Int = DEFAULT_REARM_INWARD_LOGICAL_PX,
    private val pendingTimeoutMs: Long = DEFAULT_PENDING_TIMEOUT_MS,
    private val recoveryTimeoutMs: Long = DEFAULT_RECOVERY_TIMEOUT_MS,
) {
    companion object {
        /** Boundary tolerance in whole-screen logical pixels. */
        const val DEFAULT_TRIGGER_LOGICAL_BAND_PX = 2

        /** Inward distance in whole-screen logical pixels before the same edge may trigger again. */
        const val DEFAULT_REARM_INWARD_LOGICAL_PX = 12

        /** Sentinel for callers that cannot supply a device identity (unit tests, synthetic paths). */
        const val UNKNOWN_DEVICE_KEY = ""
        const val UNKNOWN_DEVICE_ID = -1

        /** An unanswered switch stops blocking new attempts after this long. */
        const val DEFAULT_PENDING_TIMEOUT_MS = 1_500L

        /** Post-timeout recovery expires after this long so a swapped/unplugged mouse cannot lock crossing. */
        const val DEFAULT_RECOVERY_TIMEOUT_MS = 4_000L
    }

    private class PendingSwitch(
        val fromDisplayId: Int,
        val toDisplayId: Int,
        val requestId: Long,
        val epoch: Long,
        val startedAtMs: Long,
        val deadlineMs: Long,
        val sourceDeviceKey: String,
    ) {
        /** True once the caller observed Binder delivery; queued-but-unsent requests never send late. */
        var sent: Boolean = false
    }

    private data class TrackedPoint(val displayId: Int, val xPx: Int, val yPx: Int)

    private class DeviceState(
        var previous: TrackedPoint? = null,
        var armed: Boolean = false,
    )

    private var nextRequestId = 1L

    /** Incremented by [invalidate]; older Binder callbacks are stale. */
    var epoch: Long = 0L
        private set

    private var pending: PendingSwitch? = null

    /** Per-mouse baseline and armed state so one physical mouse cannot trigger using another's baseline. */
    private val deviceStates = LinkedHashMap<String, DeviceState>()

    /** Display that currently owns the physical pointer; samples from any other display are ignored. */
    var sessionSideDisplayId: Int? = null
        private set

    /**
     * Post-timeout recovery for exactly one switch, independent of [sessionSideDisplayId].
     *
     * Lifetime rules:
     * - BOTH endpoints may claim it, by a fresh **interior** sample from the same physical mouse;
     * - claiming one side does NOT consume it, so a later real target sample can still take over;
     * - edge-only samples, a different mouse, a third display or invalid coordinates never touch it;
     * - it carries its own requestId/epoch and finite [expiresAtMs] TTL, so late callbacks cannot
     *   clear newer state and an unplugged mouse cannot lock auto-crossing indefinitely;
     * - manual selection / invalidate / input-device removal / a detach that hits either endpoint /
     *   a brand-new request all clear or replace it wholesale.
     */
    private class Recovery(
        val fromDisplayId: Int,
        val toDisplayId: Int,
        val deviceKey: String,
        val epoch: Long,
        val requestId: Long,
        val expiresAtMs: Long,
    )

    private var recovery: Recovery? = null

    private fun stateFor(deviceKey: String): DeviceState =
        deviceStates.getOrPut(deviceKey) { DeviceState() }

    fun pendingRequestId(): Long? = pending?.requestId

    fun isArmed(deviceKey: String = UNKNOWN_DEVICE_KEY): Boolean =
        if (deviceKey.isEmpty()) deviceStates.values.any { it.armed } else deviceStates[deviceKey]?.armed == true

    /** Test/diagnostic visibility: a post-timeout recovery record is pending for both endpoints. */
    fun hasRecovery(): Boolean = recovery != null

    /**
     * ENTER (or first observation): establish the baseline only for [deviceKey].
     *
     * ENTER must not steal the tracked side: after a switch the old source window can still emit
     * HOVER_ENTER, and letting that re-adopt the side would bypass the MOVE-side check entirely.
     * It is accepted only when no side is tracked yet, or when it comes from the pending target.
     */
    fun onEnter(displayId: Int, xPx: Int, yPx: Int, deviceKey: String = UNKNOWN_DEVICE_KEY) {
        // ENTER carries no re-arm distance, so it must never claim a side while a post-timeout
        // recovery is undecided (it could steal the side from the real target).
        if (recovery != null) return
        val pendingTarget = pending?.toDisplayId
        val tracked = sessionSideDisplayId
        if (tracked == null) {
            sessionSideDisplayId = displayId
            val ds = stateFor(deviceKey)
            ds.previous = TrackedPoint(displayId, xPx, yPx)
        } else if (displayId == tracked || displayId == pendingTarget) {
            val ds = stateFor(deviceKey)
            ds.previous = TrackedPoint(displayId, xPx, yPx)
            ds.armed = false
        }
        // An ignored display's ENTER must not clear the tracked side's armed state either.
    }

    /**
     * EXIT / leave for one display: only that display's baseline is cleared. A stale source window's
     * EXIT must not wipe the target's baseline or its armed state.
     */
    fun onExit(displayId: Int, deviceKey: String = UNKNOWN_DEVICE_KEY) {
        // Scoped to the tracked baseline only: a recovery stays alive for both endpoints, and a
        // stale source EXIT must not clear the target's baseline.
        if (deviceKey.isEmpty()) {
            for (ds in deviceStates.values) {
                if (ds.previous?.displayId == displayId) ds.previous = null
            }
        } else {
            val ds = deviceStates[deviceKey]
            if (ds?.previous?.displayId == displayId) ds.previous = null
        }
    }

    /**
     * End-to-end entry point used by the window observer: raw display-space hover in, decision out.
     *
     * This exists so production and tests share exactly one boundary decision (no second band).
     */
    fun onRawSample(
        layout: List<ArrangedDisplay>,
        displayId: Int,
        rawX: Float,
        rawY: Float,
        logicalWidth: Int,
        logicalHeight: Int,
        nowMs: Long,
        isHardwareMouseHover: Boolean,
        deviceId: Int = UNKNOWN_DEVICE_ID,
        deviceKey: String = UNKNOWN_DEVICE_KEY,
    ): MouseEdgeAutoDecision {
        val active = layout.firstOrNull { it.displayId == displayId }
            ?: return MouseEdgeAutoDecision.Ignored
        val point = Geometry.displayRawToDesktop(active, rawX, rawY, logicalWidth, logicalHeight)
            ?: return MouseEdgeAutoDecision.Ignored
        // Per-axis conversion of the logical thresholds into this display's saved pixel space.
        val bandX = Geometry.logicalBandToDesktopPx(triggerLogicalBandPx, logicalWidth, active.widthPx)
        val bandY = Geometry.logicalBandToDesktopPx(triggerLogicalBandPx, logicalHeight, active.heightPx)
        val rearmX = Geometry.logicalBandToDesktopPx(rearmInwardLogicalPx, logicalWidth, active.widthPx)
        val rearmY = Geometry.logicalBandToDesktopPx(rearmInwardLogicalPx, logicalHeight, active.heightPx)
        return onPointerSample(
            layout, displayId, point.first, point.second, nowMs, isHardwareMouseHover,
            triggerBandXPx = bandX,
            triggerBandYPx = bandY,
            rearmPx = minOf(rearmX, rearmY).coerceAtLeast(1),
            deviceId = deviceId,
            deviceKey = deviceKey,
        )
    }

    /**
     * Feeds one **saved-desktop-space** pointer sample.
     *
     * [isHardwareMouseHover] must already reflect every hardware filter (real device, absolute
     * mouse, no buttons); callers that cannot prove it pass false and nothing happens.
     */
    fun onPointerSample(
        layout: List<ArrangedDisplay>,
        displayId: Int,
        xPx: Int,
        yPx: Int,
        nowMs: Long,
        isHardwareMouseHover: Boolean,
        triggerBandXPx: Int = triggerLogicalBandPx,
        triggerBandYPx: Int = triggerLogicalBandPx,
        rearmPx: Int = rearmInwardLogicalPx,
        deviceId: Int = UNKNOWN_DEVICE_ID,
        deviceKey: String = UNKNOWN_DEVICE_KEY,
    ): MouseEdgeAutoDecision {
        if (!isHardwareMouseHover) return MouseEdgeAutoDecision.Ignored

        // --- one in-flight switch ---
        val inFlight = pending
        if (inFlight != null) {
            if (nowMs >= inFlight.deadlineMs) {
                // Timed out: the reply may have been lost, and `sent` is not proof of delivery.
                // Keep one recovery record so both endpoints can be reclaimed; the policy is
                // disarmed until one of them has an interior sample again.
                pending = null
                deviceStates.clear()
                recovery = Recovery(
                    fromDisplayId = inFlight.fromDisplayId,
                    toDisplayId = inFlight.toDisplayId,
                    deviceKey = inFlight.sourceDeviceKey,
                    epoch = inFlight.epoch,
                    requestId = inFlight.requestId,
                    expiresAtMs = nowMs + recoveryTimeoutMs,
                )
                sessionSideDisplayId = null
            } else if (displayId == inFlight.toDisplayId) {
                // A second physical mouse must not confirm another mouse's pending switch.
                if (!samePhysicalMouse(deviceKey, inFlight.sourceDeviceKey)) {
                    return MouseEdgeAutoDecision.Ignored
                }
                // Real arrival: the target window saw the same physical mouse. This may beat the
                // Binder reply, so it must confirm independently of the daemon count.
                pending = null
                deviceStates.clear()
                sessionSideDisplayId = inFlight.toDisplayId
                val ds = stateFor(deviceKey)
                ds.previous = TrackedPoint(displayId, xPx, yPx)
                ds.armed = false
                return MouseEdgeAutoDecision.Ignored
            } else {
                // Source or unrelated display while a switch is in flight: never queue another one.
                return MouseEdgeAutoDecision.Ignored
            }
        }

        val active = layout.firstOrNull { it.displayId == displayId }
        if (active == null || active.widthPx <= 0 || active.heightPx <= 0) {
            deviceStates[deviceKey]?.armed = false
            return MouseEdgeAutoDecision.Ignored
        }
        if (!active.contains(xPx, yPx)) return MouseEdgeAutoDecision.Ignored

        // --- post-timeout recovery (before the tracked-side rejection) ---
        val expiredRec = recovery
        if (expiredRec != null && nowMs >= expiredRec.expiresAtMs) {
            recovery = null
            sessionSideDisplayId = null
            deviceStates.clear()
        }
        val rec = recovery
        if (rec != null && !samePhysicalMouse(deviceKey, rec.deviceKey)) {
            // While a recovery record lives, a DIFFERENT mouse must be rejected outright: it may not
            // claim an endpoint, and it may not ride the already-armed side into a switch either.
            return MouseEdgeAutoDecision.Ignored
        }
        val ds = stateFor(deviceKey)
        // A side that already claimed the recovery and is armed must be allowed to fall through to
        // normal outward triggering; only unclaimed/other-endpoint samples are handled below.
        val claimedAndArmed = rec != null &&
            sessionSideDisplayId == displayId &&
            ds.armed
        if (rec != null && !claimedAndArmed) {
            val eligibleDisplay = displayId == rec.fromDisplayId || displayId == rec.toDisplayId
            val sameMouse = samePhysicalMouse(deviceKey, rec.deviceKey)
            val interior = distanceToNearestEdge(active, xPx, yPx) >= rearmPx
            if (!eligibleDisplay || !sameMouse || !interior) {
                // Never let an unclaimed-side edge / wrong mouse / third display overwrite the
                // already-armed side's baseline.
                return MouseEdgeAutoDecision.Ignored
            }
            // Claim this endpoint.
            sessionSideDisplayId = displayId
            ds.previous = TrackedPoint(displayId, xPx, yPx)
            ds.armed = true
            if (displayId == rec.toDisplayId) {
                // The real target has taken over: consume the record so stale source samples can no
                // longer steal the side back. (A source claim keeps it alive for the late target.)
                recovery = null
            }
            return MouseEdgeAutoDecision.Ignored
        }

        // First sample after (re)start: adopt the side and baseline. If the pointer is already
        // genuinely interior, arm immediately — "interior -> edge" must not require two samples.
        val side = sessionSideDisplayId
        if (side == null) {
            sessionSideDisplayId = displayId
            ds.previous = TrackedPoint(displayId, xPx, yPx)
            // Adoption is not arming: a sample that lands on the edge must still move inward first.
            ds.armed = distanceToNearestEdge(active, xPx, yPx) >= rearmPx
            return MouseEdgeAutoDecision.Ignored
        }
        // Only the display that owns the pointer may arm/trigger: kills stale-source retriggers.
        if (displayId != side) return MouseEdgeAutoDecision.Ignored

        val target = WorkspaceEdgeHintPolicy.findTarget(
            layout = layout,
            activeDisplayId = displayId,
            pointerX = xPx,
            pointerY = yPx,
            bandXPx = triggerBandXPx.coerceAtLeast(1),
            bandYPx = triggerBandYPx.coerceAtLeast(1),
            allowFullEdgeFallback = true,
        )
        val prev = ds.previous
        ds.previous = TrackedPoint(displayId, xPx, yPx)

        if (target == null) {
            if (distanceToNearestEdge(active, xPx, yPx) >= rearmPx) {
                ds.armed = true
            }
            return MouseEdgeAutoDecision.Ignored
        }

        if (!ds.armed) return MouseEdgeAutoDecision.Ignored
        // Require a previous absolute sample on this display from the same mouse and either an
        // outward move toward the joined edge or active motion along the extreme edge pixel (0).
        if (prev == null || prev.displayId != displayId) return MouseEdgeAutoDecision.Ignored
        val prevDistance = edgeDistance(target.edge, active, prev.xPx, prev.yPx)
        val nowDistance = edgeDistance(target.edge, active, xPx, yPx)
        val slidingAtBoundary = nowDistance == 0 && prevDistance == 0 && (xPx != prev.xPx || yPx != prev.yPx)
        if (nowDistance >= prevDistance && !slidingAtBoundary) return MouseEdgeAutoDecision.Ignored

        val requestId = nextRequestId++
        recovery = null   // a brand-new request supersedes the old recovery wholesale
        pending = PendingSwitch(
            fromDisplayId = displayId,
            toDisplayId = target.targetDisplayId,
            requestId = requestId,
            epoch = epoch,
            startedAtMs = nowMs,
            deadlineMs = nowMs + pendingTimeoutMs,
            sourceDeviceKey = deviceKey,
        )
        deviceStates.clear()
        sessionSideDisplayId = target.targetDisplayId
        return MouseEdgeAutoDecision.Switch(
            targetDisplayId = target.targetDisplayId,
            requestId = requestId,
            targetEntryEdge = target.targetEntryEdge,
            entryFraction = target.entryFraction,
        )
    }

    /** The caller confirms a switch was accepted by Binder for the current [epoch]. */
    fun onSwitchAccepted(requestId: Long) {
        val p = pending
        if (p == null || p.requestId != requestId || p.epoch != epoch) return
        p.sent = true
        // Keep it in flight until real arrival or timeout: delivery is not arrival.
        for (ds in deviceStates.values) ds.armed = false
    }

    /** Absolute deadline of the in-flight request, used by the worker to refuse a late send. */
    fun pendingDeadlineMs(): Long? = pending?.deadlineMs

    /** Epoch snapshot the request was created under (worker must refuse if it changed). */
    fun pendingEpoch(): Long? = pending?.epoch

    /** The Binder transaction failed or the daemon is unavailable: restore the source side. */
    fun onSwitchFailed(requestId: Long, nowMs: Long = -1L) {
        val p = pending
        // Late failure for an old request must not clear a state that was already recovered/newer.
        if (p == null || p.requestId != requestId || p.epoch != epoch) return
        pending = null
        deviceStates.clear()
        val expiresAt = if (nowMs >= 0L) nowMs + recoveryTimeoutMs else p.deadlineMs + recoveryTimeoutMs
        // Delivery is uncertain (Unavailable/timeout): leave a bounded recovery so either side may
        // re-claim, instead of hard-locking the source.
        recovery = Recovery(
            fromDisplayId = p.fromDisplayId,
            toDisplayId = p.toDisplayId,
            deviceKey = p.sourceDeviceKey,
            epoch = p.epoch,
            requestId = p.requestId,
            expiresAtMs = expiresAt,
        )
        sessionSideDisplayId = null
    }

    /**
     * Releases any per-device baseline and recovery locked to a removed physical input device so
     * unplugging or swapping a mouse never stalls auto-crossing.
     */
    fun onInputDeviceRemoved(deviceKey: String = UNKNOWN_DEVICE_KEY) {
        if (deviceKey.isEmpty()) {
            deviceStates.clear()
            if (recovery != null) {
                recovery = null
                sessionSideDisplayId = null
            }
            return
        }
        deviceStates.remove(deviceKey)
        val rec = recovery
        if (rec != null && samePhysicalMouse(deviceKey, rec.deviceKey)) {
            recovery = null
            sessionSideDisplayId = null
        }
    }

    /**
     * @return true when the detach hit an endpoint of the in-flight switch or of a recovery record,
     *   i.e. some queued automatic command for this session must be voided. The match is computed
     *   BEFORE the state is cleared: querying the tracked side afterwards always yields "no match"
     *   because the detach already nulled it.
     */
    fun onWindowDetached(displayId: Int): Boolean {
        val p = pending
        val rec = recovery
        val matchedPending = p != null &&
            (p.fromDisplayId == displayId || p.toDisplayId == displayId)
        val matchedRecovery = rec != null &&
            (rec.fromDisplayId == displayId || rec.toDisplayId == displayId)

        if (matchedPending) {
            pending = null
            sessionSideDisplayId = p.fromDisplayId
        }
        if (sessionSideDisplayId == displayId) {
            sessionSideDisplayId = null
        }
        for (ds in deviceStates.values) {
            if (ds.previous?.displayId == displayId) ds.previous = null
            ds.armed = false
        }
        if (matchedRecovery) {
            recovery = null
        }
        return matchedPending || matchedRecovery
    }

    /** Explicit manual mouse-target selection always wins over any in-flight automatic switch. */
    fun onManualSelection() {
        pending = null
        deviceStates.clear()
        sessionSideDisplayId = null
        recovery = null
        epoch++
    }

    /** Hotplug / rotation / arrangement change / remote-cast switch / daemon restart. */
    fun invalidate() {
        epoch++
        pending = null
        deviceStates.clear()
        sessionSideDisplayId = null
        recovery = null
    }

    /**
     * Daemon rebinding can change `InputDevice.getId()` for the same physical mouse, so identity is
     * compared by the stable device key (descriptor), falling back to "unknown accepts anything".
     */
    private fun samePhysicalMouse(key: String, expected: String): Boolean {
        // Unknown-vs-unknown is tolerated (tests/synthetic). If we know the expected mouse, an empty
        // key is a different (unknown) device and must not claim the recovery.
        if (expected.isEmpty()) return true
        if (key.isEmpty()) return false
        return key == expected
    }

    private fun distanceToNearestEdge(active: ArrangedDisplay, xPx: Int, yPx: Int): Int {
        val left = xPx - active.x
        val top = yPx - active.y
        val right = active.right - 1 - xPx
        val bottom = active.bottom - 1 - yPx
        return minOf(left, top, right, bottom)
    }

    private fun edgeDistance(edge: WorkspaceEdgeSide, active: ArrangedDisplay, xPx: Int, yPx: Int): Int =
        when (edge) {
            WorkspaceEdgeSide.LEFT -> xPx - active.x
            WorkspaceEdgeSide.RIGHT -> active.right - 1 - xPx
            WorkspaceEdgeSide.TOP -> yPx - active.y
            WorkspaceEdgeSide.BOTTOM -> active.bottom - 1 - yPx
        }

    /** Pure geometry helpers kept separate from the state machine (nested object, not a companion). */
    object Geometry {
        /**
         * Converts a display-space hover position into the saved arrangement's desktop pixels.
         *
         * [rawX] / [rawY] come from `MotionEvent.getRawX/getRawY` (display coordinates), while
         * [logicalWidth] / [logicalHeight] are the display's **current** pixel extent (rotation-aware).
         * Scaling the fraction with the saved `Display.Mode` size keeps the mapping correct under
         * overscan / UI-scaling / resolution differences.
         *
         * Returns null for non-finite or unusable input, so injected / relative events cannot map.
         */
        fun displayRawToDesktop(
            active: ArrangedDisplay,
            rawX: Float,
            rawY: Float,
            logicalWidth: Int,
            logicalHeight: Int,
        ): Pair<Int, Int>? {
            if (!rawX.isFinite() || !rawY.isFinite()) return null
            if (logicalWidth <= 0 || logicalHeight <= 0) return null
            if (active.widthPx <= 0 || active.heightPx <= 0) return null
            if (rawX < 0f || rawY < 0f) return null
            if (rawX > logicalWidth - 1 || rawY > logicalHeight - 1) return null
            val xFraction = if (logicalWidth == 1) 0f else rawX / (logicalWidth - 1)
            val yFraction = if (logicalHeight == 1) 0f else rawY / (logicalHeight - 1)
            val desktopX = active.x + (xFraction * (active.widthPx - 1)).roundToInt()
            val desktopY = active.y + (yFraction * (active.heightPx - 1)).roundToInt()
            if (desktopX < active.x || desktopX >= active.right) return null
            if (desktopY < active.y || desktopY >= active.bottom) return null
            return desktopX to desktopY
        }

        /** Whole-screen logical pixels -> saved desktop pixels (1-2 px trigger band). */
        fun logicalBandToDesktopPx(logicalBandPx: Int, logicalExtentPx: Int, desktopExtentPx: Int): Int {
            if (logicalBandPx <= 0 || logicalExtentPx <= 0 || desktopExtentPx <= 0) return 0
            // Round up: a trigger band must never shrink away under downscaling, otherwise the real
            // screen boundary would stop triggering entirely.
            val scaled = (logicalBandPx.toLong() * desktopExtentPx + logicalExtentPx - 1) / logicalExtentPx
            return scaled.coerceIn(0L, desktopExtentPx.toLong()).toInt()
        }

        /** Default inward inset (logical px) from the destination edge so arrival never bounces back. */
        const val DEFAULT_ENTRY_INSET_PX = 6

        /**
         * Computes the logical target cursor coordinates `(x, y)` on the destination display along
         * [targetEntryEdge] at [entryFraction] (`0f..1f`), inset inward by [insetPx] so the cursor
         * appears directly at the entry edge without triggering an immediate bounce-back.
         */
        fun targetEntryPoint(
            targetEntryEdge: WorkspaceEdgeSide,
            entryFraction: Float,
            targetWidthPx: Int,
            targetHeightPx: Int,
            insetPx: Int = DEFAULT_ENTRY_INSET_PX,
        ): Pair<Float, Float>? {
            if (targetWidthPx <= 0 || targetHeightPx <= 0) return null
            val frac = if (entryFraction.isFinite()) entryFraction.coerceIn(0f, 1f) else 0.5f
            val maxX = (targetWidthPx - 1).coerceAtLeast(0)
            val maxY = (targetHeightPx - 1).coerceAtLeast(0)
            val insetX = insetPx.coerceIn(0, maxX / 2)
            val insetY = insetPx.coerceIn(0, maxY / 2)
            return when (targetEntryEdge) {
                WorkspaceEdgeSide.LEFT -> {
                    val y = (frac * maxY).coerceIn(insetY.toFloat(), (maxY - insetY).toFloat())
                    insetX.toFloat() to y
                }
                WorkspaceEdgeSide.RIGHT -> {
                    val y = (frac * maxY).coerceIn(insetY.toFloat(), (maxY - insetY).toFloat())
                    (maxX - insetX).toFloat() to y
                }
                WorkspaceEdgeSide.TOP -> {
                    val x = (frac * maxX).coerceIn(insetX.toFloat(), (maxX - insetX).toFloat())
                    x to insetY.toFloat()
                }
                WorkspaceEdgeSide.BOTTOM -> {
                    val x = (frac * maxX).coerceIn(insetX.toFloat(), (maxX - insetX).toFloat())
                    x to (maxY - insetY).toFloat()
                }
            }
        }

        /** Maps [WorkspaceEdgeSide] to the Binder wire constant (`BridgeProtocol.MouseEntryEdge`). */
        fun edgeToProtocolCode(edge: WorkspaceEdgeSide): Int = when (edge) {
            WorkspaceEdgeSide.LEFT -> 1
            WorkspaceEdgeSide.TOP -> 2
            WorkspaceEdgeSide.RIGHT -> 3
            WorkspaceEdgeSide.BOTTOM -> 4
        }
    }
}
