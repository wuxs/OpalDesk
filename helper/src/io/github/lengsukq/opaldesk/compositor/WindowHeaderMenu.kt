package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.ui.OpalShapes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.lengsukq.opaldesk.ui.desktopVerticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.bar.BarComponentId
import io.github.lengsukq.opaldesk.bar.BarComponentRegistry
import io.github.lengsukq.opaldesk.bar.BarKind
import io.github.lengsukq.opaldesk.bar.BarLayout
import io.github.lengsukq.opaldesk.bar.BarItem
import io.github.lengsukq.opaldesk.bar.BarRegion
import io.github.lengsukq.opaldesk.bar.BarZone
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.ChromeGlyph
import io.github.lengsukq.opaldesk.ui.OpalGlyphIcon
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.desktopMotionClick
import io.github.lengsukq.opaldesk.ui.desktopPanelEntrance
import io.github.lengsukq.opaldesk.ui.desktopMenuGlass

enum class WindowMenuIcon { DPI, PIN, SNAP_LEFT, SNAP_RIGHT, MAXIMIZE, RESTORE, DESKTOP, TABLET, PHONE, RELOAD, CROP, ROTATE, CONTROL_CENTER, MORE, CLOSE, MINIMIZE, BACK }

/** UI-only commands: their actions retain the window's existing resize bridge and daemon paths. */
data class WindowHeaderAction(
    val label: String,
    val selected: Boolean = false,
    val dividerBefore: Boolean = false,
    val icon: WindowMenuIcon = WindowMenuIcon.MORE,
    val run: () -> Unit,
)

data class WindowHeaderMenuRequest(
    val windowId: Int,
    val anchor: Offset,
    val actions: List<WindowHeaderAction>,
)

internal enum class WindowHeaderCommand(val id: String, val labelRes: Int, val icon: WindowMenuIcon, val widthDp: Float) {
    CLOSE(BarComponentId.CLOSE, R.string.window_action_close, WindowMenuIcon.CLOSE, 22f),
    MINIMIZE(BarComponentId.MINIMIZE, R.string.window_action_minimize, WindowMenuIcon.MINIMIZE, 22f),
    FULLSCREEN(BarComponentId.FULLSCREEN, R.string.taskbar_fullscreen, WindowMenuIcon.MAXIMIZE, 22f),
    BACK(BarComponentId.BACK, R.string.window_header_back, WindowMenuIcon.BACK, 24f),
    DPI(BarComponentId.DPI, R.string.taskbar_ctx_custom_dpi, WindowMenuIcon.DPI, 28f);
}

internal data class WindowHeaderLayoutPlan(
    val layout: BarLayout,
    val titleWidthDp: Float,
) {
    fun overflowCommands(available: Set<WindowHeaderCommand>): List<WindowHeaderCommand> {
        val visible = layout.visibleItems().toSet()
        return WindowHeaderCommand.entries.filter { it in available && it.id !in visible }
    }
}

internal object WindowHeaderPolicy {
    const val HORIZONTAL_PADDING_DP = 10f
    private const val DRAG_RESERVE_DP = 18f
    private const val ITEM_SPACING_DP = 4f
    private const val MORE_WIDTH_DP = 26f
    private const val ICON_WIDTH_DP = 16f
    private const val MIN_TITLE_WIDTH_DP = 32f

    fun showInlineDpi(widthDp: Float): Boolean = widthDp >= 300f
    fun showTitle(widthDp: Float): Boolean = widthDp >= 250f

    fun resolve(
        layout: BarLayout,
        widthDp: Float,
        dpiAvailable: Boolean,
        iconAvailable: Boolean,
    ): WindowHeaderLayoutPlan {
        val clean = BarComponentRegistry.sanitize(BarKind.WINDOW, layout)
        val visible = clean.visibleItems()
        // Reserve the menu first, then admit fixed-size buttons. Keep space for dragging.
        var remaining = (widthDp - HORIZONTAL_PADDING_DP * 2 - DRAG_RESERVE_DP -
            MORE_WIDTH_DP - ITEM_SPACING_DP).coerceAtLeast(0f)
        val admitted = mutableSetOf(BarComponentId.MORE)
        val commands = WindowHeaderCommand.entries.associateBy { it.id }
        visible.forEach { id ->
            val width = when (id) {
                BarComponentId.DPI -> if (dpiAvailable && showInlineDpi(widthDp)) commands.getValue(id).widthDp else null
                BarComponentId.ICON -> if (iconAvailable) ICON_WIDTH_DP else null
                else -> commands[id]?.widthDp
            } ?: return@forEach
            val required = width + ITEM_SPACING_DP
            if (required <= remaining) {
                admitted.add(id)
                remaining -= required
            }
        }
        val titleWidth = if (BarComponentId.TITLE in visible && showTitle(widthDp) &&
            remaining >= MIN_TITLE_WIDTH_DP + ITEM_SPACING_DP) {
            admitted.add(BarComponentId.TITLE)
            remaining - ITEM_SPACING_DP
        } else 0f
        val zones = BarRegion.entries.associateWith { region ->
            BarZone(items = clean.visibleItems(region).filter { it in admitted }.map(::BarItem))
        }
        var resolved = BarLayout(zones)
        if (BarComponentId.MORE !in visible) {
            resolved = resolved.changeZone(BarRegion.RIGHT) { zone ->
                zone.copy(items = zone.items + BarItem(BarComponentId.MORE))
            }
        }
        return WindowHeaderLayoutPlan(resolved, titleWidth)
    }
}

/** The anchor is measured in the same root canvas coordinates used by other desktop menus. */
@Composable
internal fun HeaderMoreButton(
    focused: Boolean,
    onOpen: (Offset) -> Unit,
) {
    var anchor by remember { mutableStateOf(Offset.Zero) }
    val description = stringResource(R.string.window_header_more)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tint = if (hovered) OpalPalette.TextPrimary else if (focused) OpalPalette.TextSecondary else OpalPalette.TextMuted
    val fill by animateColorAsState(if (hovered) OpalPalette.ChipFill else Color.Transparent, tween(120), label = "moreHover")
    Box(
        modifier = Modifier
            .size(26.dp)
            .onGloballyPositioned { coords ->
                anchor = coords.positionInRoot() + Offset(coords.size.width / 2f, coords.size.height.toFloat())
            }
            .clip(RoundedCornerShape(7.dp))
            .background(fill)
            .hoverable(interaction)
            .semantics { contentDescription = description }
            .desktopMotionClick { onOpen(anchor) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(17.dp)) {
            drawCircle(tint, radius = size.minDimension * 0.43f, style = Stroke(1.05.dp.toPx()))
            for (index in -1..1) {
                drawCircle(tint, radius = 0.85.dp.toPx(),
                    center = Offset(size.width / 2 + index * 3.5.dp.toPx(), size.height / 2))
            }
        }
    }
}

@Composable
internal fun WindowHeaderMenu(
    request: WindowHeaderMenuRequest,
    menuWidth: Dp,
    maxHeight: Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(menuWidth)
            .heightIn(max = maxHeight)
            .desktopPanelEntrance(travelDp = 3f)
            .desktopMenuGlass(OpalShapes.card, elevation = 16.dp, overWindow = true)
            .pointerInput(Unit) { detectTapGestures {} }
            .padding(6.dp)
            .desktopVerticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        request.actions.forEach { action ->
            if (action.dividerBefore) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 4.dp)
                    .height(1.dp).background(OpalPalette.DividerColor))
            }
            WindowMenuActionRow(action, onDismiss)
        }
    }
}

@Composable
private fun WindowMenuActionRow(action: WindowHeaderAction, onDismiss: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val tint = if (action.selected) OpalPalette.AccentBlue else OpalPalette.TextSecondary
    val fill by animateColorAsState(
        when {
            action.selected -> OpalPalette.AccentBlue.copy(alpha = if (hovered) 0.20f else 0.12f)
            hovered -> OpalPalette.ChipFill
            else -> Color.Transparent
        },
        tween(120), label = "windowMenuHover",
    )
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(fill)
            .hoverable(interaction)
            .desktopMotionClick { onDismiss(); action.run() }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WindowMenuActionIcon(action.icon, tint)
        OpalText(text = action.label, fontSize = 12.sp,
            fontWeight = if (action.selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (action.selected) tint else OpalPalette.TextPrimary,
            modifier = Modifier.weight(1f), maxLines = 1)
        Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
            if (action.selected) {
                Canvas(Modifier.size(12.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * .15f, size.height * .52f)
                        lineTo(size.width * .40f, size.height * .77f)
                        lineTo(size.width * .86f, size.height * .23f)
                    }
                    drawPath(path, tint, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

@Composable
private fun WindowMenuActionIcon(icon: WindowMenuIcon, tint: Color) {
    val glyph = when (icon) {
        WindowMenuIcon.CLOSE -> ChromeGlyph.CLOSE
        WindowMenuIcon.MINIMIZE -> ChromeGlyph.MINIMIZE
        WindowMenuIcon.BACK -> ChromeGlyph.BACK
        WindowMenuIcon.SNAP_LEFT -> ChromeGlyph.TILE_LEFT
        WindowMenuIcon.SNAP_RIGHT -> ChromeGlyph.TILE_RIGHT
        WindowMenuIcon.MAXIMIZE -> ChromeGlyph.MAXIMIZE
        WindowMenuIcon.RESTORE -> ChromeGlyph.RESTORE
        WindowMenuIcon.DESKTOP -> ChromeGlyph.EXTERNAL_MONITOR
        WindowMenuIcon.RELOAD -> ChromeGlyph.RELOAD
        WindowMenuIcon.ROTATE -> ChromeGlyph.ORIENTATION
        WindowMenuIcon.CONTROL_CENTER -> ChromeGlyph.CONTROL_CENTER
        else -> null
    }
    if (glyph != null) {
        OpalGlyphIcon(glyph = glyph, tint = tint, size = 16.dp)
        return
    }
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.25.dp.toPx()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(tint, Offset(w*x1,h*y1), Offset(w*x2,h*y2), stroke, StrokeCap.Round)
        }
        fun outline(x: Float, y: Float, width: Float, height: Float) {
            drawRoundRect(tint, Offset(w*x,h*y), Size(w*width,h*height),
                CornerRadius(1.6.dp.toPx()), style = Stroke(stroke))
        }
        when (icon) {
            WindowMenuIcon.DPI -> {
                outline(.12f,.16f,.76f,.68f)
                line(.28f,.69f,.43f,.31f); line(.43f,.31f,.58f,.69f); line(.34f,.54f,.52f,.54f)
                line(.69f,.35f,.69f,.65f); line(.63f,.50f,.75f,.50f)
            }
            WindowMenuIcon.PIN -> {
                line(.48f,.12f,.85f,.49f); line(.66f,.30f,.44f,.53f)
                line(.26f,.44f,.55f,.73f); line(.44f,.53f,.14f,.86f)
            }
            WindowMenuIcon.TABLET -> {
                outline(.10f,.23f,.80f,.54f); line(.82f,.45f,.82f,.55f)
                line(.50f,.33f,.50f,.67f)
            }
            WindowMenuIcon.PHONE -> {
                outline(.28f,.08f,.44f,.84f); line(.43f,.79f,.57f,.79f)
            }
            WindowMenuIcon.CROP -> {
                line(.27f,.10f,.27f,.73f); line(.27f,.73f,.90f,.73f)
                line(.10f,.27f,.73f,.27f); line(.73f,.27f,.73f,.90f)
            }
            else -> {
                for (i in -1..1) drawCircle(tint, .9.dp.toPx(), Offset(w*.5f+i*w*.24f,h*.5f))
            }
        }
    }
}
