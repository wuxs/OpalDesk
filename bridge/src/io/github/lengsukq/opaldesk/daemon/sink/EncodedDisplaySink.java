package io.github.lengsukq.opaldesk.daemon.sink;

import android.view.Surface;

/** Encoding-only capabilities for USB data, Wi-Fi and network-tethered casting. */
public interface EncodedDisplaySink extends DisplaySink {
    int getBitrateKbps();
    int getActualFpsX100();
    Surface getInputSurface();
    void requestKeyFrame();
    void updateBitrateKbps(int bitrateKbps);
}
