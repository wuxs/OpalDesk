package io.github.lengsukq.opaldesk.widgets

import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.ui.ChromeGlyph
import io.github.lengsukq.opaldesk.ui.LocalOpalColors
import io.github.lengsukq.opaldesk.ui.OpalGlyphIcon
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.widgets.renderers.WidgetGlassActionButton
import java.util.Locale

internal data class DesktopDisplayInfo(
    val name: String, val width: Int, val height: Int, val refreshHz: Float, val densityDpi: Int,
) {
    val resolution: String? get() = if (width > 0 && height > 0) "$width × $height" else null
    val refresh: String? get() = refreshHz.takeIf { it.isFinite() && it > 0f }?.let {
        String.format(Locale.ROOT, "%.2f", it).trimEnd('0').trimEnd('.') + " Hz"
    }
    val density: String? get() = densityDpi.takeIf { it > 0 }?.let { "$it dpi" }
    fun summary(isZh: Boolean) = listOfNotNull(
        name.ifBlank { if (isZh) "当前显示器" else "Current display" }, resolution, refresh, density,
    ).joinToString(" · ")
}

// The Compose view owns the target display. Never fall back to the phone's default display.
@Suppress("DEPRECATION")
private fun View.desktopDisplayInfo(): DesktopDisplayInfo? = display?.takeIf { it.isValid }?.let {
    val metrics = DisplayMetrics()
    it.getRealMetrics(metrics)
    DesktopDisplayInfo(it.name.orEmpty(), metrics.widthPixels, metrics.heightPixels, it.refreshRate, metrics.densityDpi)
}

@Composable
private fun rememberDesktopDisplay(): DesktopDisplayInfo? {
    val view = LocalView.current
    val config = LocalConfiguration.current
    var info by remember(view) { mutableStateOf<DesktopDisplayInfo?>(null) }
    DisposableEffect(view, config.orientation, config.densityDpi) {
        val manager = view.context.getSystemService(DisplayManager::class.java)
        fun update() { info = runCatching { view.desktopDisplayInfo() }.getOrNull() }
        var watchedId: Int? = null
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == watchedId) update()
            }
            override fun onDisplayRemoved(displayId: Int) {
                if (displayId == watchedId) info = null
            }
        }
        fun stop() {
            if (watchedId != null) manager?.unregisterDisplayListener(listener)
            watchedId = null
        }
        fun start() {
            stop()
            watchedId = view.display?.displayId
            if (watchedId != null) manager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
            update()
        }
        val attachment = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = start()
            override fun onViewDetachedFromWindow(v: View) { stop(); info = null }
        }
        view.addOnAttachStateChangeListener(attachment)
        if (view.isAttachedToWindow) start()
        onDispose { view.removeOnAttachStateChangeListener(attachment); stop() }
    }
    return info
}

@Composable
internal fun DisplayCardContent(
    isZh: Boolean, compact: Boolean, preferDensity: Boolean, copyEnabled: Boolean, onCopy: (String) -> Unit,
) {
    val info = rememberDesktopDisplay()
    val colors = LocalOpalColors.current
    val title = if (isZh) "显示器名片" else "Display Card"
    val copyLabel = if (isZh) "复制" else "Copy"
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tight = compact || maxWidth < 185.dp || maxHeight < 110.dp
        val details = if (tight) {
            if (preferDensity) info?.density ?: info?.refresh else info?.refresh ?: info?.density
        } else listOfNotNull(info?.refresh, info?.density).joinToString("   ·   ")
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OpalGlyphIcon(ChromeGlyph.EXTERNAL_MONITOR, colors.textSecondary, if (tight) 15.dp else 19.dp)
                OpalText(text = if (tight) title else info?.name?.takeIf { it.isNotBlank() } ?: title,
                    modifier = Modifier.weight(1f), color = colors.textSecondary, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1)
                WidgetGlassActionButton(label = copyLabel, contentDescription = if (isZh) "复制显示器信息" else "Copy display details",
                    size = if (tight) 26.dp else 30.dp, enabled = info != null && copyEnabled,
                    onClick = { info?.let { onCopy(it.summary(isZh)) } })
            }
            OpalText(info?.resolution ?: if (isZh) "暂无显示信息" else "Display unavailable",
                fontSize = if (tight) 17.sp else 27.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (!details.isNullOrEmpty()) OpalText(details, color = colors.textSecondary,
                fontSize = if (tight) 11.sp else 13.sp, maxLines = 1)
        }
    }
}
