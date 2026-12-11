package io.github.lengsukq.opalcast

import io.github.lengsukq.opalcast.ui.CastUpdateJobs
import org.junit.Assert.*
import org.junit.Test

class CastUpdateJobsTest {
    @Test fun completionReleasesOwnerBeforeUiOnSuccessAndFailure() {
        listOf(false, true).forEach { fail ->
            val jobs = CastUpdateJobs<Any>()
            val job = Any()
            lateinit var callback: () -> Unit
            var delivered = false
            jobs.start(job) {
                jobs.run(job, { if (fail) error("download failed") else 42 }, { callback = it }) { result ->
                    assertNull(jobs.current)
                    assertEquals(fail, result.isFailure)
                    delivered = true
                }
            }
            assertSame(job, jobs.current)
            jobs.start(Any()) { error("must not start while cleanup is pending") }
            callback()
            assertTrue(delivered)
            assertNull(jobs.current)
        }
    }

    @Test fun staleCallbackCannotUnlockLaterJobAfterCancellation() {
        val jobs = CastUpdateJobs<Any>()
        val old = Any()
        val next = Any()
        lateinit var callback: () -> Unit
        var deliveries = 0
        jobs.start(old) {
            jobs.run(old, { throw java.util.concurrent.CancellationException() }, { callback = it }) {
                assertTrue(it.isFailure)
                deliveries++
            }
        }
        callback()
        jobs.start(next) {}
        callback()
        assertEquals(1, deliveries)
        assertSame(next, jobs.current)
    }

    @Test fun failedSetupAndFailedDispatchBothFreeOwner() {
        val jobs = CastUpdateJobs<Any>()
        val job = Any()
        assertTrue(runCatching { jobs.start(job) { error("cannot show dialog") } }.isFailure)
        assertNull(jobs.current)
        jobs.start(job) {}
        assertTrue(runCatching { jobs.run(job, { true }, { error("cannot dispatch") }) {} }.isFailure)
        assertNull(jobs.current)
    }
}
