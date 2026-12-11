package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.protocol.DaemonVersionState

/** One reminder per mismatched running engine in the current app process. */
private object DaemonUpgradeReminder {
    private var consumed: String? = null
    @Synchronized fun claim(key: String): Boolean {
        if (consumed == key) return false
        consumed = key
        return true
    }
    @Synchronized fun clear() { consumed = null }
}

@Composable
internal fun DaemonUpgradePrompt(canShow: Boolean, onReactivate: () -> Unit) {
    val status by BridgeClient.statusFlow.collectAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val portal = LocalOpalModalPortal.current
    val key = "${status.protocolVersion}:${status.daemonJarSha256 ?: "legacy"}"
    var visible by remember(key) { mutableStateOf(false) }
    LaunchedEffect(status.versionState, status.connected, key, canShow, lifecycle, portal?.hasOpenModal) {
        if (status.versionState == DaemonVersionState.MATCH) DaemonUpgradeReminder.clear()
        if (!status.restartRequired) {
            visible = false
        } else if (canShow && lifecycle == Lifecycle.State.RESUMED && portal?.hasOpenModal != true) {
            if (DaemonUpgradeReminder.claim(key)) visible = true
        }
    }
    if (!visible || !status.restartRequired) return
    OpalPortalDialog(modalKey = "daemon-upgrade", onDismissRequest = { visible = false }) {
        Box(Modifier.fillMaxSize().background(OpalPalette.ScrimColor).padding(20.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().liquidGlassSurface(
                    shape = RoundedCornerShape(24.dp), fill = OpalPalette.LiquidPopoverFill,
                    rim = OpalPalette.LiquidGlassRim, elevation = 22.dp,
                ).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                OpalText(stringResource(R.string.engine_upgrade_title), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                OpalText(stringResource(R.string.engine_upgrade_message), fontSize = 13.sp, color = OpalPalette.TextSecondary)
                OpalButton(stringResource(R.string.engine_upgrade_reactivate), {
                    visible = false
                    onReactivate()
                }, Modifier.fillMaxWidth(), accent = OpalPalette.AccentBlue)
                OpalButton(stringResource(R.string.engine_upgrade_later), { visible = false },
                    Modifier.fillMaxWidth(), filled = false)
            }
        }
    }
}
