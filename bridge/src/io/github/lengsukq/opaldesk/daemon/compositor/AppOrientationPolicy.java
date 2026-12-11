package io.github.lengsukq.opaldesk.daemon.compositor;

/** ActivityInfo screenOrientation constants; sensor/user/unrestricted modes never force rotation. */
public final class AppOrientationPolicy {
    public static final int FREE = 0;
    public static final int PORTRAIT = 1;
    public static final int LANDSCAPE = 2;
    public static final int KEEP = 3;

    private AppOrientationPolicy() {}

    public static int direction(int request) {
        switch (request) {
            case 0: case 6: case 8: case 11: return LANDSCAPE;
            case 1: case 7: case 9: case 12: return PORTRAIT;
            case -1: case 2: case 4: case 10: case 13: return FREE;
            default: return KEEP; // BEHIND, NOSENSOR, LOCKED and unknown OEM values.
        }
    }
}
