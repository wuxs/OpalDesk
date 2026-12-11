package io.github.lengsukq.opaldesk.net;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Standard 24-byte ADB message framing, independent of Android USB APIs. */
public final class UsbAdbPacket {
    public static final int HEADER_SIZE = 24;
    public static final int MAX_PAYLOAD = 1024 * 1024;
    public static final int CNXN = command("CNXN");
    public static final int AUTH = command("AUTH");
    public static final int OPEN = command("OPEN");
    public static final int OKAY = command("OKAY");
    public static final int WRTE = command("WRTE");
    public static final int CLSE = command("CLSE");
    public final int command, arg0, arg1;
    public final byte[] data;

    public UsbAdbPacket(int command, int arg0, int arg1, byte[] data) {
        if (data.length > MAX_PAYLOAD) throw new IllegalArgumentException("ADB payload too large");
        this.command = command;
        this.arg0 = arg0;
        this.arg1 = arg1;
        this.data = data.clone();
    }

    public static int command(String ascii) {
        if (ascii.length() != 4) throw new IllegalArgumentException("ADB command must be four characters");
        return ByteBuffer.wrap(ascii.getBytes(StandardCharsets.US_ASCII)).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    public static int checksum(byte[] data) {
        int sum = 0;
        for (byte b : data) sum += b & 255;
        return sum;
    }

    public byte[] header() {
        return ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(command).putInt(arg0).putInt(arg1).putInt(data.length)
                .putInt(checksum(data)).putInt(command ^ -1).array();
    }

    public static int payloadLength(byte[] header) throws IOException {
        if (header.length != HEADER_SIZE) throw new IOException("Invalid ADB header length");
        ByteBuffer b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = b.getInt();
        b.position(12);
        int length = b.getInt();
        b.getInt();
        if (b.getInt() != (command ^ -1)) throw new IOException("Invalid ADB magic");
        if (length < 0 || length > MAX_PAYLOAD) throw new IOException("Invalid ADB payload length");
        return length;
    }

    public static UsbAdbPacket decode(byte[] header, byte[] payload, boolean checksumRequired) throws IOException {
        if (payloadLength(header) != payload.length) throw new IOException("Truncated ADB payload");
        ByteBuffer b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = b.getInt(), arg0 = b.getInt(), arg1 = b.getInt();
        b.getInt();
        int sum = b.getInt();
        if (checksumRequired && sum != checksum(payload)) throw new IOException("Invalid ADB checksum");
        return new UsbAdbPacket(command, arg0, arg1, payload);
    }
}
