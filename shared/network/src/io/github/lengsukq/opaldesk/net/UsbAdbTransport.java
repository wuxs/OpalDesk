package io.github.lengsukq.opaldesk.net;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;

/** USB Host bulk transport for the standard ADB interface. No network or root required. */
public final class UsbAdbTransport implements Closeable {
    private static final int CHUNK = 16384;
    private final UsbDeviceConnection connection;
    private final UsbInterface iface;
    private final UsbEndpoint in;
    private final UsbEndpoint out;
    private final Object writeLock = new Object();
    private volatile boolean closed;

    private UsbAdbTransport(UsbDeviceConnection connection, UsbInterface iface,
                            UsbEndpoint in, UsbEndpoint out) {
        this.connection = connection;
        this.iface = iface;
        this.in = in;
        this.out = out;
    }

    public static UsbInterface findAdbInterface(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface candidate = device.getInterface(i);
            if (candidate.getInterfaceClass() != 255 || candidate.getInterfaceSubclass() != 66
                    || candidate.getInterfaceProtocol() != 1) continue;
            if (findEndpoint(candidate, UsbConstants.USB_DIR_IN) != null
                    && findEndpoint(candidate, UsbConstants.USB_DIR_OUT) != null) return candidate;
        }
        return null;
    }

    private static UsbEndpoint findEndpoint(UsbInterface iface, int direction) {
        for (int i = 0; i < iface.getEndpointCount(); i++) {
            UsbEndpoint ep = iface.getEndpoint(i);
            if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK
                    && ep.getDirection() == direction) return ep;
        }
        return null;
    }

    /** Caller must first obtain UsbManager permission from the user. */
    public static UsbAdbTransport open(UsbManager manager, UsbDevice device) throws IOException {
        UsbInterface iface = findAdbInterface(device);
        if (iface == null) throw new IOException("No USB ADB interface");
        if (!manager.hasPermission(device)) throw new IOException("USB permission required");
        UsbDeviceConnection connection = manager.openDevice(device);
        if (connection == null) throw new IOException("Cannot open USB device");
        if (!connection.claimInterface(iface, true)) {
            connection.close();
            throw new IOException("Cannot claim USB ADB interface");
        }
        return new UsbAdbTransport(connection, iface,
                findEndpoint(iface, UsbConstants.USB_DIR_IN),
                findEndpoint(iface, UsbConstants.USB_DIR_OUT));
    }

    public void readFully(byte[] data) throws IOException {
        int offset = 0;
        while (offset < data.length) {
            if (closed) throw new EOFException("USB detached");
            // USB timeout is not EOF. Use bounded polls so detach/cancel can unblock
            // even on USB host implementations that don't cancel a blocking ioctl.
            int count = connection.bulkTransfer(in, data, offset,
                    Math.min(CHUNK, data.length - offset), 1000);
            if (count < 0) {
                if (closed) throw new EOFException("USB detached");
                try { Thread.sleep(20L); }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("USB read interrupted", e);
                }
                continue;
            }
            if (count == 0) continue;
            offset += count;
        }
    }

    private void writeFully(byte[] data) throws IOException {
        for (int offset = 0; offset < data.length;) {
            if (closed) throw new EOFException("USB detached");
            int length = Math.min(CHUNK, data.length - offset);
            int count = connection.bulkTransfer(out, data, offset, length, 5000);
            if (count != length) throw new IOException("Incomplete USB write");
            offset += count;
        }
        // adbd's fixed-size USB reads need a terminating short packet when the
        // transfer ends on an endpoint packet boundary (AOSP ADB ZLP protocol).
        int packetSize = out.getMaxPacketSize();
        if (data.length > 0 && packetSize > 0 && data.length % packetSize == 0) {
            if (closed || connection.bulkTransfer(out, null, 0, 0, 5000) != 0) {
                throw new IOException("USB zero-length packet failed");
            }
        }
    }

    public void writePacket(int command, int arg0, int arg1, byte[] payload) throws IOException {
        UsbAdbPacket packet = new UsbAdbPacket(command, arg0, arg1, payload);
        synchronized (writeLock) {
            writeFully(packet.header());
            if (packet.data.length != 0) writeFully(packet.data);
        }
    }

    public UsbAdbPacket readPacket(boolean checksumRequired) throws IOException {
        byte[] header = new byte[UsbAdbPacket.HEADER_SIZE];
        readFully(header);
        byte[] payload = new byte[UsbAdbPacket.payloadLength(header)];
        readFully(payload);
        return UsbAdbPacket.decode(header, payload, checksumRequired);
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        connection.close();
    }
}
