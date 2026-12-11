package io.github.lengsukq.opaldesk.daemon.plugin;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;
import static org.junit.Assert.*;

public class OfficialPluginCodePayloadTest {
    private static byte[] dex() {
        byte[] dex = new byte[112];
        System.arraycopy(new byte[]{'d','e','x','\n','0','3','9',0}, 0, dex, 0, 8);
        ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN).putInt(32, dex.length).putInt(36,112).putInt(40,0x12345678);
        return dex;
    }

    private static byte[] elf() {
        byte[] elf = new byte[64];
        System.arraycopy(new byte[]{0x7f,'E','L','F',2,1},0,elf,0,6);
        elf[16]=3; elf[18]=(byte)183;
        return elf;
    }

    private static byte[] payload(byte[] dex, byte[] elf) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x4f504332);
        out.writeInt(dex.length);
        out.writeInt(elf.length);
        out.write(dex);
        out.write(elf);
        return bytes.toByteArray();
    }

    @Test public void acceptsOnlyExpectedCodeSections() throws Exception {
        assertEquals(112, OfficialPluginCodePayload.read(new ByteArrayInputStream(payload(dex(), elf())), true).dexBuffer().remaining());
        assertEquals(0, OfficialPluginCodePayload.read(new ByteArrayInputStream(payload(dex(), new byte[0])), false).nativeLibrary().length);
        assertThrows(IOException.class, () -> OfficialPluginCodePayload.read(new ByteArrayInputStream(payload(dex(), elf())), false));
        assertThrows(IOException.class, () -> OfficialPluginCodePayload.read(new ByteArrayInputStream(payload(dex(), new byte[0])), true));
    }

    @Test public void rejectsMalformedHeaderAndTrailingBytes() throws Exception {
        byte[] broken = dex(); broken[32] = 0;
        assertThrows(IOException.class, () -> OfficialPluginCodePayload.read(new ByteArrayInputStream(payload(broken,new byte[0])), false));
        byte[] complete = payload(dex(),new byte[0]);
        assertThrows(IOException.class, () -> OfficialPluginCodePayload.read(new ByteArrayInputStream(java.util.Arrays.copyOf(complete,complete.length+1)), false));
        assertThrows(IOException.class, () -> OfficialPluginCodePayload.read(new ByteArrayInputStream(java.util.Arrays.copyOf(complete,complete.length-1)), false));
    }
}
