package io.github.lengsukq.opaldesk.daemon.plugin.sdk;

import java.util.Map;

/** Helper-only signed extension. Credentials never cross Daemon IPC. */
public interface DdnsProviderExtension {
    int apiVersion();
    void update(Config config, String address, Transport transport) throws Exception;

    final class Config {
        public final String provider, hostname, zone, recordId, accessId, secret;
        public Config(String provider, String hostname, String zone, String recordId, String accessId, String secret) {
            this.provider = provider; this.hostname = hostname; this.zone = zone;
            this.recordId = recordId; this.accessId = accessId; this.secret = secret;
        }
        @Override public String toString() { return "DdnsConfig"; }
    }
    final class Request {
        public final String method, url, body;
        public final Map<String, String> headers;
        public Request(String method, String url, Map<String, String> headers, String body) {
            this.method = method; this.url = url; this.body = body;
            Map<String, String> copy = new java.util.LinkedHashMap<>(headers);
            for (Map.Entry<String, String> entry : copy.entrySet()) {
                java.util.Objects.requireNonNull(entry.getKey());
                java.util.Objects.requireNonNull(entry.getValue());
            }
            this.headers = java.util.Collections.unmodifiableMap(copy);
        }
        @Override public String toString() { return "DdnsRequest(" + method + ")"; }
    }
    @FunctionalInterface interface Transport { String execute(Request request) throws Exception; }
    final class Failure extends Exception {
        public final String code;
        public Failure(String code) { super("DDNS provider failure"); this.code = code; }
    }
}
