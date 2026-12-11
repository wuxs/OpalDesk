package io.github.lengsukq.opaldesk.compositor

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.view.PixelCopy
import android.view.WindowManager
import android.view.Window
import android.widget.Toast
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.lengsukq.opaldesk.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Standard public-API Control Center helpers for Local/External DeX:
 * - Activity window brightness control (zero extra permissions)
 * - Media playback transport via [AudioManager.dispatchMediaKeyEvent]
 * - Orientation lock (Auto / Landscape / Portrait)
 * - Full-screen ([PixelCopy]) & focused-window ([LiveWindowPreviewRegistry]) screenshots saved to
 *   MediaStore Gallery (`Pictures/OpalDesk`) and copied to clipboard.
 */
internal val LocalDesktopCaptureWindow = staticCompositionLocalOf<Window?> { null }

object ControlCenterActions {
    private val mainHandler = Handler(Looper.getMainLooper())

    tailrec fun findActivity(ctx: Context?): Activity? = when (ctx) {
        is Activity -> ctx
        is ContextWrapper -> findActivity(ctx.baseContext)
        else -> null
    }

    fun isBrightnessAutomatic(ctx: Context): Boolean =
        (findActivity(ctx)?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) < 0f

    fun readInitialBrightness(ctx: Context): Float {
        val act = findActivity(ctx)
        val overrideVal = act?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (overrideVal in 0f..1f) return overrideVal
        val sys = runCatching {
            Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        }.getOrDefault(128)
        return (sys / 255f).coerceIn(0.08f, 1f)
    }

    fun applyWindowBrightness(ctx: Context, brightness: Float) {
        val win = findActivity(ctx)?.window ?: return
        val lp = win.attributes
        lp.screenBrightness = if (brightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            brightness.coerceIn(0.05f, 1.0f)
        }
        win.attributes = lp
    }

    fun readOrientationMode(ctx: Context): Int {
        return when (findActivity(ctx)?.requestedOrientation) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE -> 1
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT -> 2
            else -> 0
        }
    }

    fun applyOrientationMode(ctx: Context, mode: Int) {
        val act = findActivity(ctx) ?: return
        act.requestedOrientation = when (mode) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun dispatchMediaKey(audioMgr: AudioManager?, keyCode: Int) {
        if (audioMgr == null) return
        val now = SystemClock.uptimeMillis()
        runCatching {
            audioMgr.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioMgr.dispatchMediaKeyEvent(KeyEvent(now, now + 15L, KeyEvent.ACTION_UP, keyCode, 0))
        }
    }

    fun captureFocusedWindowScreenshot(ctx: Context, windowId: Int) {
        if (windowId <= 0) {
            Toast.makeText(ctx, "当前没有可截取的焦点窗口", Toast.LENGTH_SHORT).show()
            return
        }
        val bmp = LiveWindowPreviewRegistry.captureScreenshot(windowId, maxLongEdge = 2400)
        if (bmp == null || bmp.isRecycled) {
            Toast.makeText(ctx, "无法获取当前窗口画面", Toast.LENGTH_SHORT).show()
            return
        }
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false) ?: bmp
        saveBitmapAsync(ctx.applicationContext, copy, prefix = "OpalDesk_Win")
    }

    internal fun canCaptureDesktop(win: Window?): Boolean {
        if (win == null || win.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return false
        val decor = win.decorView
        return decor.isAttachedToWindow && decor.isShown && decor.width > 0 && decor.height > 0
    }

    fun captureDesktopScreenshot(ctx: Context, desktopWindow: Window? = null) {
        val win = desktopWindow ?: findActivity(ctx)?.window
        captureDesktopFrame(ctx, win) { bmp -> saveBitmapAsync(ctx.applicationContext, bmp, "OpalDesk_Desktop") }
    }

    fun captureRegionScreenshot(ctx: Context, desktopWindow: Window? = null) {
        val win = desktopWindow ?: findActivity(ctx)?.window
        if (win == null || !canCaptureDesktop(win)) {
            Toast.makeText(ctx, R.string.region_shot_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val decor = win.decorView
        if (decor.getTag(R.id.region_shot_pending) != null) return
        decor.setTag(R.id.region_shot_pending, true)
        val done = { decor.setTag(R.id.region_shot_pending, null) }
        captureDesktopFrame(ctx, win, onFailure = done) { bmp ->
            RegionScreenshotEditor.show(win, bmp, finished = done) { makeCrop ->
                saveBitmapAsync(ctx.applicationContext, "OpalDesk_Region", makeCrop)
            }
        }
    }

    /** Copy the presented desktop window once; never fall back to drawing secure views or raw surfaces. */
    private fun captureDesktopFrame(ctx: Context, win: Window?, onFailure: () -> Unit = {}, ready: (Bitmap) -> Unit) {
        fun failed() {
            onFailure()
            Toast.makeText(ctx, R.string.region_shot_unavailable, Toast.LENGTH_SHORT).show()
        }
        if (win == null || !canCaptureDesktop(win)) { failed(); return }
        val decor = win.decorView
        val width = decor.width
        val height = decor.height
        val bmp = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.getOrNull()
        if (bmp == null) { failed(); return }
        runCatching {
            PixelCopy.request(win, bmp, { result ->
                if (result == PixelCopy.SUCCESS && canCaptureDesktop(win) && width == decor.width && height == decor.height) {
                    // Once handed to a view or worker, the bitmap may be in the render queue.
                    runCatching { ready(bmp) }.onFailure { failed() }
                } else { bmp.recycle(); failed() }
            }, mainHandler)
        }.onFailure { bmp.recycle(); failed() }
    }

    private fun saveBitmapAsync(appCtx: Context, bmp: Bitmap, prefix: String) =
        saveBitmapAsync(appCtx, prefix) { bmp }

    private fun saveBitmapAsync(appCtx: Context, prefix: String, makeBitmap: () -> Bitmap) {
        Thread({
            val uri = runCatching {
                val bmp = makeBitmap()
                try { saveToGallery(appCtx, bmp, prefix) }
                finally { if (!bmp.isRecycled) bmp.recycle() }
            }.getOrNull()
            mainHandler.post {
                if (uri != null) {
                    val copied = runCatching {
                        val cm = appCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newUri(appCtx.contentResolver, "OpalDesk Screenshot", uri))
                        cm != null
                    }.getOrDefault(false)
                    Toast.makeText(appCtx, appCtx.getString(if (copied) R.string.screenshot_saved_copied else R.string.screenshot_saved), Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(appCtx, R.string.screenshot_save_failed, Toast.LENGTH_LONG).show()
                }
            }
        }, "OpalScreenshotSave").start()
    }

    private fun saveToGallery(appCtx: Context, bmp: Bitmap, prefix: String): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val fileName = "${prefix}_$stamp.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OpalDesk")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = appCtx.contentResolver
        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        }.getOrNull()
            ?: return null
        return try {
            check(resolver.openOutputStream(uri)?.use { out ->
                val written = bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                written
            } == true) { "Screenshot PNG write failed" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                check(resolver.update(uri, done, null, null) > 0) { "Screenshot publish failed" }
            }
            uri
        } catch (_: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }
}
