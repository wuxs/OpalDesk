package io.github.lengsukq.opaldesk.external

import org.junit.Assert.*
import org.junit.Test

class AirMouseWindowQueueTest {
    @Test fun latestMoveAndButtonEdgesKeepOrder() {
        val work = ArrayDeque<Runnable>()
        val events = mutableListOf<String>()
        val queue = AirMouseWindowQueue { work.addLast(it) }
        repeat(100) { n -> queue.submit("hover") { events.add("hover$n") } }
        queue.submit(null) { events.add("down") }
        repeat(100) { n -> queue.submit("drag") { events.add("drag$n") } }
        queue.submit(null) { events.add("up") }
        assertEquals(4,work.size)
        while(work.isNotEmpty()) work.removeFirst().run()
        assertEquals(listOf("hover99","down","drag99","up"),events)
    }
    @Test fun pauseDiscardsPendingMovesButPreservesReleaseEdges() {
        val work = ArrayDeque<Runnable>()
        val events = mutableListOf<Int>()
        val queue = AirMouseWindowQueue { work.addLast(it) }
        repeat(20) { n -> queue.submit(n) { events.add(n) } }
        assertEquals(4,work.size)
        queue.discardPendingMoves()
        queue.submit(null) { events.add(-1) }
        while(work.isNotEmpty()) work.removeFirst().run()
        assertEquals(listOf(-1),events)
    }
    @Test fun scopedSecondaryNeverLeaksToOrdinaryInput() {
        assertFalse(AirMouseDispatchScope.active)
        AirMouseDispatchScope.run {
            assertTrue(AirMouseDispatchScope.active)
            assertFalse(AirMouseDispatchScope.secondary)
            AirMouseDispatchScope.run(secondary = true) {
                assertTrue(AirMouseDispatchScope.secondary)
            }
            assertFalse(AirMouseDispatchScope.secondary)
        }
        assertFalse(AirMouseDispatchScope.active)
    }
}
