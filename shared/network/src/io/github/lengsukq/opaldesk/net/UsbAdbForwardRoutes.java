package io.github.lengsukq.opaldesk.net;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicitly selected, process-scoped USB Host routes. Never resolve a route as a network address. */
public final class UsbAdbForwardRoutes {
    public static final String PREFIX = "usb-adb-";
    public static final int PORT = 19878;
    private static final int MAX_DEVICES = 8;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ConcurrentHashMap<String, Route> ROUTES = new ConcurrentHashMap<>();
    private static final String SOCKET = "localabstract:opaldesk_stream";

    public interface Callback {
        void connected(String host, String label);
        void failed(String reason);
    }
    private static class Route {
        final String host = PREFIX + UUID.randomUUID();
        final String deviceName;
        final UsbManager manager;
        volatile UsbAdbConnection adb;
        volatile boolean canceled;
        volatile boolean established;
        final AtomicBoolean closing = new AtomicBoolean();
        Route(UsbDevice device, UsbManager manager) {
            this.deviceName = device.getDeviceName();
            this.manager = manager;
        }
        void close() {
            if (!closing.compareAndSet(false, true)) return;
            canceled = true;
            ROUTES.remove(host, this);
            UsbAdbConnection connection = adb;
            if (connection != null) new Thread(connection::close, "OpalUsbForwardClose").start();
        }
    }
    private UsbAdbForwardRoutes() {}
    public static boolean isRoute(String host) { return host != null && host.startsWith(PREFIX); }
    /** Process-unique USB route identity, never a LAN certificate or persisted trust credential. */
    public static String identity(String host) throws IOException {
        if (!isOnline(host)) throw new IOException("USB device offline");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(host.getBytes(StandardCharsets.US_ASCII));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >>> 4) & 15, 16));
                hex.append(Character.forDigit(b & 15, 16));
            }
            return hex.toString();
        } catch (java.security.GeneralSecurityException e) { throw new IOException(e); }
    }
    public static boolean isOnline(String host) {
        Route route = ROUTES.get(host);
        return route != null && !route.canceled && route.established && route.adb != null && route.adb.isConnected();
    }
    public static boolean hasRoutes() { return !ROUTES.isEmpty(); }
    public static void disconnect(String host) {
        Route route = ROUTES.get(host);
        if (route != null) route.close();
    }
    private static final Runnable WATCH = new Runnable() {
        @Override public void run() {
            for (Route route : ROUTES.values()) {
                if (!route.manager.getDeviceList().containsKey(route.deviceName)
                        || (route.established && !isOnline(route.host))) route.close();
            }
            if (!ROUTES.isEmpty()) MAIN.postDelayed(this, 1000);
        }
    };
    public static void choose(Activity activity, String title, String emptyMessage, Callback callback) {
        UsbManager manager = (UsbManager) activity.getSystemService(Context.USB_SERVICE);
        if (manager == null) { callback.failed(emptyMessage); return; }
        List<UsbDevice> devices = new ArrayList<>();
        for (UsbDevice device : manager.getDeviceList().values()) {
            if (UsbAdbTransport.findAdbInterface(device) != null) devices.add(device);
        }
        if (devices.isEmpty()) { callback.failed(emptyMessage); return; }
        String[] labels = new String[devices.size()];
        for (int i=0; i<devices.size(); i++) {
            UsbDevice d = devices.get(i);
            String product = Build.VERSION.SDK_INT >= 21 ? d.getProductName() : null;
            labels[i] = (product == null || product.isEmpty() ? "Android USB" : product)
                    + " · " + d.getDeviceId();
        }
        new AlertDialog.Builder(activity).setTitle(title).setItems(labels, (dialog, index) ->
                select(activity.getApplicationContext(), manager, devices.get(index), labels[index], callback))
                .setNegativeButton(android.R.string.cancel, null).show();
    }
    private static void select(Context app, UsbManager manager, UsbDevice device, String label, Callback callback) {
        for (Route route : ROUTES.values()) {
            if (route.deviceName.equals(device.getDeviceName())) {
                if (isOnline(route.host)) callback.connected(route.host, label);
                else callback.failed("USB connection already pending");
                return;
            }
        }
        if (ROUTES.size() >= MAX_DEVICES) { callback.failed("USB device limit reached"); return; }
        Route route = new Route(device, manager);
        ROUTES.put(route.host, route);
        MAIN.removeCallbacks(WATCH);
        MAIN.post(WATCH);
        if (manager.hasPermission(device)) { connect(app, route, device, label, callback); return; }
        String action = app.getPackageName() + ".USB_FORWARD." + UUID.randomUUID();
        final PendingIntent[] pending = new PendingIntent[1];
        final Runnable[] timeout = new Runnable[1];
        AtomicBoolean permissionFinished = new AtomicBoolean();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            void finish(boolean granted) {
                if (!permissionFinished.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout[0]);
                if (pending[0] != null) pending[0].cancel();
                try { app.unregisterReceiver(this); } catch (RuntimeException ignored) {}
                if (granted && !route.canceled && manager.hasPermission(device)) {
                    connect(app, route, device, label, callback);
                } else {
                    route.close();
                    callback.failed("USB permission denied or device disconnected");
                }
            }
            @Override public void onReceive(Context context, Intent intent) {
                if (action.equals(intent.getAction())) finish(manager.hasPermission(device));
            }
        };
        timeout[0] = () -> {
            if (!permissionFinished.compareAndSet(false, true)) return;
            // Permission result may not be delivered on some OEM builds.
            if (pending[0] != null) pending[0].cancel();
            try { app.unregisterReceiver(receiver); } catch (RuntimeException ignored) {}
            if (!route.canceled && manager.hasPermission(device)) connect(app, route, device, label, callback);
            else { route.close(); callback.failed("USB permission timed out"); }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, new IntentFilter(action), Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(receiver, new IntentFilter(action));
            int flags = PendingIntent.FLAG_ONE_SHOT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            pending[0] = PendingIntent.getBroadcast(app, 0, new Intent(action).setPackage(app.getPackageName()), flags);
            MAIN.postDelayed(timeout[0], 90000);
            manager.requestPermission(device, pending[0]);
        } catch (RuntimeException e) { MAIN.removeCallbacks(timeout[0]); timeout[0].run(); }
    }
    private static void connect(Context app, Route route, UsbDevice device, String label, Callback callback) {
        Runnable timeout = () -> {
            if (!isOnline(route.host)) route.close();
        };
        MAIN.postDelayed(timeout, 90000);
        new Thread(() -> {
            try {
                if (route.canceled) throw new IOException("USB canceled");
                UsbAdbConnection adb = new UsbAdbConnection(UsbAdbTransport.open(route.manager, device));
                route.adb = adb;
                if (route.canceled) { adb.close(); throw new IOException("USB canceled"); }
                adb.connect(UsbAdbIdentity.load(app));
                if (route.canceled) throw new IOException("USB canceled");
                route.established = true;
                MAIN.post(() -> {
                    if (isOnline(route.host)) callback.connected(route.host, label);
                    else callback.failed("USB disconnected");
                });
            } catch (Exception e) {
                route.close();
                MAIN.post(() -> callback.failed("USB authorization or connection failed"));
            } finally {
                MAIN.removeCallbacks(timeout);
            }
        }, "OpalUsbForwardConnect").start();
    }
    public static Pipe open(String host) throws IOException {
        Route route = ROUTES.get(host);
        if (route == null || !isOnline(host)) throw new IOException("USB device offline");
        return new Pipe(route.adb.open(SOCKET));
    }
    /** One ADB logical stream per media/companion client. Closing it leaves other clients alive. */
    public static final class Pipe implements Closeable {
        private final UsbAdbConnection.Stream stream;
        private byte[] packet;
        private int offset;
        Pipe(UsbAdbConnection.Stream stream) { this.stream = stream; }
        public final InputStream input = new InputStream() {
            @Override public int read() throws IOException {
                byte[] b = new byte[1]; return read(b,0,1) == -1 ? -1 : b[0] & 255;
            }
            @Override public int read(byte[] b,int off,int len) throws IOException {
                if (len == 0) return 0;
                while (packet == null || offset >= packet.length) {
                    packet = stream.read(70_000); offset = 0;
                    if (packet == null) return -1;
                }
                int n = Math.min(len, packet.length-offset);
                System.arraycopy(packet,offset,b,off,n); offset += n; return n;
            }
            @Override public void close() { Pipe.this.close(); }
        };
        public final OutputStream output = new OutputStream() {
            @Override public void write(int value) throws IOException { write(new byte[]{(byte)value}); }
            @Override public void write(byte[] b,int off,int len) throws IOException {
                if (len > 0) stream.write(Arrays.copyOfRange(b,off,off+len));
            }
            @Override public void close() { Pipe.this.close(); }
        };
        @Override public void close() { stream.close(); }
    }
}
