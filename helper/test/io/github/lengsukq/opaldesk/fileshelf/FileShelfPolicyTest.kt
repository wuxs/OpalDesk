package io.github.lengsukq.opaldesk.fileshelf

import org.junit.Assert.*
import org.junit.Test

class FileShelfPolicyTest {
    @Test fun filenamesCannotEscapePrivateDirectory() {
        assertEquals("File", FileShelfPolicy.safeName(".."))
        assertEquals("_etc_passwd", FileShelfPolicy.safeName("/etc/passwd"))
        assertFalse(FileShelfPolicy.safeName("a\\b/c").contains('/'))
        assertTrue(FileShelfPolicy.safeName("a".repeat(120) + ".pdf").endsWith(".pdf"))
    }

    @Test fun boundedCopiesAndMime() {
        assertEquals(FileShelfPolicy.MAX_COPY_BYTES, FileShelfPolicy.copyAllowance(0))
        assertEquals(1024L, FileShelfPolicy.copyAllowance(FileShelfPolicy.MAX_CACHE_BYTES - 1024))
        assertEquals(0L, FileShelfPolicy.copyAllowance(FileShelfPolicy.MAX_CACHE_BYTES))
        assertEquals("image/*", FileShelfPolicy.shareMime(listOf("image/png", "image/jpeg")))
        assertEquals("*/*", FileShelfPolicy.shareMime(listOf("image/png", "application/pdf")))
        assertEquals("application/pdf", FileShelfPolicy.shareMime(listOf("application/pdf")))
    }
}
