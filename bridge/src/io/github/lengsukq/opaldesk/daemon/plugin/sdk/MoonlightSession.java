package io.github.lengsukq.opaldesk.daemon.plugin.sdk;

import io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources;
import org.json.JSONObject;
import org.json.JSONException;

/** Plugin-owned session; host owns the exclusive display lease. */
public interface MoonlightSession extends AutoCloseable {
    String fingerprint();
    String open() throws Exception;
    boolean isPlaying();
    JSONObject stats() throws JSONException;
    boolean awaitDrained(long millis);
    GameStreamDesktopResources.Geometry geometry();
    void syncAudioUids();
    @Override void close();
}
