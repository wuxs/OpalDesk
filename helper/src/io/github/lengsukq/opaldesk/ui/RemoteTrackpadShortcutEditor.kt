package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.input.RemoteTrackpadGesture
import io.github.lengsukq.opaldesk.input.RemoteTrackpadShortcut

@Composable
internal fun RemoteTrackpadShortcutEditor(
    shortcuts: Map<String, String>,
    onChange: (RemoteTrackpadGesture, String) -> Unit,
    onReset: () -> Unit,
    enabled: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OpalText(stringResource(R.string.app_remote_trackpad_shortcuts), fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            OpalButton(label = stringResource(R.string.app_remote_trackpad_shortcuts_reset),
                compact = true, filled = false, enabled = enabled, onClick = onReset)
        }
        for (gesture in RemoteTrackpadGesture.entries) {
            val label = when (gesture) {
                RemoteTrackpadGesture.LEFT -> R.string.app_remote_trackpad_left
                RemoteTrackpadGesture.RIGHT -> R.string.app_remote_trackpad_right
                RemoteTrackpadGesture.HOME -> R.string.app_remote_trackpad_home
                RemoteTrackpadGesture.RECENTS -> R.string.app_remote_trackpad_recents
                RemoteTrackpadGesture.SCREENSHOT -> R.string.app_remote_trackpad_screenshot
            }
            val text = shortcuts[gesture.name] ?: gesture.defaultShortcutText
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OpalText(stringResource(label), color = OpalPalette.TextSecondary, fontSize = 12.sp,
                    modifier = Modifier.weight(1f))
                Column(Modifier.weight(1f)) {
                    OpalTextInput(
                        value = text,
                        onValueChange = { onChange(gesture, it.take(96)) },
                        placeholder = gesture.defaultShortcutText,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (RemoteTrackpadShortcut.parse(text) == null) {
                        OpalText(stringResource(R.string.app_remote_trackpad_shortcut_invalid),
                            fontSize = 10.5.sp, color = OpalPalette.AccentDanger)
                    }
                }
            }
        }
        OpalText(stringResource(R.string.app_remote_trackpad_shortcuts_hint),
            fontSize = 11.5.sp, color = OpalPalette.TextSecondary)
    }
}
