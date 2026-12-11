package io.github.lengsukq.opalcast.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.lengsukq.opalcast.R
import io.github.lengsukq.opalcast.compat.AndroidApiCompat
import io.github.lengsukq.opalcast.net.OpalCastClient
import io.github.lengsukq.opalcast.prefs.ReceiverPrefs

internal data class CastViewerChromeViews(
    val collapsedHandle: TextView,
    val expandedToolbar: HorizontalScrollView,
    val resetSecondaryControls: () -> Unit,
    val statusLabel: TextView,
    val modeBtn: TextView,
    val floatMirrorBtn: TextView,
    val bitrateBtn: TextView,
    val bitratePickerBar: HorizontalScrollView,
    val blackoutBtn: TextView,
    val imeBtn: TextView,
    val micBtn: TextView,
    val camBtn: TextView,
    val flipCamBtn: TextView,
    val fullscreenExitChip: TextView,
    val composingPill: TextView,
    val overlayCard: LinearLayout,
    val overlayTitle: TextView,
    val overlaySubtitle: TextView,
    val overlayRetryBtn: TextView,
)

internal data class CastViewerToolbarCallbacks(
    val onScheduleAutoCollapse: (Long) -> Unit,
    val onExpandToolbar: () -> Unit,
    val onCollapseToolbar: () -> Unit,
    val onBack: () -> Unit,
    val onHome: () -> Unit,
    val onToggleDisplayMode: () -> Unit,
    val onPopOutMirror: () -> Unit,
    val onSelectBitrateKbps: (Int) -> Unit,
    val onToggleBlackout: () -> Unit,
    val onToggleIme: () -> Unit,
    val onToggleMic: () -> Unit,
    val onToggleCamera: () -> Unit,
    val onFlipCamera: () -> Unit,
    val onOpenAppPicker: () -> Unit,
    val onRefreshKeyFrame: () -> Unit,
    val onTogglePerformance: () -> Unit,
    val onDisconnect: () -> Unit,
    val onExitFullscreen: () -> Unit,
    val onRetryConnect: () -> Unit,
)

/**
 * Pure Framework Views fullscreen toolbar, overlay card, and status state helper for [CastViewerActivity].
 */
internal object CastViewerToolbarHelper {
    fun attachChromeViews(
        activity: Activity,
        rootFrame: FrameLayout,
        initialPeerName: String,
        callbacks: CastViewerToolbarCallbacks,
    ): CastViewerChromeViews {
        val pal = OpalCastTheme.resolve(activity)
        val dp = { v: Int -> OpalCastTheme.dp(activity, v) }

        val collapsedHandle = TextView(activity).apply {
            text = activity.getString(R.string.viewer_toolbar_handle)
            setTextColor(0xE6E0FBF5.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = OpalCastTheme.roundedDrawable(activity, 0xCC171E29.toInt(), 99, 0x9952637C.toInt(), 1f)
            setPadding(dp(14), dp(5), dp(14), dp(5))
            visibility = View.GONE
            isFocusable = true
            setOnClickListener { callbacks.onExpandToolbar() }
        }

        val dragGrip = TextView(activity).apply {
            text = "⠿"
            setTextColor(0xFFE6FFFA.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            contentDescription = activity.getString(R.string.viewer_drag_toolbar)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        rootFrame.addView(
            collapsedHandle,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply { topMargin = dp(10) },
        )

        val barInner = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = OpalCastTheme.roundedDrawable(activity, 0xEB171E29.toInt(), 16, 0x9952637C.toInt(), 1f)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        barInner.addView(dragGrip)

        val statusLabel = TextView(activity).apply {
            text = initialPeerName
            setTextColor(0xFFF0FDF9.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            maxWidth = dp(160)
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(4), 0, dp(8), 0)
        }
        barInner.addView(statusLabel)

        fun addToolChip(
            label: String,
            tintBg: Int = 0x1FFFFFFF,
            tintText: Int = 0xFFE8EDF5.toInt(),
            parent: LinearLayout = barInner,
            onClick: () -> Unit,
        ): TextView {
            val tv = TextView(activity).apply {
                text = label
                setTextColor(tintText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                background = OpalCastTheme.roundedDrawable(activity, tintBg, 10, 0x2EFFFFFF, 0.8f)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                minHeight = dp(40)
                isFocusable = true
                setOnFocusChangeListener { _, focused ->
                    background = OpalCastTheme.roundedDrawable(activity, tintBg, 10, if (focused) 0xFF91ACED.toInt() else 0x2EFFFFFF, if (focused) 2f else 0.8f)
                    if (focused) callbacks.onScheduleAutoCollapse(60_000L)
                }
                setOnClickListener {
                    callbacks.onScheduleAutoCollapse(5_000L)
                    onClick()
                }
            }
            parent.addView(
                tv,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(6)
                },
            )
            return tv
        }

        addToolChip(activity.getString(R.string.common_back), onClick = callbacks.onBack)
        val fullscreenExitChip = addToolChip(activity.getString(R.string.viewer_exit_fullscreen),
            tintBg = 0xD90D9488.toInt(), onClick = callbacks.onExitFullscreen).apply { visibility = View.GONE }
        addToolChip(activity.getString(R.string.common_home), onClick = callbacks.onHome)
        val modeBtn = addToolChip(activity.getString(R.string.viewer_chip_to_mirror), onClick = callbacks.onToggleDisplayMode)
        val imeBtn = addToolChip(activity.getString(R.string.viewer_chip_keyboard), onClick = callbacks.onToggleIme)
        addToolChip(activity.getString(R.string.viewer_chip_app_window), onClick = callbacks.onOpenAppPicker)
        addToolChip(
            activity.getString(R.string.viewer_chip_disconnect),
            tintBg = 0x38EF4444,
            tintText = 0xFFFCA5A5.toInt(),
            onClick = callbacks.onDisconnect,
        )
        val extraControls = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        lateinit var bitratePickerBar: HorizontalScrollView
        lateinit var moreChip: TextView
        fun resetSecondaryControls() {
            extraControls.visibility = View.GONE
            moreChip.isSelected = false
            moreChip.text = activity.getString(R.string.workspace_more_controls)
            bitratePickerBar.visibility = View.GONE
        }
        moreChip = addToolChip(activity.getString(R.string.workspace_more_controls)) {
            val expand = extraControls.visibility != View.VISIBLE
            extraControls.visibility = if (expand) View.VISIBLE else View.GONE
            moreChip.isSelected = expand
            moreChip.text = activity.getString(if (expand) R.string.workspace_fewer_controls else R.string.workspace_more_controls)
            if (!expand) bitratePickerBar.visibility = View.GONE
            if (expand) extraControls.post { (extraControls.parent as? LinearLayout)?.requestLayout() }
            callbacks.onScheduleAutoCollapse(10_000L)
        }
        addToolChip(activity.getString(R.string.viewer_chip_collapse), onClick = callbacks.onCollapseToolbar)
        barInner.addView(extraControls)
        val floatMirrorBtn = addToolChip(activity.getString(R.string.viewer_chip_float_window), parent = extraControls, onClick = callbacks.onPopOutMirror)
        val bitrateBtn = addToolChip(activity.getString(R.string.workspace_bitrate_auto), parent = extraControls) {
            bitratePickerBar.visibility = if (bitratePickerBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val blackoutBtn = addToolChip(activity.getString(R.string.viewer_chip_screen_off), parent = extraControls, onClick = callbacks.onToggleBlackout)
        val micBtn = addToolChip(activity.getString(R.string.viewer_chip_mic), parent = extraControls, onClick = callbacks.onToggleMic)
        val camBtn = addToolChip(activity.getString(R.string.viewer_chip_camera), parent = extraControls, onClick = callbacks.onToggleCamera)
        val flipCamBtn = addToolChip(activity.getString(R.string.viewer_chip_flip_camera), parent = extraControls, onClick = callbacks.onFlipCamera)
            .apply { visibility = View.GONE }
        addToolChip(activity.getString(R.string.workspace_performance), parent = extraControls, onClick = callbacks.onTogglePerformance)
        addToolChip(activity.getString(R.string.common_refresh), parent = extraControls, onClick = callbacks.onRefreshKeyFrame)

        val expandedToolbar = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = true
            addView(barInner)
        }
        rootFrame.addView(
            expandedToolbar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                topMargin = dp(10)
                leftMargin = dp(12)
                rightMargin = dp(12)
            },
        )

        val bitrateRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = OpalCastTheme.roundedDrawable(activity, 0xE60B1D26.toInt(), 16, 0x552DD4BF, 1f)
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        ReceiverPrefs.BITRATE_PRESETS_KBPS.forEachIndexed { idx, kbps ->
            val tv = TextView(activity).apply {
                text = if (kbps == 0) activity.getString(R.string.workspace_auto) else "${kbps / 1000}M"
                setTextColor(0xFFE6FFFA.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                background = OpalCastTheme.roundedDrawable(activity, 0x1FFFFFFF, 10, 0x2EFFFFFF, 0.8f)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                isFocusable = true
                minHeight = dp(40)
                setOnFocusChangeListener { _, focused -> if (focused) callbacks.onScheduleAutoCollapse(60_000L) }
                setOnClickListener {
                    callbacks.onScheduleAutoCollapse(5_000L)
                    bitratePickerBar.visibility = View.GONE
                    callbacks.onSelectBitrateKbps(kbps)
                }
            }
            bitrateRow.addView(
                tv,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) leftMargin = dp(6)
                },
            )
        }
        bitratePickerBar = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(bitrateRow)
        }
        rootFrame.addView(
            bitratePickerBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply { topMargin = dp(56); leftMargin = dp(12); rightMargin = dp(12) },
        )

        var relativeX = .5f
        var relativeY = 0f
        var safeTop = dp(14)
        fun applyPosition() {
            fun place(view: View) {
                if (view.width <= 0 || view.height <= 0) return
                val travelX = (rootFrame.width - view.width - dp(16)).coerceAtLeast(0)
                val travelY = (rootFrame.height - view.height - safeTop - dp(8)).coerceAtLeast(0)
                view.translationX = dp(8) + travelX * relativeX - view.left
                view.translationY = safeTop + travelY * relativeY - view.top
            }
            place(expandedToolbar)
            place(collapsedHandle)
            if (bitratePickerBar.width > 0 && bitratePickerBar.height > 0) {
                val x = (expandedToolbar.x + (expandedToolbar.width - bitratePickerBar.width) / 2f)
                    .coerceIn(0f, (rootFrame.width - bitratePickerBar.width).coerceAtLeast(0).toFloat())
                val below = expandedToolbar.y + expandedToolbar.height + dp(6)
                val y = (if (below + bitratePickerBar.height <= rootFrame.height) below
                    else expandedToolbar.y - bitratePickerBar.height - dp(6))
                    .coerceIn(0f, (rootFrame.height - bitratePickerBar.height).coerceAtLeast(0).toFloat())
                bitratePickerBar.translationX = x - bitratePickerBar.left
                bitratePickerBar.translationY = y - bitratePickerBar.top
            }
        }
        listOf(rootFrame, expandedToolbar, collapsedHandle, bitratePickerBar).forEach { view ->
            view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPosition() }
        }
        var lastX = 0f
        var lastY = 0f
        var pointerId = -1
        dragGrip.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointerId = event.getPointerId(0)
                    lastX = event.rawX
                    lastY = event.rawY
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    callbacks.onScheduleAutoCollapse(60_000L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.getPointerId(0) == pointerId) {
                        val travelX = rootFrame.width - expandedToolbar.width - dp(16)
                        val travelY = rootFrame.height - expandedToolbar.height - safeTop - dp(8)
                        if (travelX > 0) relativeX = (relativeX + (event.rawX - lastX) / travelX).coerceIn(0f, 1f)
                        if (travelY > 0) relativeY = (relativeY + (event.rawY - lastY) / travelY).coerceIn(0f, 1f)
                        lastX = event.rawX; lastY = event.rawY
                        applyPosition()
                        callbacks.onScheduleAutoCollapse(60_000L)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                    pointerId = -1
                    view.parent.requestDisallowInterceptTouchEvent(false)
                    callbacks.onScheduleAutoCollapse(5_000L)
                    true
                }
                else -> true
            }
        }

        val composingPill = TextView(activity).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = OpalCastTheme.roundedDrawable(activity, 0xE60D9488.toInt(), 12, 0x66FFFFFF, 1f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            visibility = View.GONE
        }
        rootFrame.addView(
            composingPill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply { bottomMargin = dp(18) },
        )

        val overlayCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = OpalCastTheme.roundedDrawable(activity, 0xEB232B38.toInt(), 20, 0xFF52637C.toInt(), 1.1f)
            setPadding(dp(24), dp(22), dp(24), dp(22))
        }
        val overlayTitle = TextView(activity).apply {
            text = initialPeerName
            setTextColor(0xFFF0FDF9.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        val overlaySubtitle = TextView(activity).apply {
            text = activity.getString(R.string.viewer_connecting_tls)
            setTextColor(0xFFB8C2D1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        val overlayBtnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val overlayRetryBtn = OpalCastTheme.buildPillButton(
            activity,
            activity.getString(R.string.common_reconnect),
            pal.accent,
            Color.WHITE,
        ) { callbacks.onRetryConnect() }.apply { visibility = View.GONE }
        val backBtn = OpalCastTheme.buildPillButton(
            activity,
            activity.getString(R.string.viewer_back_home),
            0x22FFFFFF,
            0xFFE6FFFA.toInt(),
            0x33FFFFFF,
        ) { callbacks.onDisconnect() }
        overlayBtnRow.addView(
            overlayRetryBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(10)
            },
        )
        overlayBtnRow.addView(backBtn)

        overlayCard.addView(overlayTitle)
        overlayCard.addView(
            overlaySubtitle,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
                bottomMargin = dp(16)
            },
        )
        overlayCard.addView(overlayBtnRow)
        rootFrame.addView(
            overlayCard,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )

        AndroidApiCompat.observeTopCutoutInset(rootFrame) { cutoutTop ->
            val topMargin = maxOf(dp(14), cutoutTop + dp(8))
            safeTop = topMargin
            (collapsedHandle.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                if (lp.topMargin != topMargin) {
                    lp.topMargin = topMargin
                    collapsedHandle.layoutParams = lp
                }
            }
            (expandedToolbar.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                if (lp.topMargin != topMargin) {
                    lp.topMargin = topMargin
                    expandedToolbar.layoutParams = lp
                }
            }
            (bitratePickerBar.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val pickerTop = topMargin + dp(46)
                if (lp.topMargin != pickerTop) {
                    lp.topMargin = pickerTop
                    bitratePickerBar.layoutParams = lp
                }
            }
            applyPosition()
        }

        return CastViewerChromeViews(
            collapsedHandle = collapsedHandle,
            expandedToolbar = expandedToolbar,
            resetSecondaryControls = ::resetSecondaryControls,
            statusLabel = statusLabel,
            modeBtn = modeBtn,
            floatMirrorBtn = floatMirrorBtn,
            bitrateBtn = bitrateBtn,
            bitratePickerBar = bitratePickerBar,
            blackoutBtn = blackoutBtn,
            imeBtn = imeBtn,
            micBtn = micBtn,
            camBtn = camBtn,
            flipCamBtn = flipCamBtn,
            fullscreenExitChip = fullscreenExitChip,
            composingPill = composingPill,
            overlayCard = overlayCard,
            overlayTitle = overlayTitle,
            overlaySubtitle = overlaySubtitle,
            overlayRetryBtn = overlayRetryBtn,
        )
    }

    fun refreshToolbarStates(
        activity: Activity,
        chrome: CastViewerChromeViews,
        displayMode: Int,
        remoteBlackout: Boolean,
        imeVis: Boolean,
        micEnabled: Boolean,
        cameraEnabled: Boolean,
        bitrateKbps: Int = 0,
    ) {
        val isMirror = (displayMode == OpalCastClient.DISPLAY_MODE_MIRROR)
        chrome.modeBtn.text = activity.getString(if (isMirror) R.string.viewer_chip_to_desktop else R.string.viewer_chip_to_mirror)
        chrome.floatMirrorBtn.visibility = if (isMirror) View.VISIBLE else View.GONE
        chrome.bitrateBtn.text = if (bitrateKbps <= 0) activity.getString(R.string.workspace_bitrate_auto) else activity.getString(R.string.workspace_bitrate_value, bitrateKbps / 1000)
        chrome.bitrateBtn.background = OpalCastTheme.roundedDrawable(
            activity,
            if (bitrateKbps > 0) 0x4514B8A6 else 0x1FFFFFFF,
            10,
            if (bitrateKbps > 0) 0x882DD4BF.toInt() else 0x2EFFFFFF,
            0.8f,
        )
        chrome.blackoutBtn.text = activity.getString(if (remoteBlackout) R.string.viewer_chip_screen_on else R.string.viewer_chip_screen_off)
        chrome.blackoutBtn.background = OpalCastTheme.roundedDrawable(
            activity,
            if (remoteBlackout) 0x45F59E0B else 0x1FFFFFFF,
            10,
            if (remoteBlackout) 0x88F59E0B.toInt() else 0x2EFFFFFF,
            0.8f,
        )
        chrome.imeBtn.text = activity.getString(if (imeVis) R.string.viewer_chip_hide_keyboard else R.string.viewer_chip_keyboard)
        chrome.micBtn.text = activity.getString(if (micEnabled) R.string.viewer_chip_mute_mic else R.string.viewer_chip_mic)
        chrome.micBtn.background = OpalCastTheme.roundedDrawable(
            activity,
            if (micEnabled) 0x4514B8A6 else 0x1FFFFFFF,
            10,
            if (micEnabled) 0x882DD4BF.toInt() else 0x2EFFFFFF,
            0.8f,
        )
        chrome.camBtn.text = activity.getString(if (cameraEnabled) R.string.viewer_chip_stop_camera else R.string.viewer_chip_camera)
        chrome.flipCamBtn.visibility = if (cameraEnabled) View.VISIBLE else View.GONE
    }
}
