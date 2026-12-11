package io.github.lengsukq.opaldesk.daemon.util;

import java.io.ByteArrayInputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public class BoundedInputTest {
    @Test public void preservesRemainingBytesAndHandlesEof() throws Exception {
        ByteArrayInputStream in = new ByteArrayInputStream(new byte[]{1,2,3,4});
        assertArrayEquals(new byte[]{1,2}, BoundedInput.readUpTo(in, 2));
        assertArrayEquals(new byte[]{3,4}, BoundedInput.readUpTo(in, 9));
        assertEquals(0, BoundedInput.readUpTo(in, 9).length);
        assertEquals(0, BoundedInput.readUpTo(in, 0).length);
    }
    @Test public void readsPartialChunksWithoutExceedingLimit() throws Exception {
        ByteArrayInputStream in = new ByteArrayInputStream(new byte[]{1,2,3,4}) {
            @Override public synchronized int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(1,len));
            }
        };
        assertArrayEquals(new byte[]{1,2,3}, BoundedInput.readUpTo(in, 3));
        assertEquals(4, in.read());
    }
}
