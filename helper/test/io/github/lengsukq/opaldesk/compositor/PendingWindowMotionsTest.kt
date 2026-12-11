package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class PendingWindowMotionsTest {
    private class Scheduler {
        var now = 0L
        var nextId = 0
        val tasks = linkedMapOf<Int, () -> Unit>()
        fun schedule(delay: Long, callback: () -> Unit): () -> Unit {
            assertTrue(delay > 0)
            val id = nextId++
            tasks[id] = callback
            return { tasks.remove(id) }
        }
        fun store() = PendingWindowMotions<String>(2, 100L, { now }, ::schedule)
    }

    @Test fun consumingEntryCancelsItsExpiry() {
        val clock = Scheduler()
        val store = clock.store()
        store.put(1, "bitmap")
        assertEquals(1, clock.tasks.size)
        assertEquals("bitmap", store.take(1))
        assertNull(store.take(1))
        assertTrue(clock.tasks.isEmpty())
    }

    @Test fun evictionAndDisposalReleasePendingCallbacks() {
        val clock = Scheduler()
        val store = clock.store()
        store.put(1, "one")
        store.put(2, "two")
        store.put(3, "three")
        assertNull(store.peek(1))
        assertEquals(2, clock.tasks.size)
        store.clear()
        assertNull(store.peek(2))
        assertNull(store.peek(3))
        assertTrue(clock.tasks.isEmpty())
    }

    @Test fun oldCallbackCannotExpireReplacementAtSameTimestamp() {
        val clock = Scheduler()
        val store = clock.store()
        store.put(1, "old")
        val staleCallback = clock.tasks.values.single()
        store.put(1, "new")
        staleCallback()
        assertEquals("new", store.peek(1))
        assertEquals(1, clock.tasks.size)
    }

    @Test fun elapsedTimeoutCannotDeliverStaleSnapshot() {
        val clock = Scheduler()
        val store = clock.store()
        store.put(1, "old")
        clock.now = 100L
        assertNull(store.take(1))
        assertTrue(clock.tasks.isEmpty())
    }

    @Test fun expiryReleasesEntryAndTimer() {
        val clock = Scheduler()
        val store = clock.store()
        store.put(1, "one")
        clock.now = 100L
        clock.tasks.values.single()()
        assertNull(store.peek(1))
        assertTrue(clock.tasks.isEmpty())
    }
}
