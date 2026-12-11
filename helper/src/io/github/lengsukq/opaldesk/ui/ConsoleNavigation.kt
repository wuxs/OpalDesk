package io.github.lengsukq.opaldesk.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R

internal const val OPALDESK_QQ_GROUP_NUMBER = "1042317917"

internal fun joinOpalDeskQqGroup(ctx: Context) {
    runCatching {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("OpalDesk QQ Group", OPALDESK_QQ_GROUP_NUMBER))
    }
    val uri = Uri.parse(
        "mqqapi://card/show_pslcard?src_type=internal&version=1&uin=$OPALDESK_QQ_GROUP_NUMBER&card_type=group&source=qrcode",
    )
    val launched = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    val msg = if (launched) {
        ctx.getString(R.string.nav_qq_copied_opening, OPALDESK_QQ_GROUP_NUMBER)
    } else {
        ctx.getString(R.string.nav_qq_copied_manual, OPALDESK_QQ_GROUP_NUMBER)
    }
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
}

private data class ConsoleNavItem(
    val index: Int,
    val labelRes: Int,
)

private val CONSOLE_NAV_ITEMS = listOf(
    ConsoleNavItem(0, R.string.nav_tab_workstation),
    ConsoleNavItem(1, R.string.nav_tab_display),
    ConsoleNavItem(2, R.string.nav_tab_settings),
    ConsoleNavItem(3, R.string.nav_tab_logs),
    ConsoleNavItem(4, R.string.nav_tab_plugins),
)

/**
 * Modern iOS/macOS-inspired large-title console header that adapts its title and subtitle to the
 * active bottom navigation tab while keeping engine status & update actions one tap away.
 */
@Composable
fun OpalConsoleHeader(
    selectedTab: Int,
    connected: Boolean,
    rootEnhanced: Boolean,
    availableReleaseTag: String?,
    readyToInstallUpdate: Boolean,
    onOpenActivation: () -> Unit,
    onOpenUpdate: () -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val (title, subtitle) = when (selectedTab) {
        0 -> stringResource(R.string.app_name) to stringResource(R.string.nav_header_workstation_subtitle)
        1 -> stringResource(R.string.nav_header_display_title) to stringResource(R.string.nav_header_display_subtitle)
        2 -> stringResource(R.string.nav_header_settings_title) to stringResource(R.string.nav_header_settings_subtitle)
        4 -> stringResource(R.string.nav_header_plugins_title) to stringResource(R.string.nav_header_plugins_subtitle)
        else -> stringResource(R.string.nav_header_logs_title) to stringResource(R.string.nav_header_logs_subtitle)
    }
    Column(modifier.fillMaxWidth().padding(top = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                OpalText(title, modifier = Modifier.semantics { heading() }, fontSize = 32.sp, lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold)
                OpalText(subtitle, fontSize = 14.sp, lineHeight = 19.sp, color = OpalPalette.TextSecondary)
            }
            if (onOpenSearch != null) ConsoleHeaderSearchButton(onClick = onOpenSearch)
        }
        // Home already explains the engine state in its hero. Don't put a second activation action above it.
        if (selectedTab != 0 || availableReleaseTag != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectedTab != 0) {
                    val label = stringResource(when {
                        connected && rootEnhanced -> R.string.nav_status_root
                        connected -> R.string.nav_status_ready
                        else -> R.string.common_not_activated
                    })
                    val tone = if (connected) OpalPalette.AccentEmerald else OpalPalette.AccentAmber
                    HostConsoleStatusPill(label = label, tone = tone, onClick = onOpenActivation)
                }
                if (availableReleaseTag != null) {
                    val label = if (readyToInstallUpdate) stringResource(R.string.nav_install_tag, availableReleaseTag)
                        else stringResource(R.string.host_update_available, availableReleaseTag)
                    HostConsoleStatusPill(label = label, tone = OpalPalette.AccentBlue, onClick = onOpenUpdate)
                }
            }
        }
    }
}

@Composable
private fun HostConsoleStatusPill(label: String, tone: Color, onClick: () -> Unit) {
    val isDark = OpalPalette.isDark
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(tone.copy(alpha = if (isDark) 0.16f else 0.10f))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(tone))
        OpalText(label, fontSize = 12.5.sp, color = OpalPalette.TextPrimary, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun HostConsoleFooterMeta(currentVersion: String, onCommunity: () -> Unit) {
    MacGlassSectionCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OpalText(
                    text = stringResource(R.string.app_name),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                OpalText(
                    text = if (currentVersion.isBlank()) "—" else "v$currentVersion",
                    fontSize = 11.5.sp,
                    color = OpalPalette.TextSecondary,
                )
            }
            HostConsoleStatusPill(
                label = stringResource(R.string.nav_qq_group_badge),
                tone = OpalPalette.AccentBlue,
                onClick = onCommunity,
            )
        }
    }
}

/**
 * Subtle Apple Settings-style section label placed outside grouped glass cards to establish clean
 * visual hierarchy and breathing room.
 */
@Composable
fun ConsoleSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    OpalText(
        text = title,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = OpalPalette.TextSecondary,
        modifier = modifier.semantics { heading() }.padding(start = 5.dp, top = 9.dp),
    )
}

/** Floating glass navigation, with adaptive widths and stable touch targets. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun OpalConsoleBottomBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalOpalColors.current
    val duration = LocalDesktopChromeAppearance.current.duration(160)
    val activeColor = remember(c.accentBlue, c.bgElevated) {
        hostReadableAccent(c.accentBlue, c.bgElevated)
    }
    val barShape = RoundedCornerShape(30.dp)
    val barFill = if (c.isDark) Brush.verticalGradient(listOf(Color(0xEE1D2434), Color(0xE6131824)))
        else Brush.verticalGradient(listOf(Color(0xF5FFFFFF), Color(0xEBF4F7FC)))
    val barRim = if (c.isDark) Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x14FFFFFF)))
        else Brush.verticalGradient(listOf(Color(0xE6FFFFFF), Color(0x280F172A)))
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth()
            .navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val fontScale = LocalDensity.current.fontScale
        val navWidth = minOf(maxWidth.value, 440f)
        val inline = hostNavInline(navWidth, fontScale)
        val overflow = hostNavOverflows(navWidth, fontScale)
        val scroll = rememberScrollState()
        Row(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
                .liquidGlassSurface(shape = barShape, fill = barFill, rim = barRim,
                    elevation = if (c.isDark) 22.dp else 18.dp)
                .then(if (overflow) Modifier.horizontalScroll(scroll) else Modifier)
                .selectableGroup().height(IntrinsicSize.Min).padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CONSOLE_NAV_ITEMS.forEach { item ->
                val selected = item.index == selectedTab
                val contentColor by animateColorAsState(
                    targetValue = if (selected) activeColor else OpalPalette.TextMuted,
                    animationSpec = tween(durationMillis = duration), label = "tabInk",
                )
                val mark by animateColorAsState(
                    targetValue = if (selected) activeColor.copy(alpha = if (c.isDark) .24f else .13f) else Color.Transparent,
                    animationSpec = tween(durationMillis = duration), label = "tabMark",
                )
                val requester = remember { BringIntoViewRequester() }
                var placed by remember { mutableStateOf(false) }
                LaunchedEffect(overflow, selected, placed) {
                    if (overflow && selected && placed) requester.bringIntoView()
                }
                val itemModifier = (if (overflow) Modifier.width((82f * fontScale.coerceAtLeast(1f)).dp)
                    else Modifier.weight(1f)).fillMaxHeight()
                    .bringIntoViewRequester(requester).onPlaced { placed = true }
                    .clip(RoundedCornerShape(24.dp)).background(mark)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelectTab(item.index) })
                    .heightIn(min = 48.dp)
                val label = stringResource(item.labelRes)
                if (inline) {
                    Row(itemModifier.padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                        HostNavMark(item.index, selected, Color.Transparent, contentColor)
                        HostNavCaption(label, selected, contentColor)
                    }
                } else {
                    Column(itemModifier.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        HostNavMark(item.index, selected, Color.Transparent, contentColor)
                        HostNavCaption(label, selected, contentColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun HostNavMark(index: Int, selected: Boolean, mark: Color, tint: Color) {
    // Fixed optical box: selecting a tab never changes its label baseline or touch target.
    Box(Modifier.size(width = 32.dp, height = 25.dp)
        .background(mark, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
        ConsoleNavIcon(index, tint, selected, Modifier.size(20.dp))
    }
}

@Composable
private fun HostNavCaption(label: String, selected: Boolean, tint: Color) {
    OpalText(label, fontSize = 11.5.sp, lineHeight = 14.sp, color = tint,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 2, textAlign = TextAlign.Center)
}

@Composable
private fun ConsoleHeaderSearchButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = OpalPalette.isDark
    val tint = OpalPalette.TextPrimary
    val searchLabel = stringResource(R.string.console_search_label)
    Box(
        modifier = modifier
            .semantics { contentDescription = searchLabel }
            .size(48.dp)
            .hostSurface(CircleShape, HostSurface.GROUP)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(15.dp)) {
            val w = size.width
            val h = size.height
            val stroke = Stroke(
                width = w * 0.11f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
            drawCircle(
                color = tint.copy(alpha = if (isDark) 0.14f else 0.08f),
                radius = w * 0.30f,
                center = Offset(w * 0.43f, h * 0.43f),
            )
            drawCircle(
                color = tint,
                radius = w * 0.30f,
                center = Offset(w * 0.43f, h * 0.43f),
                style = stroke,
            )
            drawLine(
                color = tint,
                start = Offset(w * 0.65f, h * 0.65f),
                end = Offset(w * 0.88f, h * 0.88f),
                strokeWidth = stroke.width * 1.05f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun ConsoleNavIcon(
    index: Int,
    tint: Color,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(
            width = w * 0.085f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        when (index) {
            0 -> {
                // Workstation / multi-window icon (2x2 rounded panes)
                val gap = w * 0.10f
                val cell = (w - gap) / 2f
                val r = CornerRadius(w * 0.14f, w * 0.14f)
                if (selected) {
                    drawRoundRect(tint.copy(alpha = 0.22f), Offset(0f, 0f), Size(cell, cell), r)
                    drawRoundRect(tint.copy(alpha = 0.22f), Offset(cell + gap, cell + gap), Size(cell, cell), r)
                }
                drawRoundRect(tint, Offset(w * 0.04f, h * 0.04f), Size(cell - w * 0.04f, cell - h * 0.04f), r, style = stroke)
                drawRoundRect(tint, Offset(cell + gap, h * 0.04f), Size(cell - w * 0.04f, cell - h * 0.04f), r, style = stroke)
                drawRoundRect(tint, Offset(w * 0.04f, cell + gap), Size(cell - w * 0.04f, cell - h * 0.04f), r, style = stroke)
                drawRoundRect(tint, Offset(cell + gap, cell + gap), Size(cell - w * 0.04f, cell - h * 0.04f), r, style = stroke)
            }
            1 -> {
                // Display & peripherals icon (sleek monitor with stand)
                val screenH = h * 0.64f
                val r = CornerRadius(w * 0.14f, w * 0.14f)
                if (selected) {
                    drawRoundRect(tint.copy(alpha = 0.18f), Offset(w * 0.06f, h * 0.10f), Size(w * 0.88f, screenH), r)
                }
                drawRoundRect(tint, Offset(w * 0.06f, h * 0.10f), Size(w * 0.88f, screenH), r, style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.74f), Offset(w * 0.50f, h * 0.90f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.28f, h * 0.90f), Offset(w * 0.72f, h * 0.90f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            2 -> {
                // Modern settings sliders icon (3 horizontal sliders with thumbs)
                val ys = floatArrayOf(h * 0.24f, h * 0.50f, h * 0.76f)
                val thumbXs = floatArrayOf(w * 0.34f, w * 0.68f, w * 0.42f)
                val r = w * 0.10f
                for (i in 0..2) {
                    val y = ys[i]
                    val tx = thumbXs[i]
                    drawLine(tint, Offset(w * 0.08f, y), Offset(tx - r, y), strokeWidth = stroke.width, cap = StrokeCap.Round)
                    drawLine(tint, Offset(tx + r, y), Offset(w * 0.92f, y), strokeWidth = stroke.width, cap = StrokeCap.Round)
                    if (selected) {
                        drawCircle(tint.copy(alpha = 0.25f), r, Offset(tx, y))
                    }
                    drawCircle(tint, r, Offset(tx, y), style = stroke)
                }
            }
            4 -> {
                val cell = w * 0.32f
                val r = CornerRadius(w * 0.08f)
                listOf(Offset(w*.12f,h*.12f), Offset(w*.56f,h*.12f), Offset(w*.12f,h*.56f)).forEach { at ->
                    drawRoundRect(tint, at, Size(cell, cell), r, style = stroke)
                }
                drawLine(tint, Offset(w*.56f,h*.72f), Offset(w*.88f,h*.72f), stroke.width)
                drawLine(tint, Offset(w*.72f,h*.56f), Offset(w*.72f,h*.88f), stroke.width)
            }
            else -> {
                // Diagnostic log / terminal document icon
                val r = CornerRadius(w * 0.16f, w * 0.16f)
                if (selected) {
                    drawRoundRect(tint.copy(alpha = 0.18f), Offset(w * 0.10f, h * 0.08f), Size(w * 0.80f, h * 0.84f), r)
                }
                drawRoundRect(tint, Offset(w * 0.10f, h * 0.08f), Size(w * 0.80f, h * 0.84f), r, style = stroke)
                drawLine(tint, Offset(w * 0.28f, h * 0.34f), Offset(w * 0.72f, h * 0.34f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.28f, h * 0.52f), Offset(w * 0.68f, h * 0.52f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.28f, h * 0.70f), Offset(w * 0.54f, h * 0.70f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
        }
    }
}
