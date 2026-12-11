package io.github.lengsukq.opalcast

import io.github.lengsukq.opalcast.net.ClipboardPng
import java.nio.ByteBuffer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPngTest {
    @Test fun rejectsInvalidAndOversizedImageHeaders() {
        val png=ByteBuffer.allocate(24).put(byteArrayOf(137.toByte(),80,78,71,13,10,26,10))
            .putInt(13).putInt(0x49484452).putInt(1920).putInt(1080).array()
        assertTrue(ClipboardPng.valid(png))
        assertFalse(ClipboardPng.valid(ByteArray(24)))
        assertFalse(ClipboardPng.valid(ByteArray(ClipboardPng.MAX_BYTES+1)))
        assertFalse(ClipboardPng.valid(png.copyOf().also { ByteBuffer.wrap(it).putInt(16,100000) }))
    }
}
