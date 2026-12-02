package io.github.lengsukq.opaldesk.prefs

import android.content.Context
import android.content.SharedPreferences
import io.github.lengsukq.opaldesk.external.ArrangedDisplay
import io.github.lengsukq.opaldesk.external.DisplayArrangementPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persistence for the local physical-display arrangement ("显示器排列").
 *
 * Stores only the user's relative layout (per-display id + position); physical sizes are refreshed
 * from the live [android.hardware.display.DisplayManager] on every reconciliation, so a resolution
 * change never invalidates the saved arrangement.
 */
internal object DisplayArrangementPrefs {
    private const val KEY_DISPLAY_ARRANGEMENT = "display_arrangement_v1"

    private val _arrangementFlow = MutableStateFlow<List<ArrangedDisplay>>(emptyList())
    val arrangementFlow: StateFlow<List<ArrangedDisplay>> = _arrangementFlow.asStateFlow()

    fun hydrate(p: SharedPreferences) {
        _arrangementFlow.value = DisplayArrangementPolicy.parse(p.getString(KEY_DISPLAY_ARRANGEMENT, null))
    }

    fun getArrangement(ctx: Context?): List<ArrangedDisplay> {
        AppPrefs.hydrateFlows(ctx)
        return _arrangementFlow.value
    }

    /** Empty [displays] clears the stored layout, so the default left-to-right arrangement applies. */
    fun setArrangement(ctx: Context?, displays: List<ArrangedDisplay>) {
        val clean = DisplayArrangementPolicy.sanitize(displays)
        _arrangementFlow.value = clean
        val editor = AppPrefs.sharedPrefs(ctx)?.edit() ?: return
        if (clean.isEmpty()) {
            editor.remove(KEY_DISPLAY_ARRANGEMENT)
        } else {
            editor.putString(KEY_DISPLAY_ARRANGEMENT, DisplayArrangementPolicy.serialize(clean))
        }
        editor.apply()
    }
}
