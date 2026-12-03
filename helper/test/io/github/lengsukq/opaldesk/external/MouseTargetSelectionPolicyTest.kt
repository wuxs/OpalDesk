package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The UI's third option must never leak into the daemon protocol: `SET_MOUSE_TARGET` accepts
 * LOCAL(0)/EXTERNAL(1) only, while 2 is the transient `PIN_LOCAL_DISPLAY0` lifecycle op. These tests
 * pin that contract, and that a manual click always clears the auto flag in one step while the auto
 * click preserves the manual fallback.
 */
class MouseTargetSelectionPolicyTest {
    @Test
    fun selectedIndexPrefersAutoAndKeepsManualFallback() {
        assertEquals(MouseTargetSelectionPolicy.OPTION_LOCAL, MouseTargetSelectionPolicy.selectedIndex(false, 0))
        assertEquals(MouseTargetSelectionPolicy.OPTION_EXTERNAL, MouseTargetSelectionPolicy.selectedIndex(false, 1))
        assertEquals(MouseTargetSelectionPolicy.OPTION_AUTO, MouseTargetSelectionPolicy.selectedIndex(true, 0))
        assertEquals(MouseTargetSelectionPolicy.OPTION_AUTO, MouseTargetSelectionPolicy.selectedIndex(true, 1))
    }

    @Test
    fun manualClickDisablesAutoInTheSamePlan() {
        val local = MouseTargetSelectionPolicy.planFor(MouseTargetSelectionPolicy.OPTION_LOCAL, currentManualMode = 1)
        assertFalse(local.autoEnabled)
        assertEquals(0, local.manualMode)

        val ext = MouseTargetSelectionPolicy.planFor(MouseTargetSelectionPolicy.OPTION_EXTERNAL, currentManualMode = 0)
        assertFalse(ext.autoEnabled)
        assertEquals(1, ext.manualMode)
    }

    @Test
    fun autoClickPreservesManualFallback() {
        val fromLocal = MouseTargetSelectionPolicy.planFor(MouseTargetSelectionPolicy.OPTION_AUTO, currentManualMode = 0)
        assertTrue(fromLocal.autoEnabled)
        assertEquals(0, fromLocal.manualMode)

        val fromExternal = MouseTargetSelectionPolicy.planFor(MouseTargetSelectionPolicy.OPTION_AUTO, currentManualMode = 1)
        assertTrue(fromExternal.autoEnabled)
        assertEquals(1, fromExternal.manualMode)
    }

    @Test
    fun autoIndexNeverProducesADaemonMode() {
        assertNull(MouseTargetSelectionPolicy.daemonModeFor(MouseTargetSelectionPolicy.OPTION_AUTO))
        assertNull(MouseTargetSelectionPolicy.daemonModeFor(-1))
        assertNull(MouseTargetSelectionPolicy.daemonModeFor(2))
        assertNull(MouseTargetSelectionPolicy.daemonModeFor(3))
        assertNull(MouseTargetSelectionPolicy.daemonModeFor(4))
        // The two manual options keep their existing wire values.
        assertEquals(0, MouseTargetSelectionPolicy.daemonModeFor(0))
        assertEquals(1, MouseTargetSelectionPolicy.daemonModeFor(1))
    }

    @Test
    fun fullClickSequenceNeverSendsPinMode() {
        // Walk every segment a user can tap, in every starting state, and collect what would be sent.
        val sent = mutableListOf<Int>()
        for (startAuto in listOf(false, true)) {
            for (startManual in 0..1) {
                for (clicked in 0 until MouseTargetSelectionPolicy.OPTION_COUNT) {
                    val plan = MouseTargetSelectionPolicy.planFor(clicked, startManual)
                    val mode = MouseTargetSelectionPolicy.daemonModeFor(clicked)
                    if (mode != null) {
                        sent += mode
                    }
                    // Auto never sends anything; manual always sends exactly its own 0/1 side.
                    if (plan.autoEnabled) assertNull(mode) else assertEquals(clicked, mode)
                    assertTrue(sent.all { it == 0 || it == 1 })
                }
            }
        }
    }
}
