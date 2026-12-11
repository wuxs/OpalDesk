package io.github.lengsukq.opaldesk.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpalCastPeerSessionAudioTest {
    @Test
    fun playbackSessionsRequestAudioButCatalogDoesNot() {
        assertTrue(OpalCastPeerClient.defaultAudioEnabled(OpalCastPeerClient.SESSION_ROLE_DESKTOP))
        assertTrue(OpalCastPeerClient.defaultAudioEnabled(OpalCastPeerClient.SESSION_ROLE_STANDALONE_APP))
        assertFalse(OpalCastPeerClient.defaultAudioEnabled(OpalCastPeerClient.SESSION_ROLE_APP_CATALOG))
        assertFalse(OpalCastPeerClient.defaultAudioEnabled("unknown"))
    }
}
