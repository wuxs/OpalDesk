package io.github.lengsukq.opaldesk.prefs

import org.junit.Assert.*
import org.junit.Test

class StageTemplateCodecTest {
    @Test fun rejectsAmbiguousOrMalformedJson() {
        val w = SavedLayoutWindow(pkg = "com.example.app", leftRatio = 0f, topRatio = 0f,
            rightRatio = .5f, bottomRatio = 1f)
        val encoded = StageTemplateCodec.encode(SavedStageWorkspace(groups = listOf(SavedStageGroup(1, "Work", listOf(w)))))!!
        listOf(encoded.replace("\"version\":1", "\"version\":1,\"version\":1"),
            encoded.replace("\"version\":1", "\"version\" 1"),
            encoded.replace("\"l\":0", "\"l\":01"),
            encoded.replace("\"r\":5000", "\"r\":10001"),
            encoded.replace("\"id\":1", "\"id\":1.5"),
            encoded + "{}").forEach { assertNull(it, StageTemplateCodec.decode(it.toByteArray())) }
        assertNotNull(StageTemplateCodec.decode((" \n" + encoded + "\t").toByteArray()))
    }
    @Test fun roundTripPreservesGroupIdentityAndRelativeBounds() {
        val w = SavedLayoutWindow(pkg = "com.example.app", leftRatio = 0f, topRatio = 0f,
            rightRatio = .5f, bottomRatio = 1f)
        val original = SavedStageWorkspace(enabled = true, groups = listOf(
            SavedStageGroup(1, "Work", listOf(w)), SavedStageGroup(2, "Read", listOf(w))), activeGroupId = 2)
        val encoded = StageTemplateCodec.encode(original)!!
        assertEquals(original, StageTemplateCodec.decode(encoded.toByteArray()))
    }
    @Test fun rejectsEmptyWrongVersionOversizedAndDeepDocuments() {
        assertNull(StageTemplateCodec.encode(SavedStageWorkspace()))
        assertNull(StageTemplateCodec.decode(ByteArray(StageTemplateCodec.MAX_BYTES + 1)))
        assertNull(StageTemplateCodec.decode("{\"kind\":\"opaldesk-stage\",\"version\":2}".toByteArray()))
        assertNull(StageTemplateCodec.decode(("[".repeat(17) + "]".repeat(17)).toByteArray()))
        assertNull(StageTemplateCodec.decode("not json".toByteArray()))
    }
}
