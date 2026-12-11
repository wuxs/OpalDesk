package io.github.lengsukq.opaldesk.automation

import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AutomationGatewayTest {
    @Test fun disconnectedSnapshotDoesNotExposeCachedSceneOrPeerData() {
        val snapshot = AutomationGateway.snapshotOf(
            DaemonStatus(), CompositorScene(seq = 42),
            RemoteStreamStatus(connected = true, peerName = "private", lanIp = "192.168.1.2"),
        )
        assertFalse(snapshot.getJSONObject("scene").getBoolean("available"))
        assertFalse(snapshot.getJSONObject("scene").has("sequence"))
        assertFalse(snapshot.getJSONObject("cast").getBoolean("connected"))
        assertFalse(snapshot.toString().contains("private"))
        assertFalse(snapshot.toString().contains("192.168.1.2"))
    }

    @Test fun waitsForNewSequenceAndRejectsDisconnectedCache() = runBlocking {
        val status = MutableStateFlow(DaemonStatus(connected = true))
        val scene = MutableStateFlow(CompositorScene(seq = 12))
        val gateway = AutomationGateway(status, scene, MutableStateFlow(RemoteStreamStatus()))
        assertEquals("changed", gateway.waitForSceneAfter(11, 1000).getString("outcome"))
        assertEquals("timeout", gateway.waitForSceneAfter(12, 20).getString("outcome"))
        status.value = DaemonStatus()
        assertEquals("disconnected", gateway.waitForSceneAfter(11, 1000).getString("outcome"))
    }
}
