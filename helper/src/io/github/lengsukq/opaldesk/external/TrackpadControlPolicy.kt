package io.github.lengsukq.opaldesk.external

import android.content.Context

internal enum class TrackpadMode { TOUCHPAD, AIR }
internal enum class PrimaryOwner(val bit: Int) { SURFACE(1), BUTTON(2), LOCK(4), PHYSICAL_MOUSE(8) }

/** Emit only aggregate transitions; releasing one owner must not release another. */
internal class TrackpadButtonOwners {
    private var mask = 0
    val pressed get() = mask != 0
    fun holds(owner: PrimaryOwner) = mask and owner.bit != 0
    fun set(owner: PrimaryOwner, down: Boolean): Boolean? {
        val before = pressed
        mask = if (down) mask or owner.bit else mask and owner.bit.inv()
        return if (before == pressed) null else pressed
    }
    fun clear(): Boolean {
        val wasPressed = pressed
        mask = 0
        return wasPressed
    }
}

internal data class TrackpadControlPreferences(
    val edgeWheel: Boolean = false,
    val holdDrag: Boolean = false,
    val touchSwipe: Boolean = false,
    val trackpadRightClick: Boolean = false,
    val airRightClick: Boolean = true,
    val haptic: Boolean = false,
    val airHaptic: Boolean = true,
)

/** Reuse the previous preference keys; no migration or reset of existing choices. */
internal class TrackpadControlPreferenceStore(context: Context) {
    private val prefs = context.getSharedPreferences("opal_trackpad_gestures", Context.MODE_PRIVATE)
    fun read() = TrackpadControlPreferences(
        edgeWheel = prefs.getBoolean("edge_scroll", false),
        holdDrag = prefs.getBoolean("long_press_drag", false),
        touchSwipe = prefs.getBoolean("touch_swipe", false),
        trackpadRightClick = prefs.getBoolean("trackpad_right_click", false),
        airRightClick = prefs.getBoolean("air_right_click", true),
        haptic = prefs.getBoolean("haptic", false),
        airHaptic = prefs.getBoolean("air_haptic", true),
    )
    fun write(value: TrackpadControlPreferences) {
        prefs.edit().putBoolean("edge_scroll", value.edgeWheel)
            .putBoolean("long_press_drag", value.holdDrag)
            .putBoolean("touch_swipe", value.touchSwipe)
            .putBoolean("trackpad_right_click", value.trackpadRightClick)
            .putBoolean("air_right_click", value.airRightClick)
            .putBoolean("haptic", value.haptic)
            .putBoolean("air_haptic", value.airHaptic).apply()
    }
}
