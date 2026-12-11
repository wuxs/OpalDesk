package io.github.lengsukq.opaldesk.plugins

import io.github.lengsukq.opaldesk.OfficialPluginState
import io.github.lengsukq.opaldesk.settings.DexSettingsCategory
import io.github.lengsukq.opaldesk.settings.filterDexSettingsCategories
import org.junit.Assert.*
import org.junit.Test

class OfficialPluginCatalogTest {
    @Test fun idsAndVersionStateAreIndependent() {
        val moon = requireNotNull(OfficialPluginCatalog.find("moonlight"))
        val ipv6 = requireNotNull(OfficialPluginCatalog.find("ipv6"))
        assertEquals(2, OfficialPluginCatalog.entries.map { it.id }.distinct().size)
        val state = OfficialPluginState(supported = true, version = 1000000, ipv6Supported = true, ipv6Version = 2000000)
        assertEquals(1000000L, moon.version(state))
        assertEquals(2000000L, ipv6.version(state))
        assertTrue(moon.supported(state))
        assertNull(OfficialPluginCatalog.find("../other"))
        assertEquals(OfficialPluginDownloads.MOONLIGHT_URL, moon.releaseUrl)
        assertEquals(OfficialPluginDownloads.IPV6_URL, ipv6.releaseUrl)
        assertTrue(filterDexSettingsCategories("moonlight").contains(DexSettingsCategory.PLUGINS))
    }
}
