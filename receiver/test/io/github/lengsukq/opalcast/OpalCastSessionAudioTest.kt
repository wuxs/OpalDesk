package io.github.lengsukq.opalcast

import io.github.lengsukq.opalcast.net.OpalCastClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpalCastSessionAudioTest {
    @Test
    fun playbackSessionsRequestAudioButCatalogDoesNot() {
        assertTrue(OpalCastClient.defaultAudioEnabled(OpalCastClient.SESSION_ROLE_DESKTOP))
        assertTrue(OpalCastClient.defaultAudioEnabled(OpalCastClient.SESSION_ROLE_STANDALONE_APP))
        assertFalse(OpalCastClient.defaultAudioEnabled(OpalCastClient.SESSION_ROLE_APP_CATALOG))
        assertFalse(OpalCastClient.defaultAudioEnabled("unknown"))
    }
}
