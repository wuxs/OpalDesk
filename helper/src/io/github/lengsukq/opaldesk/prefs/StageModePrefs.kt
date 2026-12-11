package io.github.lengsukq.opaldesk.prefs

import android.content.Context
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

enum class StageBarVisibility { FOLLOW, SHOW, HIDE, AUTO_HIDE }

data class StageModeConfig(val top: StageBarVisibility = StageBarVisibility.FOLLOW,
    val dock: StageBarVisibility = StageBarVisibility.AUTO_HIDE, val autoHideRail: Boolean = false) {
    fun topVisible(active: Boolean, normal: Boolean) = if (!active || top == StageBarVisibility.FOLLOW) normal else top != StageBarVisibility.HIDE
    // In Stage mode the Dock is the persistent navigation route. Legacy HIDE/FOLLOW
    // preferences are interpreted as auto-hide, never as the temporary quick pill.
    fun dockVisible(active: Boolean, normal: Boolean) = active || normal
    fun dockAutoHide(active: Boolean, normal: Boolean) = if (active) dock != StageBarVisibility.SHOW else normal
    fun dockOrbMode(active: Boolean, normal: Boolean) = !active && normal
}

/** Stage settings belong to the active workspace slot. */
object StageModePrefs {

    fun current(ctx: Context): StageModeConfig {
        ProfileConfigStore.hydrate(ctx)
        return ProfileConfigStore.workingConfig.stageWorkspace?.config ?: StageModeConfig()
    }

    fun observe(ctx: Context): kotlinx.coroutines.flow.Flow<StageModeConfig> {
        ProfileConfigStore.hydrate(ctx)
        return ProfileConfigStore.stateFlow.map { it.workingConfig.stageWorkspace?.config ?: StageModeConfig() }.distinctUntilChanged()
    }

    fun update(ctx: Context, transform: (StageModeConfig) -> StageModeConfig) {
        ProfileConfigStore.hydrate(ctx)
        ProfileConfigStore.updateWorkingConfig {
            val stage = it.stageWorkspace ?: SavedStageWorkspace()
            it.copy(stageWorkspace = stage.copy(config = transform(stage.config)))
        }
    }
}
