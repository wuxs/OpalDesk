package io.github.lengsukq.opaldesk.external

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * task10 root cause 3: an old binder's replay used to bump the global manual generation before its
 * identity check, making a newer binder's live manual command Stale even though the replay sent
 * nothing. These rules pin the corrected ordering.
 */
class MouseTargetReplayPolicyTest {

    @Test
    fun replayNeverBumpsTheLiveManualGeneration() {
        assertFalse(MouseTargetReplayPolicy.replayMayBumpGeneration())
    }

    @Test
    fun supersededReplayDoesNotCancelANewerLiveManual() {
        // Old binder A schedules a replay; meanwhile a live manual command bumps the generation on
        // binder B. A must not proceed, and must not affect B's command or readiness.
        assertFalse(
            MouseTargetReplayPolicy.replayMayProceed(
                currentBinderIsScheduled = false,      // A is no longer the current service
                manualGenerationStillEqual = false,
                hasManualTargetToReplay = true,
            ),
        )
        // The live manual command on B still runs: its own generation is current by construction.
        assertTrue(
            MouseTargetReplayPolicy.replayMayProceed(
                currentBinderIsScheduled = true,
                manualGenerationStillEqual = true,
                hasManualTargetToReplay = false,       // live command is not a replay
            ),
        )
    }

    @Test
    fun pinReplayIsNotGatedByManualGeneration() {
        // Manual selection superseded the target generation, but Display 0 pinning must still replay.
        assertTrue(
            MouseTargetReplayPolicy.replayMayProceed(
                currentBinderIsScheduled = true,
                manualGenerationStillEqual = false,
                hasManualTargetToReplay = false,
            ),
        )
        // ...while the manual target part of the same replay is skipped.
        assertFalse(
            MouseTargetReplayPolicy.replayMayProceed(
                currentBinderIsScheduled = true,
                manualGenerationStillEqual = false,
                hasManualTargetToReplay = true,
            ),
        )
    }

    @Test
    fun readinessAndSendMustUseTheSameBinder() {
        val binderA = Any()
        val binderB = Any()
        assertTrue(MouseTargetReplayPolicy.sameBinderForReadinessAndSend(binderA, binderA))
        // A ready on A but the SET would go to not-yet-ready B: refuse.
        assertFalse(MouseTargetReplayPolicy.sameBinderForReadinessAndSend(binderA, binderB))
        assertFalse(MouseTargetReplayPolicy.sameBinderForReadinessAndSend(null, binderB))
    }

    @Test
    fun lateOldBinderCannotClearANewerBinderReadiness() {
        assertFalse(MouseTargetReplayPolicy.mayMarkReplayCompleted(currentBinderIsScheduled = false))
        assertTrue(MouseTargetReplayPolicy.mayMarkReplayCompleted(currentBinderIsScheduled = true))
    }

    @Test
    fun policyAndWorkerAgreeOnExpiry() {
        // Policy uses now >= deadline; the worker must use the same comparison.
        assertTrue(MouseTargetReplayPolicy.isExpired(1_500L, 1_500L))
        assertTrue(MouseTargetReplayPolicy.isExpired(1_501L, 1_500L))
        assertFalse(MouseTargetReplayPolicy.isExpired(1_499L, 1_500L))
    }
}
