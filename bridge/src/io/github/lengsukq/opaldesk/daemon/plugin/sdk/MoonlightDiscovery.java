package io.github.lengsukq.opaldesk.daemon.plugin.sdk;

/** Plugin-owned discovery registration, constructed only during explicit enable. */
public interface MoonlightDiscovery extends AutoCloseable {
    void start();
    boolean isRegistered();
    @Override void close();
}
