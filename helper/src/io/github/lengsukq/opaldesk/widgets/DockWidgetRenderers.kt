package io.github.lengsukq.opaldesk.widgets

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.notifications.OpalMediaSessionMonitor
import io.github.lengsukq.opaldesk.ui.LocalOpalColors
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.widgets.data.WeatherSnapshot
import io.github.lengsukq.opaldesk.widgets.data.WidgetWeatherRepository
import java.util.Locale

/**
 * Renders the Dock-dedicated Smart Stack inside [DexMacTaskbar]: always occupies a single
 * 2-icon slot (2x1 horizontal / 1x2 vertical) and lets users swipe (or scroll) smoothly
 * between all stacked Dock widgets.
 */
@Composable
fun DockWidgetsStripHost(
    activeWidgets: List<DockWidgetType>,
    vertical: Boolean,
    tileSizeDp: Float,
    spacingDp: Float,
    onOpenControlCenter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (activeWidgets.isEmpty()) return
    val ctx = LocalContext.current
    val isZh = remember(ctx) {
        val lang = runCatching {
            ctx.resources.configuration.locales.takeIf { !it.isEmpty }?.get(0)?.language
        }.getOrNull() ?: Locale.getDefault().language
        lang.equals("zh", ignoreCase = true)
    }
    val needsTelemetry = remember(activeWidgets) {
        activeWidgets.any { it.needsTelemetry }
    }
    val telemetry = rememberDockTelemetrySnapshot(enabled = needsTelemetry)
    val widgetOptions by remember(ctx) { DockWidgetOptionsStore.observe(ctx) }.collectAsState()
    val mediaSnap by OpalMediaSessionMonitor.snapshotFlow.collectAsState()
    val needsWeather = activeWidgets.contains(DockWidgetType.TIME_WEATHER)
    val weatherSnap = if (needsWeather) {
        val snapshot by remember(ctx) { WidgetWeatherRepository.observe(ctx) }.collectAsState()
        androidx.compose.runtime.LaunchedEffect(ctx) {
            while (true) {
                kotlinx.coroutines.delay(30L * 60_000L)
                WidgetWeatherRepository.refresh(ctx)
            }
        }
        snapshot
    } else remember { WidgetWeatherRepository.emptySnapshot(isZh) }

    var activeIndex by remember(activeWidgets) { mutableIntStateOf(0) }
    var slideDir by remember { mutableIntStateOf(1) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val safeIndex = activeIndex.coerceIn(0, activeWidgets.lastIndex)
    val currentWidget = activeWidgets[safeIndex]
    val canSwipe = activeWidgets.size > 1

    fun stepPage(delta: Int) {
        if (!canSwipe) return
        slideDir = if (delta >= 0) 1 else -1
        val count = activeWidgets.size
        activeIndex = ((safeIndex + delta) % count + count) % count
    }

    val slotW = if (vertical) tileSizeDp.dp else (tileSizeDp * 2.75f + 12f).coerceIn(124f, 156f).dp
    val slotH = if (vertical) (tileSizeDp * 2.35f + 10f).coerceIn(102f, 136f).dp else tileSizeDp.dp

    Box(
        modifier = modifier
            .size(width = slotW, height = slotH)
            .pointerInput(canSwipe, vertical, activeWidgets, currentWidget) {
                val swipeThresholdPx = 14.dp.toPx()
                val tapSlopPx = 8.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalDx = 0f
                    var totalDy = 0f
                    var lastPos = down.position
                    var dragged = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val change = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                        if (!change.pressed) {
                            val axisDelta = if (vertical) totalDy else totalDx
                            dragOffsetPx = 0f
                            if (canSwipe && kotlin.math.abs(axisDelta) >= swipeThresholdPx) {
                                stepPage(if (axisDelta < 0f) 1 else -1)
                                change.consume()
                            } else if (!dragged &&
                                kotlin.math.abs(totalDx) < tapSlopPx &&
                                kotlin.math.abs(totalDy) < tapSlopPx &&
                                !currentWidget.hasOwnTapActions
                            ) {
                                onOpenControlCenter()
                            }
                            break
                        }
                        val dx = change.position.x - lastPos.x
                        val dy = change.position.y - lastPos.y
                        lastPos = change.position
                        totalDx += dx
                        totalDy += dy
                        val axisDelta = if (vertical) totalDy else totalDx
                        if (canSwipe && kotlin.math.abs(axisDelta) > 4f) {
                            dragged = true
                            dragOffsetPx = (axisDelta * 0.35f).coerceIn(-24f, 24f)
                            change.consume()
                        }
                    }
                }
            }
            .pointerInput(canSwipe, activeWidgets) {
                if (!canSwipe) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.type == PointerEventType.Scroll) {
                            val scroll = ev.changes.firstOrNull()?.scrollDelta ?: Offset.Zero
                            val delta = if (kotlin.math.abs(scroll.x) > kotlin.math.abs(scroll.y)) scroll.x else scroll.y
                            if (delta > 0.1f) stepPage(1)
                            else if (delta < -0.1f) stepPage(-1)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = currentWidget,
            transitionSpec = {
                val enter = if (vertical) {
                    slideInVertically(tween(220, easing = FastOutSlowInEasing)) { slideDir * (it / 2) } + fadeIn(tween(180))
                } else {
                    slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { slideDir * (it / 2) } + fadeIn(tween(180))
                }
                val exit = if (vertical) {
                    slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { -slideDir * (it / 2) } + fadeOut(tween(150))
                } else {
                    slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -slideDir * (it / 2) } + fadeOut(tween(150))
                }
                enter togetherWith exit
            },
            label = "dock_widget_stack_switch",
            modifier = Modifier.graphicsLayer {
                if (vertical) translationY = dragOffsetPx
                else translationX = dragOffsetPx
            },
        ) { widgetType ->
            DockWidgetCapsule(
                type = widgetType,
                vertical = vertical,
                width = slotW,
                height = slotH,
                telemetry = telemetry,
                weather = weatherSnap,
                mediaTitle = mediaSnap.title,
                mediaPlaying = mediaSnap.playing,
                mediaArtworkBase64 = mediaSnap.artworkBase64,
                isZh = isZh,
                interactive = true,
                reserveDotsInset = canSwipe,
                optionIndex = widgetOptions[widgetType.id] ?: 0,
                onPreviousTrack = { OpalMediaSessionMonitor.handleRemoteAction("previous", 0L) },
                onOpenControlCenter = onOpenControlCenter,
                onPlayPause = { OpalMediaSessionMonitor.handleRemoteAction("toggle", 0L) },
                onNextTrack = { OpalMediaSessionMonitor.handleRemoteAction("next", 0L) },
            )
        }

        if (canSwipe) {
            if (vertical) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    activeWidgets.forEachIndexed { idx, _ ->
                        val selected = idx == safeIndex
                        Box(
                            modifier = Modifier
                                .size(width = 2.2.dp, height = if (selected) 7.dp else 2.5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) Color(currentWidget.accentColorHex)
                                    else OpalPalette.TextPrimary.copy(alpha = 0.28f),
                                ),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    activeWidgets.forEachIndexed { idx, _ ->
                        val selected = idx == safeIndex
                        Box(
                            modifier = Modifier
                                .size(width = if (selected) 8.dp else 2.5.dp, height = 2.2.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) Color(currentWidget.accentColorHex)
                                    else OpalPalette.TextPrimary.copy(alpha = 0.28f),
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Live miniature Dock backdrop preview used inside the Widget Store "Dock 专属" tab.
 */
@Composable
fun DockWidgetStorePreview(
    type: DockWidgetType,
    isZh: Boolean,
    modifier: Modifier = Modifier,
    optionIndex: Int = 0,
) {
    val colors = LocalOpalColors.current
    val sampleTelemetry = remember { DockTelemetrySnapshot.previewSample() }
    val sampleWeather = remember(isZh) {
        WeatherSnapshot(
            cityName = if (isZh) "上海" else "Shanghai",
            temperatureC = 23,
            apparentTempC = 22,
            highC = 26,
            lowC = 17,
            humidityPercent = 54,
            windKmh = 12,
            weatherCode = 1,
            isDay = true,
            hourly = emptyList(),
            daily = emptyList(),
        )
    }
    val dockPillBg = if (colors.isDark) Color(0x66121A2B) else Color(0x88EDF3FC)
    val dockRim = if (colors.isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.72f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(66.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(type.accentColorHex).copy(alpha = if (colors.isDark) 0.14f else 0.10f),
                        dockPillBg,
                    ),
                ),
            )
            .border(0.8.dp, dockRim, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (colors.isDark) Color(0xAA0F1625) else Color(0xCCF8FAFF))
                .border(0.8.dp, dockRim, RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            // Subtle decorative mock Dock icon on the left to show 2-slot proportion
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(OpalPalette.ChipFill)
                    .border(0.6.dp, dockRim, RoundedCornerShape(10.dp)),
            )
            DockWidgetCapsule(
                type = type,
                vertical = false,
                width = 136.dp,
                height = 44.dp,
                telemetry = sampleTelemetry,
                weather = sampleWeather,
                mediaTitle = if (isZh) "晴天 · 周杰伦" else "Midnight City",
                mediaPlaying = true,
                mediaArtworkBase64 = "",
                isZh = isZh,
                interactive = false,
                optionIndex = optionIndex,
                onOpenControlCenter = {},
                onPlayPause = {},
                onNextTrack = {},
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(OpalPalette.ChipFill)
                    .border(0.6.dp, dockRim, RoundedCornerShape(10.dp)),
            )
        }
    }
}

@Composable
private fun DockWidgetCapsule(
    type: DockWidgetType,
    vertical: Boolean,
    width: Dp,
    height: Dp,
    telemetry: DockTelemetrySnapshot,
    weather: WeatherSnapshot,
    mediaTitle: String,
    mediaPlaying: Boolean,
    mediaArtworkBase64: String,
    isZh: Boolean,
    interactive: Boolean = true,
    reserveDotsInset: Boolean = false,
    optionIndex: Int = 0,
    onPreviousTrack: () -> Unit = {},
    onOpenControlCenter: () -> Unit,
    onPlayPause: () -> Unit,
    onNextTrack: () -> Unit,
) {
    val colors = LocalOpalColors.current
    val accent = Color(type.accentColorHex)
    val shape = RoundedCornerShape((minOf(width.value, height.value) * 0.25f).coerceIn(8f, 14f).dp)
    val fillBrush = Brush.verticalGradient(
        listOf(
            if (colors.isDark) Color(0x4228354E) else Color(0xB8FFFFFF),
            if (colors.isDark) Color(0x36131B2B) else Color(0x8CEAF2FF),
        ),
    )
    val rimBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (colors.isDark) 0.28f else 0.78f),
            accent.copy(alpha = if (colors.isDark) 0.24f else 0.22f),
        ),
    )

    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(shape)
            .background(fillBrush)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = if (colors.isDark) 0.16f else 0.12f),
                        Color.Transparent,
                    ),
                    center = Offset(0f, 0f),
                    radius = 160f,
                ),
            )
            .border(0.75.dp, rimBrush, shape)
            .padding(
                start = if (vertical) 4.dp else 8.dp,
                end = if (vertical) (if (reserveDotsInset) 7.dp else 4.dp) else 8.dp,
                top = if (vertical) 6.dp else 4.dp,
                bottom = if (vertical) 6.dp else (if (reserveDotsInset) 7.dp else 4.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val compactScale = if (vertical) {
            val usableWidth = (width.value - if (reserveDotsInset) 11f else 8f).coerceAtLeast(12f)
            minOf(usableWidth / 40f, (height.value - 12f) / 98f).coerceIn(0.42f, 1.12f)
        } else minOf(width.value / 132f, height.value / 46f).coerceIn(0.75f, 1.12f)
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                density = density.density * compactScale, fontScale = density.fontScale,
            ),
        ) {
        when (type) {
            DockWidgetType.PERF_POWER -> PerfPowerCapsuleBody(if (optionIndex == 1) telemetry.copy(gpuPercent = null) else telemetry, vertical, accent)
            DockWidgetType.TIME_STATUS_COMBO -> TimeStatusCapsuleBody(telemetry, vertical, accent, showTemperature = optionIndex == 1)
            DockWidgetType.BATTERY_CHARGE -> BatteryChargeCapsuleBody(telemetry, vertical, showStatus = optionIndex == 1, isZh = isZh)
            DockWidgetType.MINI_MEDIA -> MiniMediaCapsuleBody(
                title = mediaTitle,
                isPlaying = mediaPlaying,
                artworkBase64 = mediaArtworkBase64,
                vertical = vertical,
                accent = accent,
                interactive = interactive,
                onPlayPause = onPlayPause,
                onNextTrack = onNextTrack,
                onPreviousTrack = onPreviousTrack,
                showPrevious = optionIndex == 0,
            )
            DockWidgetType.TALLY -> DockTallyBody(vertical, isZh, interactive, optionIndex)
            DockWidgetType.TIME_WEATHER -> TimeWeatherCapsuleBody(telemetry, weather, vertical, isZh, accent, fahrenheit = optionIndex == 1)
            DockWidgetType.NET_FPS -> NetFpsCapsuleBody(telemetry, vertical, accent, showRefresh = optionIndex == 0)
        }
        }
    }
}

@Composable
private fun PerfPowerCapsuleBody(
    t: DockTelemetrySnapshot,
    vertical: Boolean,
    accent: Color,
) {
    val wattText = DockTelemetryMath.formatWatts(t.powerWatts, t.isCharging)
    val tempText = DockTelemetryMath.formatTemp(t.tempCelsius)
    val wattColor = if (t.isCharging) OpalPalette.AccentEmerald else OpalPalette.TextPrimary
    if (vertical) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            OpalText(wattText, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = wattColor, fontFamily = FontFamily.Monospace, maxLines = 1)
            OpalText(tempText, fontSize = 8.5.sp, color = OpalPalette.TextSecondary, fontFamily = FontFamily.Monospace, maxLines = 1)
            MicroLoadBarRow("C", t.cpuPercent, accent, compact = true)
            MicroLoadBarRow(t.secondaryLoadLabel.take(1), t.secondaryLoadPercent, OpalPalette.AccentCyan, compact = true)
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OpalText(wattText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = wattColor, fontFamily = FontFamily.Monospace)
                OpalText(tempText, fontSize = 9.sp, color = OpalPalette.TextSecondary, fontFamily = FontFamily.Monospace)
            }
            MicroLoadBarRow("C", t.cpuPercent, accent, compact = false)
            MicroLoadBarRow(t.secondaryLoadLabel.take(1), t.secondaryLoadPercent, OpalPalette.AccentCyan, compact = false)
        }
    }
}

@Composable
private fun MicroLoadBarRow(
    label: String,
    percent: Int,
    barColor: Color,
    compact: Boolean,
) {
    val clamped = percent.coerceIn(0, 100)
    val trackColor = OpalPalette.TextPrimary.copy(alpha = if (OpalPalette.isDark) 0.14f else 0.10f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        OpalText(
            text = label,
            fontSize = if (compact) 7.5.sp else 8.sp,
            fontWeight = FontWeight.SemiBold,
            color = OpalPalette.TextSecondary,
            fontFamily = FontFamily.Monospace,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(3.5.dp)
                .clip(CircleShape)
                .background(trackColor),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction = clamped / 100f)
                    .clip(CircleShape)
                    .background(barColor),
            )
        }
        if (!compact) {
            OpalText(
                text = if (percent < 0) "—" else "$clamped%",
                fontSize = 8.sp,
                color = OpalPalette.TextSecondary,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun TimeStatusCapsuleBody(
    t: DockTelemetrySnapshot,
    vertical: Boolean,
    accent: Color,
    showTemperature: Boolean,
) {
    val metricText = if (showTemperature) DockTelemetryMath.formatTemp(t.tempCelsius) else "C ${t.cpuText}"
    val wattText = DockTelemetryMath.formatWatts(t.powerWatts, t.isCharging)
    val batColor = if (t.isCharging) OpalPalette.AccentEmerald else OpalPalette.TextSecondary
    if (vertical) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            OpalText(t.timeText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
            Box(
                modifier = Modifier
                    .width(22.dp)
                    .height(1.dp)
                    .background(OpalPalette.BorderHairline),
            )
            OpalText(t.batteryText, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = batColor, fontFamily = FontFamily.Monospace, maxLines = 1)
            OpalText(wattText, fontSize = 8.5.sp, color = accent, fontFamily = FontFamily.Monospace, maxLines = 1)
            OpalText(metricText, fontSize = 8.sp, color = OpalPalette.TextSecondary, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OpalText(
                text = t.timeText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                OpalText(
                    text = "${if (t.isCharging) "⚡" else ""}${t.batteryText}·$wattText",
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = batColor,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                )
                OpalText(
                    text = metricText,
                    fontSize = 8.sp,
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BatteryChargeCapsuleBody(
    t: DockTelemetrySnapshot,
    vertical: Boolean,
    showStatus: Boolean,
    isZh: Boolean,
) {
    val chargeStatus = if (t.batteryPercent < 0) "—" else if (t.isCharging) (if (isZh) "充电" else "Charge") else (if (isZh) "放电" else "Discharge")
    val ringColor = when {
        t.isCharging -> OpalPalette.AccentEmerald
        t.batteryPercent <= 15 -> OpalPalette.AccentDanger
        t.batteryPercent <= 25 -> OpalPalette.AccentAmber
        else -> OpalPalette.AccentBlue
    }
    val wattText = DockTelemetryMath.formatWatts(t.powerWatts, t.isCharging)
    val tempText = if (showStatus) chargeStatus else DockTelemetryMath.formatTemp(t.tempCelsius)
    if (vertical) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            MiniBatteryRing(t.batteryPercent, t.isCharging, ringColor, size = 28.dp)
            OpalText(wattText, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = ringColor, fontFamily = FontFamily.Monospace, maxLines = 1)
            OpalText(tempText, fontSize = 8.5.sp, color = OpalPalette.TextSecondary, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MiniBatteryRing(t.batteryPercent, t.isCharging, ringColor, size = 26.dp)
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                OpalText(wattText, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ringColor, fontFamily = FontFamily.Monospace, maxLines = 1)
                OpalText(
                    text = "${t.batteryText} · $tempText",
                    fontSize = 8.5.sp,
                    color = OpalPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MiniBatteryRing(
    percent: Int,
    isCharging: Boolean,
    ringColor: Color,
    size: Dp,
) {
    val track = OpalPalette.TextPrimary.copy(alpha = if (OpalPalette.isDark) 0.16f else 0.12f)
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sw = 2.6.dp.toPx()
            val inset = sw / 2f
            val arcSize = Size(this.size.width - sw, this.size.height - sw)
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = (percent.coerceIn(0, 100) / 100f) * 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
        }
        OpalText(
            text = if (isCharging) "⚡" else if (percent < 0) "—" else "$percent",
            fontSize = if (isCharging) 9.sp else 8.sp,
            fontWeight = FontWeight.Bold,
            color = ringColor,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun MiniMediaCapsuleBody(
    title: String,
    isPlaying: Boolean,
    artworkBase64: String,
    vertical: Boolean,
    accent: Color,
    interactive: Boolean,
    onPlayPause: () -> Unit,
    onNextTrack: () -> Unit,
    onPreviousTrack: () -> Unit,
    showPrevious: Boolean,
) {
    val artBitmap = remember(artworkBase64) {
        if (artworkBase64.isBlank()) {
            null
        } else {
            runCatching {
                val bytes = Base64.decode(artworkBase64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val artBox: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(if (showPrevious && vertical) 21.dp else 28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.72f), OpalPalette.AccentBlue.copy(alpha = 0.65f))))
                .border(0.6.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (artBitmap != null) {
                Image(
                    bitmap = artBitmap,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                OpalText("♪", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }

    if (vertical) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            artBox()
            if (showPrevious) MiniMediaIconButton(isPause = false, isNext = false, isPrevious = true, interactive = interactive, onClick = onPreviousTrack)
            MiniMediaIconButton(isPause = isPlaying, isNext = false, interactive = interactive, onClick = onPlayPause)
            MiniMediaIconButton(isPause = false, isNext = true, interactive = interactive, onClick = onNextTrack)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            artBox()
            if (showPrevious) MiniMediaIconButton(isPause = false, isNext = false, isPrevious = true, interactive = interactive, onClick = onPreviousTrack)
            else Spacer(Modifier.width(4.dp))
            MiniMediaIconButton(isPause = isPlaying, isNext = false, interactive = interactive, onClick = onPlayPause)
            MiniMediaIconButton(isPause = false, isNext = true, interactive = interactive, onClick = onNextTrack)
        }
    }
}

@Composable
private fun MiniMediaIconButton(
    isPause: Boolean,
    isNext: Boolean,
    interactive: Boolean,
    onClick: () -> Unit,
    isPrevious: Boolean = false,
) {
    val tint = OpalPalette.TextPrimary
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(OpalPalette.ChipFill)
            .then(if (interactive) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(11.dp)) {
            val w = size.width
            val h = size.height
            if (isPrevious) {
                val tri = Path().apply {
                    moveTo(w * 0.86f, h * 0.15f)
                    lineTo(w * 0.32f, h * 0.50f)
                    lineTo(w * 0.86f, h * 0.85f)
                    close()
                }
                drawPath(tri, color = tint)
                drawRoundRect(tint, Offset(w * 0.10f, h * 0.16f), Size(w * 0.16f, h * 0.68f), CornerRadius(1.5f, 1.5f))
            } else if (isNext) {
                val tri = Path().apply {
                    moveTo(w * 0.14f, h * 0.15f)
                    lineTo(w * 0.68f, h * 0.50f)
                    lineTo(w * 0.14f, h * 0.85f)
                    close()
                }
                drawPath(tri, color = tint)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.74f, h * 0.16f),
                    size = Size(w * 0.16f, h * 0.68f),
                    cornerRadius = CornerRadius(1.5f, 1.5f),
                )
            } else if (isPause) {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.20f, h * 0.16f),
                    size = Size(w * 0.22f, h * 0.68f),
                    cornerRadius = CornerRadius(2f, 2f),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.58f, h * 0.16f),
                    size = Size(w * 0.22f, h * 0.68f),
                    cornerRadius = CornerRadius(2f, 2f),
                )
            } else {
                val tri = Path().apply {
                    moveTo(w * 0.24f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.50f)
                    lineTo(w * 0.24f, h * 0.86f)
                    close()
                }
                drawPath(tri, color = tint)
            }
        }
    }
}

@Composable
private fun TimeWeatherCapsuleBody(
    t: DockTelemetrySnapshot,
    w: WeatherSnapshot,
    vertical: Boolean,
    isZh: Boolean,
    accent: Color,
    fahrenheit: Boolean,
) {
    val tempText = if (w.isPlaceholder) "—°" else if (fahrenheit) "${kotlin.math.round(w.temperatureC * 1.8 + 32).toInt()}°F" else "${w.temperatureC}°C"
    val weatherGlyph = if (w.isPlaceholder) "—" else when (w.weatherCode) {
        0 -> if (w.isDay) "☀" else "☾"
        1, 2 -> "⛅"
        3, 45, 48 -> "☁"
        in 51..67, in 80..82 -> "🌧"
        in 71..77, 85, 86 -> "❄"
        in 95..99 -> "⛈"
        else -> "☀"
    }
    val dateLabel = if (isZh) t.dateShortZh else t.dateShortEn
    if (vertical) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            OpalText(t.timeText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
            OpalText(weatherGlyph, fontSize = 14.sp)
            OpalText(tempText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = accent, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                OpalText(t.timeText, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                OpalText(dateLabel, fontSize = 8.sp, color = OpalPalette.TextSecondary)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                OpalText(weatherGlyph, fontSize = 12.sp)
                OpalText(tempText, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = accent, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun NetFpsCapsuleBody(
    t: DockTelemetrySnapshot,
    vertical: Boolean,
    accent: Color,
    showRefresh: Boolean,
) {
    val statusText = if (showRefresh) t.refreshText else if (t.networkOnline) "ON" else "OFF"
    val downText = DockTelemetryMath.formatNetSpeed(t.rxBytesPerSec)
    val upText = DockTelemetryMath.formatNetSpeed(t.txBytesPerSec)
    val dotColor = if (t.networkOnline) OpalPalette.AccentEmerald else OpalPalette.AccentAmber
    if (vertical) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(dotColor))
                OpalText(statusText, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = accent, fontFamily = FontFamily.Monospace, maxLines = 1)
            }
            OpalText("↓$downText", fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1)
            OpalText("↑$upText", fontSize = 8.sp, color = OpalPalette.TextSecondary, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                OpalText("↓$downText", fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                OpalText("↑$upText", fontSize = 8.5.sp, color = OpalPalette.TextSecondary, fontFamily = FontFamily.Monospace)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(modifier = Modifier.size(5.5.dp).clip(CircleShape).background(dotColor))
                OpalText(statusText, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = accent, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
