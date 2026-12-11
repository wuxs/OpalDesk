package io.github.lengsukq.opaldesk.net;

/** Only the two known applications may be launched on the authorized USB peer. */
public final class UsbAdbReceiverLaunch {
    public static final String CAST_PACKAGE = "io.github.lengsukq.opalcast";
    public static final String DESK_PACKAGE = "io.github.lengsukq.opaldesk";
    public static final String ACTION = "io.github.lengsukq.opaldesk.action.USB_RECEIVE";
    public static final String EXTRA_PORT = "usb_peer_port";
    public static final String EXTRA_MODE = "usb_peer_mode";
    public static final String EXTRA_FINGERPRINT = "usb_peer_fingerprint";
    public static final String EXTRA_SECRET = "usb_peer_secret";
    public static final String LOOPBACK = "127.0.0.1";

    private UsbAdbReceiverLaunch() {}

    public static String selectPackage(boolean castInstalled, boolean deskInstalled) {
        return castInstalled ? CAST_PACKAGE : deskInstalled ? DESK_PACKAGE : null;
    }

    public static String component(String pkg) {
        if (CAST_PACKAGE.equals(pkg)) return CAST_PACKAGE + "/.ui.UsbReceiverEntryActivity";
        if (DESK_PACKAGE.equals(pkg)) return DESK_PACKAGE + "/.cast.UsbReceiverEntryActivity";
        throw new IllegalArgumentException("Unknown USB receiver");
    }

    /** Only generate a command after the reverse route is established. */
    public static boolean validFingerprint(String fingerprint) {
        return fingerprint != null && fingerprint.matches("[0-9a-fA-F]{64}");
    }

    public static boolean validSecret(String secret) {
        return secret != null && secret.matches("[0-9a-f]{64}");
    }

    public static String command(String pkg, int port, boolean mirror, boolean routeReady, String fingerprint, String secret) {
        if (!routeReady) throw new IllegalStateException("USB reverse route not ready");
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("Invalid USB peer port");
        if (!validFingerprint(fingerprint)) throw new IllegalArgumentException("Invalid sender certificate fingerprint");
        if (!validSecret(secret)) throw new IllegalArgumentException("Invalid USB route secret");
        return "am start -W --user current -a " + ACTION + " -n " + component(pkg)
                + " --ei " + EXTRA_PORT + " " + port
                + " --ei " + EXTRA_MODE + " " + (mirror ? 1 : 0)
                + " --es " + EXTRA_FINGERPRINT + " " + fingerprint
                + " --es " + EXTRA_SECRET + " " + secret;
    }
}
