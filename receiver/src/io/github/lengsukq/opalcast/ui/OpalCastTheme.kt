package io.github.lengsukq.opalcast.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.lengsukq.opalcast.prefs.ReceiverPrefs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * OpalCast companion design tokens — Apple/macOS Liquid Frosted Glass (液态毛玻璃) palette,
 * unified with OpalDesk (:helper), desktop, and browser receivers.
 */
data class OpalCastPalette(
    val isDark: Boolean,
    val bgCanvas: Int,
    val bgCard: Int,
    val bgElevated: Int,
    val border: Int,
    val borderStrong: Int,
    val inkPrimary: Int,
    val inkSecondary: Int,
    val inkMuted: Int,
    val accent: Int,
    val accentSoft: Int,
    val accentBorder: Int,
    val secondaryAccent: Int,
    val secondarySoft: Int,
    val amber: Int,
    val amberSoft: Int,
    val danger: Int,
    val dangerSoft: Int,
    val chipBg: Int,
    val inputBg: Int,
    val emerald: Int,
    val emeraldSoft: Int,
    val segmentedTrack: Int,
    val segmentedSelected: Int,
)

object OpalCastTheme {
    enum class CastIcon { DISCOVER, SETTINGS, REFRESH, QR_SCAN, COPY, BACK }

    private val Dark = OpalCastPalette(
        isDark = true,
        bgCanvas = 0xFF10141E.toInt(),
        bgCard = 0xC81E2536.toInt(),
        bgElevated = 0x8C171D2B.toInt(),
        border = 0x2EFFFFFF,
        borderStrong = 0x4AFFFFFF,
        inkPrimary = 0xFFF5F7FB.toInt(),
        inkSecondary = 0xFFA6AEBC.toInt(),
        inkMuted = 0xFF737B8C.toInt(),
        accent = 0xFF0A84FF.toInt(),
        accentSoft = 0x2E0A84FF,
        accentBorder = 0x660A84FF,
        secondaryAccent = 0xFF64D2FF.toInt(),
        secondarySoft = 0x2464D2FF,
        amber = 0xFFFF9F0A.toInt(),
        amberSoft = 0x29FF9F0A,
        danger = 0xFFFF453A.toInt(),
        dangerSoft = 0x29FF453A,
        chipBg = 0x18FFFFFF,
        inputBg = 0x7A0A0E17,
        emerald = 0xFF30D158.toInt(),
        emeraldSoft = 0x2930D158,
        segmentedTrack = 0x660A0D14,
        segmentedSelected = 0xD63B4152.toInt(),
    )

    private val Light = OpalCastPalette(
        isDark = false,
        bgCanvas = 0xFFECEDEF.toInt(),
        bgCard = 0xE6FFFFFF.toInt(),
        bgElevated = 0xA8F6F8FC.toInt(),
        border = 0x240F172A,
        borderStrong = 0x380F172A,
        inkPrimary = 0xFF0F172A.toInt(),
        inkSecondary = 0xFF42526B.toInt(),
        inkMuted = 0xFF647184.toInt(),
        accent = 0xFF007AFF.toInt(),
        accentSoft = 0x1F007AFF,
        accentBorder = 0x52007AFF,
        secondaryAccent = 0xFF0284C7.toInt(),
        secondarySoft = 0x1A0284C7,
        amber = 0xFFD97706.toInt(),
        amberSoft = 0x1CD97706,
        danger = 0xFFDC2626.toInt(),
        dangerSoft = 0x1ADC2626,
        chipBg = 0x120F172A,
        inputBg = 0xC4FFFFFF.toInt(),
        emerald = 0xFF16A34A.toInt(),
        emeraldSoft = 0x1A16A34A,
        segmentedTrack = 0x140F172A,
        segmentedSelected = 0xEBFFFFFF.toInt(),
    )

    fun resolve(ctx: Context): OpalCastPalette {
        val dark = when (ReceiverPrefs.getThemeMode(ctx)) {
            ReceiverPrefs.THEME_DARK -> true
            ReceiverPrefs.THEME_LIGHT -> false
            else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        return if (dark) Dark else Light
    }

    fun dp(ctx: Context, value: Int): Int =
        (value * ctx.resources.displayMetrics.density).roundToInt()

    fun roundedDrawable(
        ctx: Context,
        fillColor: Int,
        radiusDp: Int,
        strokeColor: Int = Color.TRANSPARENT,
        strokeDp: Float = 0f,
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = dp(ctx, radiusDp).toFloat()
        if (strokeDp > 0f && strokeColor != Color.TRANSPARENT) {
            setStroke(max(1, (strokeDp * ctx.resources.displayMetrics.density).roundToInt()), strokeColor)
        }
    }

    fun ambientCanvasBackground(ctx: Context, pal: OpalCastPalette): Drawable {
        val colors = if (pal.isDark) {
            intArrayOf(0xFF0C1018.toInt(), 0xFF141B2B.toInt(), 0xFF1A1E2E.toInt())
        } else {
            intArrayOf(0xFFEFF4FD.toInt(), 0xFFE4ECF9.toInt(), 0xFFEEEAF9.toInt())
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
    }

    private fun specularGlassDrawable(
        ctx: Context,
        pal: OpalCastPalette,
        radiusDp: Int,
        fillColors: IntArray,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1,
    ): Drawable {
        val radius = dp(ctx, radiusDp).toFloat()
        val rimColors = if (pal.isDark) {
            intArrayOf(0x5CFFFFFF, 0x1EFFFFFF, 0x26FFFFFF)
        } else {
            intArrayOf(0xFCFFFFFF.toInt(), 0x9CFFFFFF.toInt(), 0x5294A3B8)
        }
        val rim = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, rimColors).apply {
            cornerRadius = radius
            if (strokeColor != null) {
                setStroke(dp(ctx, strokeWidthDp).coerceAtLeast(1), strokeColor)
            }
        }
        val body = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, fillColors).apply {
            cornerRadius = (radius - dp(ctx, 1)).coerceAtLeast(0f)
        }
        val inset = dp(ctx, 1).coerceAtLeast(1)
        return LayerDrawable(arrayOf(rim, body)).apply {
            setLayerInset(1, inset, inset, inset, inset)
        }
    }

    /** Translucent frosted glass with specular rim sits on the home canvas, never on the video surface. */
    fun homeSurface(ctx: Context, pal: OpalCastPalette, interactive: Boolean = false): Drawable {
        val radiusDp = if (interactive) 18 else 20
        val fillColors = if (pal.isDark) {
            intArrayOf(0xCE242C3F.toInt(), 0xB8181E2D.toInt())
        } else {
            intArrayOf(0xEBFFFFFF.toInt(), 0xD2EEF4FC.toInt())
        }
        fun pane(outline: Int? = null, emphasized: Boolean = false): Drawable =
            specularGlassDrawable(ctx, pal, radiusDp, fillColors, outline, if (emphasized) 2 else 1)

        if (!interactive) return pane()
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), pane(pal.accent, true))
            addState(intArrayOf(android.R.attr.state_pressed), pane(pal.accentBorder, true))
            addState(intArrayOf(), pane())
        }
    }

    /** Floating bottom capsule dock or wide sidebar rail matching OpalDesk's OpalConsoleBottomBar. */
    fun floatingBarSurface(ctx: Context, pal: OpalCastPalette, radiusDp: Int = 26): Drawable {
        val fillColors = if (pal.isDark) {
            intArrayOf(0xEE1D2434.toInt(), 0xE6131824.toInt())
        } else {
            intArrayOf(0xF5FFFFFF.toInt(), 0xEBF4F7FC.toInt())
        }
        return specularGlassDrawable(ctx, pal, radiusDp, fillColors)
    }

    /** Apple Settings-style section title placed outside grouped glass cards. */
    fun buildSectionTitle(ctx: Context, pal: OpalCastPalette, title: String): TextView = TextView(ctx).apply {
        text = title
        setTextColor(pal.inkSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 2))
    }

    /** Frosted capsule status pill with leading dot, matching HostConsoleStatusPill. */
    fun buildStatusPill(
        ctx: Context,
        pal: OpalCastPalette,
        label: String,
        toneColor: Int,
        onClick: (() -> Unit)? = null,
    ): LinearLayout {
        val softBg = (toneColor and 0x00FFFFFF) or (if (pal.isDark) 0x28000000 else 0x1A000000)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 28)
            background = roundedDrawable(ctx, softBg, 99)
            setPadding(dp(ctx, 9), dp(ctx, 4), dp(ctx, 9), dp(ctx, 4))
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            addView(
                View(ctx).apply {
                    background = roundedDrawable(ctx, toneColor, 99)
                },
                LinearLayout.LayoutParams(dp(ctx, 6), dp(ctx, 6)).apply { marginEnd = dp(ctx, 6) },
            )
            addView(TextView(ctx).apply {
                text = label
                setTextColor(pal.inkPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
        }
    }

    /** Segmented pill track with elevated active thumb, replacing touching pill buttons. */
    fun <T> buildSegmentedTrack(
        ctx: Context,
        pal: OpalCastPalette,
        items: List<Pair<T, String>>,
        selectedValue: T,
        onSelect: (T) -> Unit,
    ): LinearLayout {
        val pad = dp(ctx, 3)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(ctx, pal.segmentedTrack, 14, pal.border, 0.7f)
            setPadding(pad, pad, pad, pad)
            items.forEachIndexed { idx, (value, label) ->
                val selected = value == selectedValue
                val itemView = TextView(ctx).apply {
                    text = label
                    setTextColor(if (selected) pal.inkPrimary else pal.inkSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    minHeight = dp(ctx, 32)
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(ctx, 8), dp(ctx, 5), dp(ctx, 8), dp(ctx, 5))
                    fun applyBg(focused: Boolean) {
                        background = when {
                            selected -> roundedDrawable(
                                ctx,
                                pal.segmentedSelected,
                                11,
                                if (focused) pal.accent else pal.border,
                                if (focused) 2f else 0.7f,
                            )
                            focused -> roundedDrawable(ctx, pal.chipBg, 11, pal.accent, 1.5f)
                            else -> null
                        }
                    }
                    applyBg(false)
                    if (selected) elevation = dp(ctx, 1).toFloat()
                    setOnFocusChangeListener { _, hasFocus -> applyBg(hasFocus) }
                    setOnClickListener { onSelect(value) }
                }
                addView(
                    itemView,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) marginStart = dp(ctx, 3)
                    },
                )
            }
        }
    }

    /** Crisp density-independent vector icon rendered via Canvas, matching OpalDesk's ConsoleNavIcon. */
    fun buildIconView(
        ctx: Context,
        icon: CastIcon,
        tintColor: Int,
        sizeDp: Int = 16,
    ): View {
        val px = dp(ctx, sizeDp)
        return object : View(ctx) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = tintColor
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                setMeasuredDimension(px, px)
            }
            override fun onDraw(canvas: Canvas) {
                val w = width.toFloat()
                val h = height.toFloat()
                paint.strokeWidth = (w * 0.095f).coerceAtLeast(2f)
                paint.style = Paint.Style.STROKE
                when (icon) {
                    CastIcon.DISCOVER -> {
                        val gap = w * 0.12f
                        val cell = (w - w * 0.16f - gap) / 2f
                        val r = w * 0.10f
                        val o = w * 0.08f
                        canvas.drawRoundRect(o, o, o + cell, o + cell, r, r, paint)
                        canvas.drawRoundRect(o + cell + gap, o, o + cell * 2 + gap, o + cell, r, r, paint)
                        canvas.drawRoundRect(o, o + cell + gap, o + cell, o + cell * 2 + gap, r, r, paint)
                        canvas.drawRoundRect(o + cell + gap, o + cell + gap, o + cell * 2 + gap, o + cell * 2 + gap, r, r, paint)
                    }
                    CastIcon.SETTINGS -> {
                        val ys = floatArrayOf(h * 0.25f, h * 0.50f, h * 0.75f)
                        val txs = floatArrayOf(w * 0.35f, w * 0.68f, w * 0.42f)
                        val r = w * 0.10f
                        for (i in 0..2) {
                            canvas.drawLine(w * 0.10f, ys[i], txs[i] - r, ys[i], paint)
                            canvas.drawLine(txs[i] + r, ys[i], w * 0.90f, ys[i], paint)
                            canvas.drawCircle(txs[i], ys[i], r, paint)
                        }
                    }
                    CastIcon.REFRESH -> {
                        val inset = w * 0.16f
                        val rect = RectF(inset, inset, w - inset, h - inset)
                        canvas.drawArc(rect, -55f, 285f, false, paint)
                        val ax = w * 0.72f
                        val ay = h * 0.20f
                        canvas.drawLine(ax, ay - h * 0.08f, ax + w * 0.12f, ay + h * 0.06f, paint)
                        canvas.drawLine(ax + w * 0.12f, ay + h * 0.06f, ax - w * 0.08f, ay + h * 0.10f, paint)
                    }
                    CastIcon.QR_SCAN -> {
                        val o = w * 0.14f
                        val c = w * 0.22f
                        canvas.drawLine(o, o + c, o, o, paint); canvas.drawLine(o, o, o + c, o, paint)
                        canvas.drawLine(w - o - c, o, w - o, o, paint); canvas.drawLine(w - o, o, w - o, o + c, paint)
                        canvas.drawLine(o, h - o - c, o, h - o, paint); canvas.drawLine(o, h - o, o + c, h - o, paint)
                        canvas.drawLine(w - o - c, h - o, w - o, h - o, paint); canvas.drawLine(w - o, h - o - c, w - o, h - o, paint)
                        canvas.drawLine(w * 0.24f, h * 0.50f, w * 0.76f, h * 0.50f, paint)
                    }
                    CastIcon.COPY -> {
                        val r = w * 0.10f
                        canvas.drawRoundRect(w * 0.32f, h * 0.16f, w * 0.84f, h * 0.68f, r, r, paint)
                        canvas.drawRoundRect(w * 0.16f, h * 0.32f, w * 0.68f, h * 0.84f, r, r, paint)
                    }
                    CastIcon.BACK -> {
                        canvas.drawLine(w * 0.65f, h * 0.22f, w * 0.32f, h * 0.50f, paint)
                        canvas.drawLine(w * 0.32f, h * 0.50f, w * 0.65f, h * 0.78f, paint)
                    }
                }
            }
        }
    }

    /** Compact rounded icon button for refresh, QR scan, copy, and back actions. */
    fun buildIconButton(
        ctx: Context,
        pal: OpalCastPalette,
        icon: CastIcon,
        contentDesc: String,
        bgColor: Int = pal.chipBg,
        tintColor: Int = pal.inkPrimary,
        borderColor: Int = pal.border,
        sizeDp: Int = 36,
        iconDp: Int = 16,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(ctx).apply {
        val sz = dp(ctx, sizeDp)
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        contentDescription = contentDesc
        isClickable = true
        isFocusable = true
        minimumWidth = sz
        minimumHeight = sz
        background = roundedDrawable(ctx, bgColor, 12, borderColor, if (borderColor != Color.TRANSPARENT) 1f else 0f)
        setOnFocusChangeListener { _, hasFocus ->
            background = roundedDrawable(
                ctx,
                bgColor,
                12,
                if (hasFocus) pal.accent else borderColor,
                if (hasFocus) 2f else if (borderColor != Color.TRANSPARENT) 1f else 0f,
            )
        }
        addView(buildIconView(ctx, icon, tintColor, iconDp))
        setOnClickListener { onClick() }
    }

    fun buildBadge(
        ctx: Context,
        text: String,
        bgColor: Int,
        textColor: Int,
        borderColor: Int = Color.TRANSPARENT,
    ): TextView = TextView(ctx).apply {
        this.text = text
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        background = roundedDrawable(ctx, bgColor, 99, borderColor, if (borderColor != Color.TRANSPARENT) 0.8f else 0f)
        setPadding(dp(ctx, 7), dp(ctx, 2), dp(ctx, 7), dp(ctx, 2))
    }

    fun buildPillButton(
        ctx: Context,
        label: String,
        bgColor: Int,
        textColor: Int,
        borderColor: Int = Color.TRANSPARENT,
        bold: Boolean = true,
        onClick: () -> Unit,
    ): TextView = TextView(ctx).apply {
        text = label
        val palette = resolve(ctx)
        setTextColor(textColor)
        minHeight = dp(ctx, 38)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        // Native focus traversal works with keyboards and DPAD controllers.
        setOnFocusChangeListener { _, hasFocus ->
            background = roundedDrawable(ctx, bgColor, 14, if (hasFocus) palette.accent else borderColor, if (hasFocus) 2f else if (borderColor != Color.TRANSPARENT) 1f else 0f)
        }
        background = roundedDrawable(ctx, bgColor, 14, borderColor, if (borderColor != Color.TRANSPARENT) 1f else 0f)
        setPadding(dp(ctx, 12), dp(ctx, 7), dp(ctx, 12), dp(ctx, 7))
        setOnClickListener { onClick() }
    }
}
