package io.github.lengsukq.opaldesk.compositor

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.lengsukq.opaldesk.R
import kotlin.math.roundToInt

/** An attached dialog stays on the source display and owns pointer/key events
 * without involving the desktop's keyboard forwarding or its injection path. */
internal object RegionScreenshotEditor {
    fun show(source: Window, frame: Bitmap, finished: () -> Unit, save: (() -> Bitmap) -> Unit) {
        val decor = source.decorView
        val ctx = decor.context
        val dialog = Dialog(ctx, android.R.style.Theme_Material_Dialog_NoActionBar)
        val editorWindow = requireNotNull(dialog.window)
        editorWindow.setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
        editorWindow.attributes = editorWindow.attributes.apply { token = decor.windowToken }
        editorWindow.setBackgroundDrawable(ColorDrawable(Color.rgb(22, 25, 31)))
        editorWindow.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(false)
        fun dp(n: Int) = (n * ctx.resources.displayMetrics.density).roundToInt()
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val hint = TextView(ctx).apply {
            text = ctx.getString(R.string.region_shot_hint)
            setTextColor(Color.WHITE); textSize = 14f
            setPadding(dp(12), dp(6), dp(12), dp(2))
        }
        val confirm = Button(ctx).apply {
            text = ctx.getString(R.string.region_shot_save)
            isEnabled = false
        }
        val preview = RegionScreenshotPreview(ctx, frame) { box, ready ->
            confirm.isEnabled = box != null && ready
            val message = if (box == null) ctx.getString(R.string.region_shot_hint)
                else ctx.getString(R.string.region_shot_size, box.width, box.height)
            if (hint.text != message) hint.text = message
        }.apply { contentDescription = ctx.getString(R.string.region_shot_hint) }
        root.addView(preview, LinearLayout.LayoutParams(-1,0,1f))
        root.addView(hint)
        val buttons = LinearLayout(ctx).apply {
            gravity = Gravity.END
            setPadding(dp(8), 0, dp(8), dp(4))
            addView(Button(ctx).apply {
                text = ctx.getString(R.string.common_cancel)
                setOnClickListener { dialog.cancel() }
            })
            addView(confirm)
        }
        root.addView(buttons)
        dialog.setContentView(root)
        dialog.setTitle(R.string.region_shot_title)
        dialog.setOnKeyListener { _, key, event ->
            if (key != KeyEvent.KEYCODE_ESCAPE) false else {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) dialog.cancel()
                true
            }
        }
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { dialog.dismiss() }
        }
        confirm.setOnClickListener {
            if (!ControlCenterActions.canCaptureDesktop(source)) {
                Toast.makeText(ctx, R.string.region_shot_unavailable, Toast.LENGTH_SHORT).show()
                dialog.cancel()
            } else {
                val crop = preview.makeCropJob()
                if (crop == null) {
                    Toast.makeText(ctx, R.string.region_shot_unavailable, Toast.LENGTH_SHORT).show()
                } else {
                    confirm.isEnabled = false
                    dialog.dismiss()
                    save(crop)
                }
            }
        }
        dialog.setOnDismissListener {
            decor.removeOnAttachStateChangeListener(listener)
            confirm.setOnClickListener(null)
            preview.release()
            finished()
        }
        dialog.show()
        editorWindow.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        decor.addOnAttachStateChangeListener(listener)
    }
}
