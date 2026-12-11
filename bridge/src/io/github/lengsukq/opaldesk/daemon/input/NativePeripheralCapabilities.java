package io.github.lengsukq.opaldesk.daemon.input;

import android.view.InputDevice;

/** Shared classification for native absolute HID interfaces. */
final class NativePeripheralCapabilities {
    private NativePeripheralCapabilities() {}

    static boolean hasSource(InputDevice device, int source) {
        return device != null && (device.getSources() & source) == source;
    }

    static String describeSources(int sources) {
        StringBuilder out = new StringBuilder();
        appendSource(out, sources, InputDevice.SOURCE_STYLUS, "pen");
        appendSource(out, sources, InputDevice.SOURCE_TOUCHSCREEN, "touch");
        appendSource(out, sources, InputDevice.SOURCE_MOUSE, "mouse");
        appendSource(out, sources, InputDevice.SOURCE_TOUCHPAD, "trackpad");
        appendSource(out, sources, InputDevice.SOURCE_KEYBOARD, "key");
        appendSource(out, sources, InputDevice.SOURCE_GAMEPAD, "gamepad");
        appendSource(out, sources, InputDevice.SOURCE_JOYSTICK, "joystick");
        return out.length() == 0 ? "other" : out.toString();
    }

    private static void appendSource(StringBuilder out, int sources, int source, String label) {
        if ((sources & source) != source) return;
        if (out.length() > 0) out.append('+');
        out.append(label);
    }

    /** A composite descriptor cannot be split. Pen takes precedence over touch. */
    static int compositeTarget(boolean compatibility, boolean pen, boolean touch,
            boolean keyboard, boolean penExternal, boolean touchExternal, int physical, int fallback) {
        if (!compatibility || keyboard || (!pen && !touch) || physical <= 0) return fallback;
        return (pen ? penExternal : touchExternal) ? physical : 0;
    }
}
