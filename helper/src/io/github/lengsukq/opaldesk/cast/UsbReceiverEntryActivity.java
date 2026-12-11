package io.github.lengsukq.opaldesk.cast;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import io.github.lengsukq.opaldesk.net.UsbAdbReceiverLaunch;

/** Shell-only USB receiver entry. The actual viewer remains non-exported. */
public final class UsbReceiverEntryActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent request = getIntent();
        if (request != null && UsbAdbReceiverLaunch.ACTION.equals(request.getAction())) {
            int port = request.getIntExtra(UsbAdbReceiverLaunch.EXTRA_PORT, -1);
            int mode = request.getIntExtra(UsbAdbReceiverLaunch.EXTRA_MODE, -1);
            String fingerprint = request.getStringExtra(UsbAdbReceiverLaunch.EXTRA_FINGERPRINT);
            String secret = request.getStringExtra(UsbAdbReceiverLaunch.EXTRA_SECRET);
            if (port >= 1024 && port <= 65535 && (mode == 0 || mode == 1)
                    && UsbAdbReceiverLaunch.validFingerprint(fingerprint) && UsbAdbReceiverLaunch.validSecret(secret)
                    && PeerCastViewerActivity.canStartUsbReceiver()) {
                Intent viewer = new Intent(this, PeerCastViewerActivity.class)
                        .putExtra("peer_host", UsbAdbReceiverLaunch.LOOPBACK)
                        .putExtra("peer_port", port)
                        .putExtra("peer_label", "USB ADB")
                        .putExtra("initial_display_mode", mode)
                        .putExtra(UsbAdbReceiverLaunch.EXTRA_FINGERPRINT, fingerprint)
                        .putExtra(UsbAdbReceiverLaunch.EXTRA_SECRET, secret)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(viewer);
            }
        }
        finish();
    }
}
