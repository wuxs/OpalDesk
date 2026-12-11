package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View

/** A frozen, window-local bitmap; this view never reads or injects input into a live desktop. */
internal class RegionScreenshotPreview(context: Context, bitmap: Bitmap,
    private val changed: (CropBox?, Boolean) -> Unit) : View(context) {
    private var frame: Bitmap? = bitmap
    private var layout: RegionScreenshotGeometry? = null
    private var anchor: CropPoint? = null
    private var pointer = -1
    private var selection: CropBox? = null
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val image = RectF()
    private val crop = RectF()
    private val lineWidth = resources.displayMetrics.density * 2f
    init {
        setBackgroundColor(Color.rgb(16,18,22))
        pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_CROSSHAIR)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val bmp = frame ?: return
        layout = RegionScreenshotGeometry.fit(bmp.width, bmp.height, w, h)
        if (pointer != -1) clearSelection()
        layout?.let { image.set(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = frame ?: return
        val fit = layout ?: return
        ink.style = Paint.Style.FILL
        ink.color = Color.WHITE
        canvas.drawBitmap(bmp, null, image, ink)
        val box = selection ?: return
        crop.set((fit.left + box.left * fit.scale).toFloat(), (fit.top + box.top * fit.scale).toFloat(),
            (fit.left + box.right * fit.scale).toFloat(), (fit.top + box.bottom * fit.scale).toFloat())
        canvas.save()
        canvas.clipRect(image)
        canvas.clipOutRect(crop)
        canvas.drawColor(0x88000000.toInt())
        canvas.restore()
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = lineWidth
        ink.color = Color.WHITE
        canvas.drawRect(crop, ink)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val fit = layout ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.isFromSource(android.view.InputDevice.SOURCE_MOUSE) &&
                    event.buttonState and MotionEvent.BUTTON_PRIMARY == 0) return true
                clearSelection()
                anchor = fit.point(event.x.toDouble(), event.y.toDouble(), false) ?: return true
                pointer = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val i = event.findPointerIndex(pointer)
                val start = anchor ?: return true
                if (i < 0) { clearSelection(); return true }
                val end = fit.point(event.getX(i).toDouble(), event.getY(i).toDouble(), true) ?: return true
                selection = fit.box(start, end)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    pointer = -1
                    anchor = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                }
                changed(selection, pointer == -1)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> clearSelection()
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    private fun clearSelection() {
        anchor = null; pointer = -1; selection = null
        parent?.requestDisallowInterceptTouchEvent(false)
        changed(null, false)
        invalidate()
    }

    fun release() { frame = null; layout = null; clearSelection() }

    fun makeCropJob(): (() -> Bitmap)? {
        if (pointer != -1) return null
        val b = selection ?: return null
        val bmp = frame ?: return null
        // Always independent, even for a whole-image selection; saving may recycle its input.
        return {
            Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { copy ->
                Canvas(copy).drawBitmap(bmp, Rect(b.left, b.top, b.right, b.bottom),
                    Rect(0, 0, b.width, b.height), null)
            }
        }
    }
}
