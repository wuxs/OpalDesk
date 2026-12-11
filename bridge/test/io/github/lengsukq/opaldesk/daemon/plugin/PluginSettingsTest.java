package io.github.lengsukq.opaldesk.daemon.plugin;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings;
import io.github.lengsukq.opaldesk.extensions.moonlight.MoonlightExtensionImpl;
import io.github.lengsukq.opaldesk.extensions.ipv6.Ipv6ExtensionImpl;
import java.io.IOException;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class PluginSettingsTest {
    private static PluginSettings.Option panel(String id) {
        return new PluginSettings.Option(id, PluginSettings.Kind.HOST_PANEL, "设置", "Settings", "", "");
    }
    @Test public void acceptsRealPluginDeclarations() throws Exception {
        assertEquals("streaming", PluginSettingsPolicy.validate("moonlight",
                new MoonlightExtensionImpl().settings()).options.get(0).id);
        var ipv6 = PluginSettingsPolicy.validate("ipv6", new Ipv6ExtensionImpl().settings());
        assertEquals(6, ipv6.options.size());
        assertEquals("ddns", ipv6.options.get(1).id);
    }
    @Test public void rejectsCrossPluginUnknownAndDuplicatePanels() {
        assertThrows(IOException.class, () -> PluginSettingsPolicy.validate("moonlight", new PluginSettings(List.of(panel("ddns")))));
        assertThrows(IOException.class, () -> PluginSettingsPolicy.validate("ipv6", new PluginSettings(List.of(panel("unknown")))));
        assertThrows(IllegalArgumentException.class, () -> new PluginSettings(List.of(panel("ddns"),panel("ddns"))));
        assertThrows(IllegalArgumentException.class, () -> panel("../other"));
        assertThrows(IllegalArgumentException.class, () -> new PluginSettings.Option("info", PluginSettings.Kind.INFO, "a", "b\n", "", ""));
    }
}
