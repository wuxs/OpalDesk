package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeService
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus

/** One dominant action per state; utility and destructive actions never take its visual weight. */
@Composable
internal fun HostSessionHero(
    stage: HostSessionStage, status: DaemonStatus, remote: RemoteStreamStatus,
    localEntryAllowed: Boolean,
    extDisplay: BridgeService.ExternalDisplayInfo?, wireless: Boolean, displaySummary: String,
    windowCount: Int, nav: ConsoleNavigationController?, onActivation: () -> Unit,
    onEnter: () -> Unit, onRemoteTrackpad: () -> Unit, onPhysicalTrackpad: () -> Unit,
    onProject: () -> Unit, onDisconnect: () -> Unit, onShowDesktop: () -> Unit,
) {
    val ctx = LocalContext.current
    val external = stage == HostSessionStage.EXTERNAL
    val casting = stage == HostSessionStage.REMOTE_DESKTOP || stage == HostSessionStage.REMOTE_APP
    val local = stage == HostSessionStage.READY || stage == HostSessionStage.REACTIVATE
    val working = stage != HostSessionStage.OFFLINE
    val tone = when {
        !working || stage == HostSessionStage.REACTIVATE -> OpalPalette.AccentAmber
        casting || external -> OpalPalette.AccentEmerald
        else -> OpalPalette.AccentBlue
    }
    val title = when (stage) {
        HostSessionStage.OFFLINE -> stringResource(R.string.dash_hero_start_title)
        HostSessionStage.REACTIVATE -> stringResource(R.string.engine_upgrade_title)
        HostSessionStage.REMOTE_DESKTOP -> stringResource(R.string.dash_hero_casting_title, remote.channelLabel)
        HostSessionStage.REMOTE_APP -> stringResource(R.string.dash_hero_floating_cast_title)
        HostSessionStage.EXTERNAL -> stringResource(if (wireless) R.string.dash_hero_wireless_tv_running else R.string.dash_hero_ext_running)
        HostSessionStage.READY -> stringResource(R.string.dash_hero_desktop_title)
    }
    val summary = when {
        !working -> stringResource(R.string.dash_hero_start_subtitle)
        stage == HostSessionStage.REACTIVATE -> stringResource(R.string.engine_upgrade_message)
        casting -> buildList {
            add(remote.peerName.ifBlank { stringResource(R.string.common_peer_device) })
            if (remote.width > 0 && remote.height > 0) add("${remote.width}×${remote.height}")
            if (remote.fpsX100 > 0) {
                val fps = if (remote.fpsX100 % 100 == 0) (remote.fpsX100 / 100).toString() else (remote.fpsX100 / 100f).toString()
                add("$fps Hz")
            }
            if (remote.activeSessionPermanent) add(stringResource(R.string.dash_hero_trusted_badge))
        }.joinToString(" · ")
        external -> displaySummary.ifBlank {
            stringResource(if (wireless) R.string.dash_hero_wireless_tv_connected else R.string.dash_hero_ext_connected)
        }
        windowCount > 0 -> stringResource(R.string.dash_hero_window_count, windowCount) + " · " + stringResource(R.string.dash_hero_running_hint)
        else -> stringResource(R.string.dash_hero_ready_hint)
    }
    val powerLabel = stringResource(if (status.hostScreenOff) R.string.dash_hero_screen_on else R.string.dash_hero_screen_off)
    val power = { toggleHostScreenPowerWithToast(ctx, screenOn = status.hostScreenOff) }
    val shape = OpalShapes.panel
    Column(
        Modifier.fillMaxWidth().consoleSearchAnchor(nav, ConsoleSectionKeys.HERO, shape)
            .hostSurface(shape, HostSurface.SESSION, tone).padding(18.dp),
    ) {
        // Engine status pill inside Hero card
        val isDark = OpalPalette.isDark
        Row(
            modifier = Modifier
                .padding(bottom = 10.dp)
                .clip(CircleShape)
                .background(tone.copy(alpha = if (isDark) 0.16f else 0.10f))
                .then(if (working) Modifier.clickable(role = Role.Button, onClick = onActivation) else Modifier)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(tone))
            OpalText(
                stringResource(when {
                    !working -> R.string.common_not_activated
                    status.rootEnhanced -> R.string.nav_status_root
                    else -> R.string.nav_status_ready
                }),
                fontSize = 12.5.sp, color = OpalPalette.TextPrimary, fontWeight = FontWeight.Medium,
            )
        }
        val primaryLabel = when (stage) {
            HostSessionStage.OFFLINE -> stringResource(R.string.dash_hero_activate_btn)
            HostSessionStage.REACTIVATE -> stringResource(R.string.engine_upgrade_reactivate)
            HostSessionStage.REMOTE_DESKTOP, HostSessionStage.EXTERNAL -> stringResource(R.string.dash_hero_open_trackpad)
            HostSessionStage.REMOTE_APP -> if (nav != null && !status.hostScreenOff) stringResource(R.string.host_manage_connection) else powerLabel
            HostSessionStage.READY -> stringResource(R.string.host_launch_local_desktop)
        }
        val launch: () -> Unit = {
            when (stage) {
                HostSessionStage.OFFLINE, HostSessionStage.REACTIVATE -> onActivation()
                HostSessionStage.REMOTE_DESKTOP -> onRemoteTrackpad()
                HostSessionStage.EXTERNAL -> onPhysicalTrackpad()
                HostSessionStage.READY -> onEnter()
                HostSessionStage.REMOTE_APP -> if (nav != null && !status.hostScreenOff)
                    nav.jumpToSection(0, ConsoleSectionKeys.INTERCONNECT) else power()
            }
        }
        val glyph = when (stage) {
            HostSessionStage.OFFLINE -> ChromeGlyph.CONSOLE
            HostSessionStage.REACTIVATE -> ChromeGlyph.RELOAD
            HostSessionStage.REMOTE_DESKTOP, HostSessionStage.EXTERNAL -> ChromeGlyph.EXTERNAL_MONITOR
            HostSessionStage.REMOTE_APP -> if (nav != null && !status.hostScreenOff) ChromeGlyph.CONTROL_CENTER else if (status.hostScreenOff) ChromeGlyph.EXTERNAL_MONITOR else ChromeGlyph.SCREEN_OFF
            HostSessionStage.READY -> ChromeGlyph.EXTERNAL_MONITOR
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (hostHeroSideBySide(maxWidth.value, LocalDensity.current.fontScale)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    HostSessionCopy(title, summary, Modifier.weight(1f), tone, working)
                    if (stage != HostSessionStage.READY || localEntryAllowed) {
                        HostSessionLauncher(primaryLabel, glyph, launch)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    HostSessionCopy(title, summary, tone = tone, active = working)
                    if (stage != HostSessionStage.READY || localEntryAllowed) {
                        HostSessionLauncher(primaryLabel, glyph, launch, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (casting || external) {
            Spacer(Modifier.height(8.dp))
            val powerIsPrimary = stage == HostSessionStage.REMOTE_APP && (nav == null || status.hostScreenOff)
            if (external) {
                HostSessionAction(powerLabel, power, Modifier.fillMaxWidth())
            } else if (powerIsPrimary) {
                HostSessionAction(stringResource(R.string.dash_hero_disconnect_cast), onDisconnect, Modifier.fillMaxWidth(), destructive = true)
            } else {
                HostQuickActionPair(Modifier.fillMaxWidth(),
                    first = { HostSessionAction(powerLabel, power, it) },
                    second = { HostSessionAction(stringResource(R.string.dash_hero_disconnect_cast), onDisconnect, it, destructive = true) },
                )
            }
            if (casting || external) {
                Spacer(Modifier.height(10.dp))
                OpalText(stringResource(R.string.dash_hero_cast_lock_hint),
                    color = OpalPalette.TextSecondary, fontSize = 12.sp)
                if (external && wireless) {
                    OpalText(stringResource(R.string.dash_hero_wireless_dim_hint),
                        color = OpalPalette.TextSecondary, fontSize = 12.sp)
                }
            }
        }
        if (local) {
            if (!localEntryAllowed) {
                Spacer(Modifier.height(8.dp))
                OpalText(stringResource(R.string.toast_desktop_session_busy), color = OpalPalette.TextSecondary, fontSize = 12.sp)
            }
            if (stage == HostSessionStage.REACTIVATE && localEntryAllowed) {
                Spacer(Modifier.height(8.dp))
                HostSessionAction(stringResource(R.string.dash_hero_enter_dex), onEnter, Modifier.fillMaxWidth())
            }
            if (extDisplay != null) {
                Spacer(Modifier.height(8.dp))
                HostSessionAction(stringResource(if (extDisplay.isWirelessDisplay) R.string.dash_hero_project_tv else R.string.dash_hero_project_ext),
                    onProject, Modifier.fillMaxWidth())
            }
            if (status.hostScreenOff) {
                Spacer(Modifier.height(8.dp))
                OpalText(stringResource(R.string.dash_hero_host_screen_off_banner), color = OpalPalette.TextSecondary, fontSize = 12.sp)
                HostSessionAction(stringResource(R.string.dash_hero_wake_screen), power, Modifier.fillMaxWidth())
            }
            if (windowCount > 0) {
                Spacer(Modifier.height(8.dp))
                HostSessionAction(stringResource(R.string.dash_hero_show_desktop), onShowDesktop, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun HostSessionCopy(title: String, summary: String, modifier: Modifier = Modifier,
    tone: androidx.compose.ui.graphics.Color, active: Boolean) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            OpalText(title, modifier = Modifier.semantics { heading() }, fontSize = 20.sp,
                lineHeight = 25.sp, fontWeight = FontWeight.Bold)
            OpalText(summary, fontSize = 12.5.sp, lineHeight = 18.sp, color = OpalPalette.TextSecondary)
        }
        DashboardHeroIconBadge(accent = tone, active = active)
    }
}
