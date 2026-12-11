package io.github.lengsukq.opaldesk.prefs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Separate physical mouse settings. */
data class MousePointerConfig(
    val precision: Boolean = false,
    val nativeSpeed: Float = AppPrefs.DEFAULT_TRACKPAD_SENSITIVITY,
    val gain: Float = 1f,
    val acceleration: Boolean = false,
) {
    fun normalized() = copy(
        nativeSpeed = nativeSpeed.takeIf { it.isFinite() }?.coerceIn(.5f, 3f) ?: AppPrefs.DEFAULT_TRACKPAD_SENSITIVITY,
        gain = gain.takeIf { it.isFinite() }?.coerceIn(.1f, 5f) ?: 1f,
    )
}

object MousePointerPrefs {
    private const val KEY_PRECISION = "mouse_precision"
    private const val KEY_NATIVE = "mouse_native_speed"
    private const val KEY_GAIN = "mouse_precision_gain"
    private const val KEY_ACCELERATION = "mouse_precision_acceleration"
    private val state = MutableStateFlow(MousePointerConfig())
    val config = state.asStateFlow()

    internal fun hydrate(p: android.content.SharedPreferences) {
        state.value = MousePointerConfig(
            p.getBoolean(KEY_PRECISION, false),
            p.getFloat(KEY_NATIVE, AppPrefs.DEFAULT_TRACKPAD_SENSITIVITY),
            p.getFloat(KEY_GAIN, 1f),
            p.getBoolean(KEY_ACCELERATION, false),
        ).normalized()
    }

    fun update(ctx: Context, transform: (MousePointerConfig) -> MousePointerConfig) {
        AppPrefs.hydrateFlows(ctx)
        val next = transform(state.value).normalized()
        if (next == state.value) return
        state.value = next
        AppPrefs.sharedPrefs(ctx)?.edit()?.putBoolean(KEY_PRECISION, next.precision)
            ?.putFloat(KEY_NATIVE, next.nativeSpeed)?.putFloat(KEY_GAIN, next.gain)
            ?.putBoolean(KEY_ACCELERATION, next.acceleration)?.apply()
    }
}
