package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.MousePointerPrefs
import io.github.lengsukq.opaldesk.external.PrecisionCaptureStatus
import io.github.lengsukq.opaldesk.external.PrecisionMouseStatus

/** The console and in-desktop settings share the same pointer controls. */
@Composable
internal fun MousePointerSettings() {
    val ctx = LocalContext.current
    val config by MousePointerPrefs.config.collectAsState()
    val capture by PrecisionMouseStatus.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpalText(stringResource(R.string.mouse_physical_title), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        OpalSegmentedRow(
            options = listOf(stringResource(R.string.mouse_mode_native), stringResource(R.string.mouse_mode_precision)),
            selectedIndex = if (config.precision) 1 else 0,
            onSelect = { mode -> MousePointerPrefs.update(ctx) { it.copy(precision = mode == 1) } },
        )
        OpalNumericControl(
            value = if (config.precision) config.gain else config.nativeSpeed,
            range = if (config.precision) .1f..5f else .5f..3f,
            defaultValue = if (config.precision) 1f else 1.45f,
            suffix = "×", decimals = 2,
            onCommit = { next ->
                MousePointerPrefs.update(ctx) { if (it.precision) it.copy(gain = next) else it.copy(nativeSpeed = next) }
                if (!config.precision) BridgeClient.setPointerSpeedAsync(next)
            },
        )
        if (config.precision) {
            OpalText(stringResource(when (capture) {
                PrecisionCaptureStatus.IDLE -> R.string.mouse_capture_idle
                PrecisionCaptureStatus.REQUESTING -> R.string.mouse_capture_requesting
                PrecisionCaptureStatus.ACTIVE -> R.string.mouse_capture_active
                PrecisionCaptureStatus.FALLBACK -> R.string.mouse_capture_fallback
            }), fontSize = 11.sp, color = if (capture == PrecisionCaptureStatus.ACTIVE) OpalPalette.AccentEmerald else OpalPalette.TextSecondary)
            OpalSwitchRow(
                title = stringResource(R.string.mouse_acceleration),
                subtitle = "",
                checked = config.acceleration,
                onCheckedChange = { next -> MousePointerPrefs.update(ctx) { it.copy(acceleration = next) } },
            )
        }
        OpalText(stringResource(if (config.precision) R.string.mouse_precision_hint else R.string.mouse_native_hint),
            fontSize = 11.sp, color = OpalPalette.TextSecondary)
    }
}
