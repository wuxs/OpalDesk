package io.github.lengsukq.opaldesk.daemon.plugin;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings;
import java.io.IOException;
import java.util.Map;
import java.util.Set;

/** Host-owned permissions for settings contributions; independent of Android loading. */
final class PluginSettingsPolicy {
    private static final Map<String, Set<String>> PANELS = Map.of(
            "moonlight", Set.of("streaming"), "ipv6", Set.of("public_access", "ddns"));

    static PluginSettings validate(String id, PluginSettings settings) throws IOException {
        if (settings == null || !PANELS.containsKey(id)) throw new IOException("Unknown plugin settings");
        for (var option : settings.options) {
            if (option.kind == PluginSettings.Kind.HOST_PANEL && !PANELS.get(id).contains(option.id)) {
                throw new IOException("Unregistered host panel");
            }
        }
        return settings;
    }
}
