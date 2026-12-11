package io.github.lengsukq.opaldesk.external

import android.content.Context
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.prefs.AppPrefs

/**
 * Single source of truth for the mouse-target UI's **three** options.
 *
 * Index 0/1 are the two manual options that already existed (`MOUSE_TARGET_LOCAL` /
 * `MOUSE_TARGET_EXTERNAL`). Index [OPTION_AUTO] only flips the independent persisted auto flag; the
 * manual value stays untouched as the fallback, and **no daemon command is issued for it**.
 *
 * This mapping is deliberately pure so a JVM test can prove that the auto index can never leak into
 * `SET_MOUSE_TARGET`, whose payload only accepts LOCAL/EXTERNAL (2 is PIN_LOCAL_DISPLAY0).
 */
object MouseTargetSelectionPolicy {
    const val OPTION_LOCAL = 0
    const val OPTION_EXTERNAL = 1
    const val OPTION_AUTO = 2
    const val OPTION_COUNT = 3

    data class Plan(val autoEnabled: Boolean, val manualMode: Int)

    /** Selected segment for the persisted state (auto wins over the stored manual fallback). */
    fun selectedIndex(autoEnabled: Boolean, manualMode: Int): Int =
        if (autoEnabled) OPTION_AUTO else manualMode.coerceIn(OPTION_LOCAL, OPTION_EXTERNAL)

    /**
     * What a segment click means.
     *
     * Selecting AUTO keeps the previous manual mode as fallback; selecting a manual mode clears the
     * auto flag in the same edit so the two can never disagree.
     */
    fun planFor(clickedIndex: Int, currentManualMode: Int): Plan {
        val fallback = currentManualMode.coerceIn(OPTION_LOCAL, OPTION_EXTERNAL)
        return when (clickedIndex) {
            OPTION_LOCAL -> Plan(autoEnabled = false, manualMode = OPTION_LOCAL)
            OPTION_EXTERNAL -> Plan(autoEnabled = false, manualMode = OPTION_EXTERNAL)
            OPTION_AUTO -> Plan(autoEnabled = true, manualMode = fallback)
            else -> Plan(autoEnabled = false, manualMode = fallback)
        }
    }

    /**
     * The `SET_MOUSE_TARGET` mode for a manual segment, or null when this index must not be sent.
     *
     * Returning null for the auto index is the hard guarantee that the UI never sends `2`.
     */
    fun daemonModeFor(index: Int): Int? = when (index) {
        OPTION_LOCAL -> OPTION_LOCAL
        OPTION_EXTERNAL -> OPTION_EXTERNAL
        else -> null
    }
}

/**
 * Applies one three-state segment click once, for every selector in the app.
 *
 * Manual: persists fallback + clears auto, then performs the exact manual switch the two-option UI
 * already performed (same toast callback contract: bound mouse count, 0 when unavailable).
 * Auto: persists only the auto flag; routing is left to [MouseEdgeAutoController]. Explicitly
 * ending a temporary input rescue restores the saved manual fallback before auto routing resumes.
 */
internal fun applyMouseTargetSelection(
    ctx: Context,
    clickedIndex: Int,
    activeExternalDisplayId: Int,
    currentManualMode: Int = AppPrefs.getMouseTarget(ctx),
    onManualResult: ((Int) -> Unit)? = null,
): MouseTargetSelectionPolicy.Plan {
    val plan = MouseTargetSelectionPolicy.planFor(clickedIndex, currentManualMode)
    if (clickedIndex !in 0 until MouseTargetSelectionPolicy.OPTION_COUNT) return plan
    val rescueDisplayId = ExternalInputRescue.session.value?.displayId?.takeIf(ExternalInputRescue::owns)
    // Capture BEFORE writing prefs: the auto flag decides whether this click must reset the tracked
    // side. A manual hover may already have pinned the side to Display 0 while the pointer is really
    // on the external panel, so entering auto must start from a clean slate.
    val wasAuto = AppPrefs.isMouseAutoEdgeEnabled(ctx)
    // One atomic write: the two flows never disagree for an observer in between.
    AppPrefs.setMouseTargetSelection(ctx, plan.autoEnabled, plan.manualMode)
    if (plan.autoEnabled) {
        // Queue fallback restoration while rescue still suspends auto, then let the observer
        // enqueue the re-enable after it. Both commands share desktopControlExec.
        if (rescueDisplayId != null) {
            BridgeClient.setMouseTargetAsync(plan.manualMode, rescueDisplayId)
            ExternalInputRescue.clear()
        }
        if (wasAuto && rescueDisplayId == null) {
            // Re-selecting auto keeps pending/armed/epoch exactly as they are.
            MouseEdgeAutoController.onAutoOptionSelected(ctx)
        } else {
            // false -> true: drop any stale side/pending/queued auto from manual mode.
            MouseEdgeAutoController.invalidate("manual->auto entering automatic mode")
        }
        return plan
    }
    // A deliberate manual selection supersedes rescue; auto is already disabled above.
    ExternalInputRescue.clear()
    MouseEdgeAutoController.onManualTargetSelection(ctx)

    val daemonMode = MouseTargetSelectionPolicy.daemonModeFor(clickedIndex) ?: return plan
    val displayId = rescueDisplayId ?: activeExternalDisplayId
    BridgeClient.setMouseTargetAsync(daemonMode, displayId, onManualResult)
    return plan
}

/**
 * Pure rules for the serialized `SET_MOUSE_TARGET` queue:
 * - a target intent (manual or automatic) is dropped only by **its own** staleness domain;
 * - pin lifecycle commands are never dropped and never drop a target intent;
 * - an automatic switch additionally requires a still-valid session/owner at send time;
 * - a host teardown releases routing only when it still owns the live physical session.
 */
object MouseTargetQueuePolicy {
    /** Automatic vs manual intents have independent generations; pin lifecycle has none. */
    enum class IntentKind { MANUAL_TARGET, AUTO_TARGET, PIN_LIFECYCLE }

    /** True when a queued command may proceed to the Binder call. */
    fun shouldSend(
        kind: IntentKind,
        generationCurrent: Boolean,
        autoValiditySatisfied: Boolean,
    ): Boolean = when (kind) {
        IntentKind.PIN_LIFECYCLE -> true
        IntentKind.MANUAL_TARGET -> generationCurrent
        IntentKind.AUTO_TARGET -> generationCurrent && autoValiditySatisfied
    }

    /**
     * Auto intents are session-scoped and must never be written to the reconnect replay slot, while
     * manual intents keep the existing replay contract.
     */
    fun shouldPersistForReplay(kind: IntentKind): Boolean = kind != IntentKind.AUTO_TARGET

    /** Owner-token based release decision when a presentation host tears down. */
    fun shouldReleaseOnTeardown(ownsLiveSession: Boolean, anotherPhysicalHostActive: Boolean): Boolean =
        ownsLiveSession || !anotherPhysicalHostActive

    /** Voiding automatic intents must leave manual intent and pin lifecycle intact. */
    fun invalidateAutoKeeps(kind: IntentKind): Boolean = kind != IntentKind.AUTO_TARGET
}
