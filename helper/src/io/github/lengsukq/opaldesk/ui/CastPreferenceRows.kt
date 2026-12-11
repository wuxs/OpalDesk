package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.CastAndCompanionPrefs

@Composable
internal fun CastAudioQualitySetting() {
    val context = LocalContext.current
    val bitrate by CastAndCompanionPrefs.castAudioBitrateFlow.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        OpalText(text = stringResource(R.string.cast_quality_title), fontSize = 12.5.sp, color = OpalPalette.TextSecondary)
        OpalSegmentedRow(
            options = listOf(
                stringResource(R.string.cast_quality_smooth),
                stringResource(R.string.cast_quality_standard),
                stringResource(R.string.cast_quality_high),
            ),
            selectedIndex = CastAndCompanionPrefs.castAudioBitrates.indexOf(bitrate).coerceAtLeast(0),
            onSelect = { BridgeClient.setCastAudioBitrateAsync(context, CastAndCompanionPrefs.castAudioBitrates[it]) },
        )
        OpalText(text = stringResource(R.string.cast_quality_hint), fontSize = 11.sp, color = OpalPalette.TextSecondary)
    }
}

@Composable
internal fun CastBlackoutModeSetting() {
    val context = LocalContext.current
    val pseudo by CastAndCompanionPrefs.pseudoBlackoutFlow.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        OpalText(text = stringResource(R.string.cast_blackout_mode_title), fontSize = 12.5.sp, color = OpalPalette.TextSecondary)
        OpalSegmentedRow(
            options = listOf(stringResource(R.string.cast_blackout_physical), stringResource(R.string.cast_blackout_pseudo)),
            selectedIndex = if (pseudo) 1 else 0,
            onSelect = { BridgeClient.setPseudoBlackoutModeAsync(context, it == 1) },
        )
        OpalText(text = stringResource(R.string.cast_blackout_mode_hint), fontSize = 11.sp, color = OpalPalette.TextSecondary)
    }
}
