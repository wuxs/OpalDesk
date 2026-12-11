package io.github.lengsukq.opaldesk.input

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class RemoteTrackpadGestureTest {
    @Test fun hyperOsActionsUseNativeLinuxDefaults() {
        assertEquals(listOf("Alt+Shift+Tab", "Alt+Tab", "Ctrl+Alt+D", "Alt+Tab", "Print"),
            RemoteTrackpadGesture.entries.map { it.defaultShortcut.text })
        for (gesture in RemoteTrackpadGesture.entries) {
            assertEquals(gesture, RemoteTrackpadGesture.fromWire(gesture.name))
        }
        assertNull(RemoteTrackpadGesture.fromWire("INVALID"))
        assertNull(RemoteTrackpadGesture.fromWire(null))
    }

    @Test fun chordPressesAndReleasesAllKeysInOrder() {
        val events = RemoteTrackpadGesture.LEFT.defaultShortcut.keySequence()
        assertEquals(listOf(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_ALT_LEFT), events.map { it.keyCode })
        assertEquals(listOf(0, 0, 0, 1, 1, 1), events.map { it.action })
        assertTrue(events[2].metaState and KeyEvent.META_ALT_ON != 0)
        assertTrue(events[2].metaState and KeyEvent.META_SHIFT_ON != 0)
        assertEquals(0, events.last().metaState)
        for (gesture in RemoteTrackpadGesture.entries) {
            val sequence = gesture.defaultShortcut.keySequence()
            assertEquals(sequence.filter { it.action == 0 }.map { it.keyCode }.reversed(),
                sequence.filter { it.action == 1 }.map { it.keyCode })
            assertEquals(0, sequence.last().metaState)
        }
    }

    @Test fun parsesCustomLinuxShortcutsAndAliases() {
        val chord = RemoteTrackpadShortcut.parse("shift + control + alt + left")!!
        assertEquals("Ctrl+Alt+Shift+Left", chord.text)
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, chord.keySequence()[3].keyCode)
        assertEquals("Super+F12", RemoteTrackpadShortcut.parse("win+f12")!!.text)
        assertEquals("Ctrl+F7", RemoteTrackpadShortcut.parse("ctrl+F7")!!.text)
        assertEquals("Ctrl+1", RemoteTrackpadShortcut.parse("ctrl+1")!!.text)
        assertEquals("Print", RemoteTrackpadShortcut.parse("Print Screen")!!.text)
        assertEquals(KeyEvent.KEYCODE_SYSRQ, RemoteTrackpadShortcut.parse("Print")!!.keySequence()[0].keyCode)
        assertEquals(KeyEvent.KEYCODE_MOVE_HOME, RemoteTrackpadShortcut.parse("Home")!!.keySequence()[0].keyCode)
        assertEquals(listOf(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_LEFT),
            RemoteTrackpadShortcut.parse("Super")!!.keySequence().map { it.keyCode })
    }

    @Test fun invalidStringsAndDisabledBindingsDoNotGenerateUnexpectedKeyEvents() {
        for (text in listOf("", "Ctrl+", "Ctrl+Ctrl+D", "D+Alt", "Ctrl+Alt", "Ctrl+F13", "Ctrl+Foo", "A+B", "Power", "None+Tab")) {
            assertNull(text, RemoteTrackpadShortcut.parse(text))
        }
        assertTrue(RemoteTrackpadShortcut.parse("None")!!.isDisabled)
        assertTrue(RemoteTrackpadShortcut.parse("None")!!.keySequence().isEmpty())
    }

    @Test fun overridesAreCanonicalAndDefaultValuesNeedNoStorage() {
        val raw = mapOf("LEFT" to "alt+shift+tab", "RIGHT" to "control+alt+→", "HOME" to "None",
            "RECENTS" to "super", "SCREENSHOT" to "invalid", "UNKNOWN" to "F8")
        assertEquals(mapOf("RIGHT" to "Ctrl+Alt+Right", "HOME" to "None", "RECENTS" to "Super"),
            RemoteTrackpadGesture.normalizeOverrides(raw))
        assertEquals("Alt+Tab", RemoteTrackpadGesture.RIGHT.resolveShortcut(null).text)
        assertEquals("Ctrl+Alt+Right", RemoteTrackpadGesture.RIGHT.resolveShortcut("control+alt+right").text)
        assertTrue(RemoteTrackpadGesture.HOME.resolveShortcut("None").isDisabled)
    }
}
