package io.github.lengsukq.opaldesk.input

import android.view.KeyEvent
import java.util.Locale

/** Linux 组合键的文本表示；无 Android 实例依赖，便于在 JVM 上验证和持久化。 */
internal class RemoteTrackpadShortcut private constructor(
    private val modifiers: List<ModifierKey>,
    private val primary: PrimaryKey?,
) {
    private enum class ModifierKey(val label: String, val code: Int, val mask: Int) {
        CTRL("Ctrl", KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON),
        ALT("Alt", KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON),
        SHIFT("Shift", KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON),
        SUPER("Super", KeyEvent.KEYCODE_META_LEFT, KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON),
    }

    private data class PrimaryKey(val label: String, val code: Int)

    val text: String = (modifiers.map { it.label } + listOfNotNull(primary?.label))
        .joinToString("+").ifEmpty { "None" }

    val isDisabled: Boolean get() = modifiers.isEmpty() && primary == null

    fun keySequence(): List<RemoteGestureKey> = buildList {
        var meta = 0
        for (modifier in modifiers) {
            meta = meta or modifier.mask
            add(RemoteGestureKey(KeyEvent.ACTION_DOWN, modifier.code, meta))
        }
        primary?.let {
            add(RemoteGestureKey(KeyEvent.ACTION_DOWN, it.code, meta))
            add(RemoteGestureKey(KeyEvent.ACTION_UP, it.code, meta))
        }
        for (modifier in modifiers.asReversed()) {
            meta = meta and modifier.mask.inv()
            add(RemoteGestureKey(KeyEvent.ACTION_UP, modifier.code, meta))
        }
    }

    companion object {
        private val namedKeys = listOf(
            PrimaryKey("Tab", KeyEvent.KEYCODE_TAB), PrimaryKey("Enter", KeyEvent.KEYCODE_ENTER),
            PrimaryKey("Esc", KeyEvent.KEYCODE_ESCAPE), PrimaryKey("Space", KeyEvent.KEYCODE_SPACE),
            PrimaryKey("Left", KeyEvent.KEYCODE_DPAD_LEFT), PrimaryKey("Right", KeyEvent.KEYCODE_DPAD_RIGHT),
            PrimaryKey("Up", KeyEvent.KEYCODE_DPAD_UP), PrimaryKey("Down", KeyEvent.KEYCODE_DPAD_DOWN),
            // Linux Home 是光标移动键，不是 Android 返回主屏幕的 KEYCODE_HOME。
            PrimaryKey("Home", KeyEvent.KEYCODE_MOVE_HOME), PrimaryKey("End", KeyEvent.KEYCODE_MOVE_END),
            PrimaryKey("PageUp", KeyEvent.KEYCODE_PAGE_UP), PrimaryKey("PageDown", KeyEvent.KEYCODE_PAGE_DOWN),
            PrimaryKey("Insert", KeyEvent.KEYCODE_INSERT), PrimaryKey("Delete", KeyEvent.KEYCODE_FORWARD_DEL),
            PrimaryKey("Backspace", KeyEvent.KEYCODE_DEL), PrimaryKey("Print", KeyEvent.KEYCODE_SYSRQ),
            PrimaryKey("Minus", KeyEvent.KEYCODE_MINUS), PrimaryKey("Equal", KeyEvent.KEYCODE_EQUALS),
            PrimaryKey("Comma", KeyEvent.KEYCODE_COMMA), PrimaryKey("Period", KeyEvent.KEYCODE_PERIOD),
            PrimaryKey("LeftBracket", KeyEvent.KEYCODE_LEFT_BRACKET), PrimaryKey("RightBracket", KeyEvent.KEYCODE_RIGHT_BRACKET),
            PrimaryKey("Slash", KeyEvent.KEYCODE_SLASH), PrimaryKey("Backslash", KeyEvent.KEYCODE_BACKSLASH),
            PrimaryKey("Semicolon", KeyEvent.KEYCODE_SEMICOLON), PrimaryKey("Apostrophe", KeyEvent.KEYCODE_APOSTROPHE),
            PrimaryKey("Grave", KeyEvent.KEYCODE_GRAVE),
        ).associateBy { it.label.uppercase(Locale.ROOT) }

        private fun modifier(token: String): ModifierKey? = when (token) {
            "CTRL", "CONTROL" -> ModifierKey.CTRL
            "ALT", "OPTION" -> ModifierKey.ALT
            "SHIFT" -> ModifierKey.SHIFT
            "SUPER", "META", "WIN", "WINDOWS", "CMD", "COMMAND" -> ModifierKey.SUPER
            else -> null
        }

        private fun primary(token: String): PrimaryKey? {
            if (token.length == 1 && token[0] in 'A'..'Z') {
                return PrimaryKey(token, KeyEvent.KEYCODE_A + (token[0] - 'A'))
            }
            if (token.length == 1 && token[0] in '0'..'9') {
                return PrimaryKey(token, KeyEvent.KEYCODE_0 + (token[0] - '0'))
            }
            if (token.startsWith("F")) {
                val n = token.drop(1).toIntOrNull()
                if (n != null && n in 1..12) return PrimaryKey("F$n", KeyEvent.KEYCODE_F1 + n - 1)
            }
            val alias = when (token) {
                "RETURN" -> "ENTER"
                "ESCAPE" -> "ESC"
                "PGUP", "PAGE UP" -> "PAGEUP"
                "PGDN", "PAGE DOWN" -> "PAGEDOWN"
                "PRINTSCREEN", "PRINT SCREEN", "PRTSC", "SYSRQ" -> "PRINT"
                "ARROWLEFT", "←" -> "LEFT"
                "ARROWRIGHT", "→" -> "RIGHT"
                "ARROWUP", "↑" -> "UP"
                "ARROWDOWN", "↓" -> "DOWN"
                "DEL" -> "DELETE"
                else -> token
            }
            return namedKeys[alias]
        }

        fun parse(raw: String): RemoteTrackpadShortcut? {
            val text = raw.trim()
            if (text.equals("None", ignoreCase = true)) return RemoteTrackpadShortcut(emptyList(), null)
            if (text.isEmpty() || text.length > 96) return null
            val tokens = text.split('+').map { it.trim().uppercase(Locale.ROOT) }
            val modifiers = mutableSetOf<ModifierKey>()
            var key: PrimaryKey? = null
            for (token in tokens) {
                val mod = modifier(token)
                if (mod != null) {
                    if (key != null || !modifiers.add(mod)) return null
                } else {
                    if (key != null) return null
                    key = primary(token) ?: return null
                }
            }
            // 支持 GNOME Super 单键；不将多个修饰键且无主键的输入当成完整组合。
            if (key == null && modifiers.size != 1) return null
            return RemoteTrackpadShortcut(ModifierKey.entries.filter { it in modifiers }, key)
        }
    }
}
