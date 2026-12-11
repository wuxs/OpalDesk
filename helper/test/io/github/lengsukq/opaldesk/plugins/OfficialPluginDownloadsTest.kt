package io.github.lengsukq.opaldesk.plugins

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class OfficialPluginDownloadsTest {
    @Test fun allowsOnlyHttpsOfficialDownloadHosts() {
        assertTrue(OfficialPluginDownloads.allowed(URI(OfficialPluginDownloads.MOONLIGHT_URL)))
        assertTrue(OfficialPluginDownloads.allowed(URI("https://release-assets.githubusercontent.com/file?token=a")))
        listOf("http://github.com/file", "https://github.com.evil.test/file",
            "https://github.com@evil.test/file", "https://user@github.com/file",
            "https://github.com:8080/file", "https://raw.githubusercontent.com/file",
            "https://github.com/file#fragment").forEach {
            assertFalse(it, OfficialPluginDownloads.allowed(URI(it)))
        }
    }
}
