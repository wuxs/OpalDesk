package io.github.lengsukq.opaldesk.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.DesktopThemePrefs
import io.github.lengsukq.opaldesk.ui.*
import kotlin.math.roundToInt

@Composable
internal fun DesktopScaleSettings(isZh: Boolean) {
    val ctx = LocalContext.current
    val config by remember(ctx) { DesktopThemePrefs.observe(ctx) }.collectAsState()
    val external by AppPrefs.externalUiScaleFlow.collectAsState()
    var showExternal by remember { mutableStateOf(false) }
    val target = LocalSettingSearchTarget.current
    LaunchedEffect(target) {
        when (target?.title) {
            "外接桌面界面缩放", "External UI Scale" -> showExternal = true
            "本机桌面界面缩放", "Local UI Scale" -> showExternal = false
        }
    }
    val active = if (showExternal) external else config.localUiScale
    val accent = OpalPalette.AccentBlue
    val glass = OpalPalette.GlassSurface
    val preset by AppPrefs.wallpaperPresetFlow.collectAsState()
    val dark = OpalPalette.isDark
    DexSettingsGroupCard(title = if (isZh) "桌面界面缩放" else "Desktop UI scale",
        subtitle = if (isZh) "仅调节桌面界面大小；应用 DPI 与输出分辨率独立设置" else "Adjust desktop chrome separately from app DPI and output resolution") {
        OpalSegmentedRow(options = if (isZh) listOf("本机桌面", "外接桌面") else listOf("Local", "External"),
            selectedIndex = if (showExternal) 1 else 0, onSelect = { showExternal = it == 1 })
        Box(Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(14.dp))) {
            WallpaperPreview(preset, dark)
            Canvas(Modifier.fillMaxSize()) {
                val scale = active.coerceIn(.5f, 3f)
                val u = size.minDimension / 140f
                val barH = 12f * u * scale
                drawRoundRect(glass, size = Size(size.width, barH), cornerRadius = CornerRadius(4f*u))
                val iconSize = 18f*u*scale
                repeat(3) { i ->
                    drawRoundRect(listOf(accent, Color(0xFF70BDA6), Color(0xFFE7B86D))[i], Offset(10f*u, barH + 9f*u + i*(iconSize+5f*u)), Size(iconSize, iconSize), CornerRadius(4f*u*scale))
                }
                val dockW = (130f*u*scale).coerceAtMost(size.width*.82f)
                val dockH = 21f*u*scale
                val dockLeft = (size.width-dockW)/2
                val dockTop = size.height-dockH-5*u
                drawRoundRect(glass, Offset(dockLeft,dockTop), Size(dockW,dockH), CornerRadius(7f*u*scale))
                repeat(5) { i ->
                    val tile = dockH*.69f
                    drawRoundRect(listOf(accent, Color(0xFF88BDE8), Color(0xFFD6A2CC), Color(0xFFF0C77A), Color(0xFF70BDA6))[i],
                        Offset(dockLeft+(dockW/5)*(i+.5f)-tile/2,dockTop+(dockH-tile)/2), Size(tile,tile), CornerRadius(3f*u*scale))
                }
            }
        }
        OpalText(text = if (showExternal) (if (isZh) "外接桌面界面缩放" else "External UI Scale") else (if (isZh) "本机桌面界面缩放" else "Local UI Scale"), fontSize = 13.sp)
        key(showExternal) {
            OpalNumericControl(
                value = active,
                range = if (showExternal) io.github.lengsukq.opaldesk.prefs.DesktopScalePolicy.externalRange
                    else io.github.lengsukq.opaldesk.prefs.DesktopScalePolicy.localRange,
                defaultValue = if (showExternal) 1.25f else 1f,
                suffix = "%", displayFactor = 100f, decimals = 1,

                onCommit = {
                    if (showExternal) AppPrefs.setExternalUiScale(ctx, it)
                    else DesktopThemePrefs.update(ctx) { config -> config.copy(localUiScale = it) }
                },
            )
        }
    }
}
