package io.github.lengsukq.opaldesk.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import io.github.lengsukq.opaldesk.prefs.DesktopIconStyle

internal val LocalDesktopIconStyle = compositionLocalOf { DesktopIconStyle.NATIVE }

@Composable
internal fun DesktopStyledAppIcon(
    bitmap: ImageBitmap,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    contentScale: ContentScale = ContentScale.Fit,
    filterQuality: FilterQuality = FilterQuality.Low,
    preserveProfileBadge: Boolean = false,
    style: DesktopIconStyle = LocalDesktopIconStyle.current,
) {
    val effective = if (preserveProfileBadge) DesktopIconStyle.NATIVE else style
    val saturation by animateFloatAsState(if (effective == DesktopIconStyle.MONOCHROME) 0f else 1f,
        tween(180), label = "appIconSaturation")
    val filter = remember(saturation) {
        if (saturation >= .999f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) })
    }
    Image(bitmap, contentDescription, modifier.then(if (effective == DesktopIconStyle.ROUNDED) Modifier.clip(RoundedCornerShape(30)) else Modifier),
        alpha = alpha, contentScale = contentScale, colorFilter = filter, filterQuality = filterQuality)
}
