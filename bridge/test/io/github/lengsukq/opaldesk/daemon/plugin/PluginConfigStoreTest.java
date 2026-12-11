package io.github.lengsukq.opaldesk.daemon.plugin;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings;
import io.github.lengsukq.opaldesk.extensions.ipv6.Ipv6ExtensionImpl;
import io.github.lengsukq.opaldesk.extensions.moonlight.MoonlightExtensionImpl;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PluginConfigStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    @Test public void persistsPerPluginAndResetsOnlyOwnValues() throws Exception {
        var dir = tmp.newFolder().toPath();
        var store = new PluginConfigStore(dir);
        var ipv6 = new Ipv6ExtensionImpl();
        var moon = new MoonlightExtensionImpl();
        assertEquals("4", store.read("ipv6", ipv6.settings()).get("pending_limit"));
        store.change("ipv6", ipv6.settings(), "pending_limit", "2");
        store.change("ipv6", ipv6.settings(), "invite_minutes", "1");
        store.change("moonlight", moon.settings(), "show_diagnostics", "false");
        var values = new PluginConfigStore(dir).read("ipv6", ipv6.settings());
        var policy = PublicIpv6PluginPolicy.fromLimits(ipv6.limits(values));
        assertEquals(2, policy.pendingLimit);
        assertEquals(60000, policy.invitationTtlMs);
        store.change("ipv6", ipv6.settings(), "reset_settings", "");
        assertEquals("4", store.read("ipv6", ipv6.settings()).get("pending_limit"));
        assertEquals("false", store.read("moonlight", moon.settings()).get("show_diagnostics"));
    }
    @Test public void rejectsInvalidValuesUnknownOptionsAndPathTraversal() throws Exception {
        var store = new PluginConfigStore(tmp.newFolder().toPath());
        var schema = new Ipv6ExtensionImpl().settings();
        assertThrows(IOException.class, () -> store.change("ipv6", schema, "pending_limit", "9"));
        assertThrows(IOException.class, () -> store.change("ipv6", schema, "invite_minutes", "0"));
        assertThrows(IOException.class, () -> store.change("ipv6", schema, "public_access", "true"));
        assertThrows(IOException.class, () -> store.change("ipv6", schema, "unknown", "1"));
        assertThrows(IOException.class, () -> store.read("../ipv6", schema));
        assertThrows(IllegalArgumentException.class, () -> new PluginSettings.Option("bad", PluginSettings.Kind.SLIDER,
            "范围","Range","","","1",List.of(),1,10,0));
    }
    @Test public void staleOrInvalidSavedValuesFallBackToCurrentSchema() throws Exception {
        var dir = tmp.newFolder().toPath();
        Files.writeString(dir.resolve("ipv6.properties"), "pending_limit=99\ninvite_minutes=2\nunknown=value\n");
        var values = new PluginConfigStore(dir).read("ipv6", new Ipv6ExtensionImpl().settings());
        assertEquals("4", values.get("pending_limit"));
        assertEquals("2", values.get("invite_minutes"));
        assertFalse(values.containsKey("unknown"));
    }
}
