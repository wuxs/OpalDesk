package io.github.lengsukq.opaldesk.external

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.ui.*
import java.util.Locale

@Composable
internal fun TrackpadTopBar(label: String, summary: String, connected: Boolean, mode: TrackpadMode,
    airAvailable: Boolean, short: Boolean, onMode: (TrackpadMode) -> Unit, onSettings: () -> Unit) {
    val modes: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            OpalButton(stringResource(R.string.air_mouse_back_trackpad), modifier = Modifier.weight(1f),
                compact = true, filled = mode == TrackpadMode.TOUCHPAD, onClick = { onMode(TrackpadMode.TOUCHPAD) })
            if (airAvailable) OpalButton(stringResource(R.string.air_mouse_title), modifier = Modifier.weight(1f),
                compact = true, filled = mode == TrackpadMode.AIR, enabled = connected, onClick = { onMode(TrackpadMode.AIR) })
        }
    }
    val identity: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            OpalText(stringResource(R.string.trackpad_control_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            OpalText(if (connected) "$label · $summary" else stringResource(R.string.air_mouse_disconnected),
                fontSize = 11.sp, maxLines = 1,
                color = if (connected) OpalPalette.AccentEmerald else OpalPalette.TextSecondary)
        }
    }
    if (short) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            identity(Modifier.weight(1f))
            modes(Modifier.weight(1.2f))
            OpalButton(stringResource(R.string.trackpad_control_settings), compact = true, filled = false, onClick = onSettings)
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                identity(Modifier.weight(1f))
                OpalButton(stringResource(R.string.trackpad_control_settings), compact = true, filled = false, onClick = onSettings)
            }
            modes(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun TrackpadSettingsPanel(
    prefs: TrackpadControlPreferences, onPrefs: (TrackpadControlPreferences) -> Unit,
    sensitivity: Float, onSensitivity: (Float) -> Unit,
    uiScale: Float, onScale: (Float) -> Unit, overscan: Float, onOverscan: (Float) -> Unit,
    showOverscan: Boolean, wirelessDisplay: Boolean, mouseTarget: Int, mouseCount: Int,
    onMouseTarget: (Int) -> Unit, canAutoEdge: Boolean, canRescue: Boolean, rescueActive: Boolean, rescueRestoring: Boolean,
    rescueSeconds: Int, onRescue: () -> Unit, canSwipe: Boolean, canRightClick: Boolean,
    onBack: () -> Unit, onReset: () -> Unit, onDim: () -> Unit, onConsole: () -> Unit,
    onLocal: (() -> Unit)?, exitLabel: String, onExit: () -> Unit, modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OpalText(stringResource(R.string.trackpad_control_settings), Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            OpalButton(stringResource(R.string.trackpad_done), compact = true, onClick = onBack)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TrackpadSettingsGroup(stringResource(R.string.air_mouse_back_trackpad)) {
                OpalSwitchRow(stringResource(R.string.trackpad_edge_scroll), stringResource(R.string.trackpad_edge_description),
                    prefs.edgeWheel, { onPrefs(prefs.copy(edgeWheel = it)) })
                OpalSwitchRow(stringResource(R.string.trackpad_hold_drag), stringResource(R.string.trackpad_hint_hold),
                    prefs.holdDrag, { onPrefs(prefs.copy(holdDrag = it)) })
                OpalSwitchRow(stringResource(R.string.trackpad_touch_swipe_option),
                    stringResource(if (canSwipe) R.string.trackpad_touch_swipe_description else R.string.trackpad_swipe_unavailable),
                    prefs.touchSwipe && canSwipe, { onPrefs(prefs.copy(touchSwipe = it)) }, enabled = canSwipe)
                OpalSwitchRow(stringResource(R.string.trackpad_real_right_option), stringResource(R.string.trackpad_real_right_description),
                    prefs.trackpadRightClick, { onPrefs(prefs.copy(trackpadRightClick = it)) }, enabled = canRightClick)
                OpalSwitchRow(stringResource(R.string.trackpad_haptic), "", prefs.haptic, { onPrefs(prefs.copy(haptic = it)) })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OpalText(stringResource(R.string.mouse_trackpad_speed), fontSize = 12.sp)
                    OpalGlassSlider(sensitivity, AppPrefs.MIN_TRACKPAD_SENSITIVITY..AppPrefs.MAX_TRACKPAD_SENSITIVITY,
                        onCommit = onSensitivity, modifier = Modifier.weight(1f))
                    OpalText(String.format(Locale.US, "%.2f×", sensitivity), fontSize = 12.sp)
                }
            }
            TrackpadSettingsGroup(stringResource(R.string.air_mouse_title)) {
                OpalSwitchRow(stringResource(R.string.trackpad_real_right_option), stringResource(R.string.trackpad_real_right_description),
                    prefs.airRightClick, { onPrefs(prefs.copy(airRightClick = it)) })
                OpalSwitchRow(stringResource(R.string.trackpad_haptic), "", prefs.airHaptic, { onPrefs(prefs.copy(airHaptic = it)) })
            }
            TrackpadSettingsGroup(stringResource(R.string.trackpad_device_settings)) {
                OpalText(stringResource(R.string.trackpad_scale), fontSize = 12.sp)
                TrackpadOptions(listOf(1f to "100%", 1.25f to "125%", 1.5f to "150%", 1.75f to "175%", 2f to "200%"), uiScale, onScale)
                if (showOverscan) {
                    OpalText(stringResource(if (wirelessDisplay) R.string.trackpad_tv_overscan else R.string.trackpad_overscan), fontSize = 12.sp)
                    TrackpadOptions(listOf(0f to "0%", 2f to "2%", 3.5f to "3.5%", 5f to "5%"), overscan, onOverscan)
                }
                OpalText(if (mouseCount > 0) stringResource(R.string.trackpad_ext_mouse_count, mouseCount)
                    else stringResource(R.string.trackpad_ext_mouse), fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OpalButton(stringResource(R.string.trackpad_target_local), modifier = Modifier.weight(1f), compact = true,
                        filled = mouseTarget == AppPrefs.MOUSE_TARGET_LOCAL, onClick = { onMouseTarget(AppPrefs.MOUSE_TARGET_LOCAL) })
                    OpalButton(stringResource(R.string.trackpad_target_cast), modifier = Modifier.weight(1f), compact = true,
                        filled = mouseTarget == AppPrefs.MOUSE_TARGET_EXTERNAL, onClick = { onMouseTarget(AppPrefs.MOUSE_TARGET_EXTERNAL) })
                    if (canAutoEdge) OpalButton(stringResource(R.string.trackpad_target_auto), modifier = Modifier.weight(1f), compact = true,
                        filled = mouseTarget == MouseTargetSelectionPolicy.OPTION_AUTO, onClick = { onMouseTarget(MouseTargetSelectionPolicy.OPTION_AUTO) })
                }
                if (canRescue) {
                    OpalButton(stringResource(if (rescueActive) R.string.input_rescue_restore else R.string.input_rescue_start),
                        modifier = Modifier.fillMaxWidth(), filled = false, enabled = !rescueRestoring, onClick = onRescue)
                    if (rescueActive) OpalText(stringResource(R.string.input_rescue_countdown, rescueSeconds), fontSize = 12.sp)
                }
            }
            TrackpadSettingsGroup(stringResource(R.string.trackpad_session_actions)) {
                OpalButton(stringResource(R.string.trackpad_dim_mode), modifier = Modifier.fillMaxWidth(), filled = false, onClick = onDim)
                OpalButton(stringResource(R.string.taskbar_cc_console), modifier = Modifier.fillMaxWidth(), filled = false, onClick = onConsole)
                if (onLocal != null) OpalButton(stringResource(R.string.trackpad_switch_local), modifier = Modifier.fillMaxWidth(), filled = false, onClick = onLocal)
                OpalButton(exitLabel, modifier = Modifier.fillMaxWidth(), filled = false, accent = OpalPalette.AccentDanger, onClick = onExit)
                OpalButton(stringResource(R.string.trackpad_reset_gestures), modifier = Modifier.fillMaxWidth(), filled = false, onClick = onReset)
            }
        }
    }
}

@Composable
private fun TrackpadSettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().liquidGlassSurface(RoundedCornerShape(18.dp), OpalPalette.LiquidDockFill,
        OpalPalette.LiquidGlassRim, elevation = 6.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OpalText(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = OpalPalette.TextSecondary)
        content()
    }
}

@Composable
private fun TrackpadOptions(options: List<Pair<Float, String>>, value: Float, select: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, text) -> OpalButton(text, compact = true, filled = kotlin.math.abs(value - v) < .08f, onClick = { select(v) }) }
    }
}
