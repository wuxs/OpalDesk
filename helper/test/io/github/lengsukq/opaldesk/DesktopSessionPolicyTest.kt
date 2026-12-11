package io.github.lengsukq.opaldesk

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class DesktopSessionPolicyTest {
    @Test fun completeTransitionMatrix() {
        for (current in DesktopSessionMode.entries) {
            for (target in DesktopSessionMode.entries.filter { it != DesktopSessionMode.IDLE }) {
                val expected = when {
                    current == target -> DesktopSessionDecision.KEEP
                    current == DesktopSessionMode.IDLE -> DesktopSessionDecision.START
                    else -> DesktopSessionDecision.EXIT_CURRENT_FIRST
                }
                assertEquals("$current -> $target", expected, DesktopSessionPolicy.transition(current, target))
            }
        }
    }

    @Test fun localEntryAndIndependentFeatures() {
        for (mode in DesktopSessionMode.entries) {
            assertEquals(mode == DesktopSessionMode.IDLE || mode == DesktopSessionMode.LOCAL,
                DesktopSessionPolicy.allows(mode, DesktopSessionCapability.LOCAL_DESKTOP))
            assertTrue(DesktopSessionPolicy.allows(mode, DesktopSessionCapability.BACKGROUND_CONNECTION))
            assertTrue(DesktopSessionPolicy.allows(mode, DesktopSessionCapability.FILE_TRANSFER))
        }
    }

    @Test fun observedSessionPriorityAndWirelessClassification() {
        assertEquals(DesktopSessionMode.WIRELESS, DesktopSessionPolicy.resolve(false, false, false, true, true))
        assertEquals(DesktopSessionMode.WIRED, DesktopSessionPolicy.resolve(false, false, false, true, false))
        assertEquals(DesktopSessionMode.REMOTE_DESKTOP, DesktopSessionPolicy.resolve(true, true, false, true, true, true))
        assertEquals(DesktopSessionMode.REMOTE_APP, DesktopSessionPolicy.resolve(true, false, false, true, false))
        assertEquals(DesktopSessionMode.MOONLIGHT, DesktopSessionPolicy.resolve(false, false, true, false, false))
        assertEquals(DesktopSessionMode.LOCAL, DesktopSessionPolicy.resolve(false, false, false, false, false, true))
        assertEquals(DesktopSessionMode.IDLE, DesktopSessionPolicy.resolve(false, false, false, false, false))
    }

    @Test fun releaseMustBelongToTheCurrentOwner() {
        val lease = DesktopSessionLease()
        val local = Any()
        val tv = Any()
        assertTrue(lease.claim(local, DesktopSessionMode.LOCAL))
        assertTrue(lease.claim(local, DesktopSessionMode.LOCAL))
        assertFalse(lease.claim(tv, DesktopSessionMode.WIRELESS))
        lease.release(tv)
        assertEquals(DesktopSessionMode.LOCAL, lease.current())
        lease.release(local)
        assertTrue(lease.claim(tv, DesktopSessionMode.WIRELESS))
        lease.release(local)
        assertEquals(DesktopSessionMode.WIRELESS, lease.current())
        lease.release(tv)
        assertEquals(DesktopSessionMode.IDLE, lease.current())
    }

    @Test fun concurrentClaimsHaveOnlyOneWinner() {
        val lease = DesktopSessionLease()
        val start = CountDownLatch(1)
        val wins = AtomicInteger()
        val threads = listOf(DesktopSessionMode.LOCAL, DesktopSessionMode.WIRELESS).map { mode ->
            Thread {
                start.await()
                if (lease.claim(Any(), mode)) wins.incrementAndGet()
            }.apply { start() }
        }
        start.countDown()
        threads.forEach { it.join(2000) }
        assertTrue(threads.none { it.isAlive })
        assertEquals(1, wins.get())
    }
}
