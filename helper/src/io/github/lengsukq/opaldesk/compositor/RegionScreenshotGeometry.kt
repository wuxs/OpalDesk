package io.github.lengsukq.opaldesk.compositor

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/** Coordinates in source pixels; right and bottom are exclusive, as in Bitmap. */
internal data class CropBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

internal data class CropPoint(val x: Double, val y: Double)

internal class RegionScreenshotGeometry private constructor(
    val pixelsWide: Int, val pixelsHigh: Int, val scale: Double, val left: Double, val top: Double,
) {
    val right get() = left + pixelsWide * scale
    val bottom get() = top + pixelsHigh * scale
    fun point(x: Double, y: Double, clamp: Boolean): CropPoint? {
        if (!x.isFinite() || !y.isFinite()) return null
        if (!clamp && (x < left || x > right || y < top || y > bottom)) return null
        return CropPoint(((x - left) / scale).coerceIn(0.0, pixelsWide.toDouble()),
            ((y - top) / scale).coerceIn(0.0, pixelsHigh.toDouble()))
    }

    fun box(start: CropPoint, end: CropPoint): CropBox? {
        if (start.x == end.x || start.y == end.y) return null
        val x1 = floor(minOf(start.x, end.x)).toInt().coerceIn(0, pixelsWide)
        val y1 = floor(minOf(start.y, end.y)).toInt().coerceIn(0, pixelsHigh)
        val x2 = ceil(maxOf(start.x, end.x)).toInt().coerceIn(0, pixelsWide)
        val y2 = ceil(maxOf(start.y, end.y)).toInt().coerceIn(0, pixelsHigh)
        return if (x1 < x2 && y1 < y2) CropBox(x1, y1, x2, y2) else null
    }

    companion object {
        fun fit(imageW: Int, imageH: Int, viewW: Int, viewH: Int): RegionScreenshotGeometry? {
            if (minOf(imageW, imageH, viewW, viewH) <= 0) return null
            val scale = min(viewW.toDouble() / imageW, viewH.toDouble() / imageH)
            return RegionScreenshotGeometry(imageW, imageH, scale,
                (viewW - imageW * scale) / 2, (viewH - imageH * scale) / 2)
        }
    }
}
