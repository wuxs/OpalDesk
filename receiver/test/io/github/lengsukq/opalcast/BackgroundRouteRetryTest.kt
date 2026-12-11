package io.github.lengsukq.opalcast

import io.github.lengsukq.opalcast.net.BackgroundRouteRetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundRouteRetryTest {
    @Test fun thirdEndpointIsTriedBeforeEitherFailedEndpointIsRetried() {
        val cycle = BackgroundRouteRetry()
        val eligible = linkedSetOf("usb", "wifi", "vpn")
        var current = "usb"
        val order = mutableListOf<String>()
        repeat(5) {
            current = requireNotNull(cycle.nextRoute(current, eligible))
            order += current
        }
        assertEquals(listOf("wifi", "vpn", "usb", "wifi", "vpn"), order)
    }

    @Test fun eligibilityIsReevaluatedWhenRoutesAppearOrLoseTrust() {
        val cycle = BackgroundRouteRetry()
        assertEquals("wifi", cycle.nextRoute("usb", setOf("usb", "wifi")))
        assertEquals("vpn", cycle.nextRoute("wifi", setOf("usb", "vpn")))
        assertEquals("vpn", cycle.nextRoute("vpn", setOf("vpn")))
        assertNull(cycle.nextRoute("vpn", emptySet()))
    }

    @Test fun oneOutageHasOneBudgetAndSuccessResetsTheHistory() {
        val cycle = BackgroundRouteRetry()
        val routes = linkedSetOf("usb", "wifi", "vpn")
        cycle.nextRoute("usb", routes)
        cycle.nextRoute("wifi", routes)
        assertEquals(listOf(5000L, 10000L, 20000L, 40000L, 40000L),
            List(5) { cycle.nextDelayMillis() })
        assertNull(cycle.nextDelayMillis())
        cycle.reset()
        assertEquals(5000L, cycle.nextDelayMillis())
        assertEquals("usb", cycle.nextRoute("wifi", routes))
    }
}
