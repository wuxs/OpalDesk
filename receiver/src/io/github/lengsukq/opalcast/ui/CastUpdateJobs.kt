package io.github.lengsukq.opalcast.ui

import java.util.concurrent.atomic.AtomicReference

/** One shared installer cache, so even a cancelled job owns the slot until its worker unwinds. */
internal class CastUpdateJobs<J : Any> {
    private val active = AtomicReference<J?>()
    val current: J? get() = active.get()

    fun start(job: J, setup: () -> Unit) {
        if (!active.compareAndSet(null, job)) return
        try {
            setup()
        } catch (e: Throwable) {
            active.compareAndSet(job, null)
            throw e
        }
    }

    fun <T> run(job: J, work: () -> T, post: (() -> Unit) -> Unit, done: (Result<T>) -> Unit) {
        val result = runCatching(work)
        try {
            post {
                if (active.compareAndSet(job, null)) done(result)
            }
        } catch (e: Throwable) {
            active.compareAndSet(job, null)
            throw e
        }
    }
}
