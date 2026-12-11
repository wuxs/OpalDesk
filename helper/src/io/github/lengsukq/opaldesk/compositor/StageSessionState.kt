package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Session-local state of Stage Manager, independent from desktop content. */
@Stable
internal class StageSessionState {
    var groups by mutableStateOf<StageTaskGroups?>(null)
    var slotRestore by mutableStateOf<io.github.lengsukq.opaldesk.prefs.SavedStageWorkspace?>(null)
    var failedSlotRevision by mutableStateOf<Long?>(null)
    var failedRestoreGroup by mutableStateOf<Int?>(null)
    var slotRevision by mutableStateOf<Long?>(null)
    var workArea by mutableStateOf<io.github.lengsukq.opaldesk.protocol.WindowRect?>(null)
    var busy by mutableStateOf(false)
    var addAppPicker by mutableStateOf(false)
    var newGroupPicker by mutableStateOf(false)
    fun pickerTargetGroupId(): Int? = groups?.let {
        if (newGroupPicker) StageTaskGroups.NEW_GROUP_TARGET else it.activeId
    }
    var pickerSplitAssist by mutableStateOf<StageSplitAssist?>(null)
    var moveRequest by mutableStateOf<Pair<Int, Int>?>(null)
    var switchRequest by mutableStateOf<StageGroupSwitchRequest?>(null)
    var catalogDrop by mutableStateOf<StageCatalogDrop?>(null)
    var catalogLaunch by mutableStateOf<StageCatalogDrop?>(null)
    var catalogReturnGroup by mutableStateOf<Int?>(null)
    var catalogDragging by mutableStateOf(false)
    var appDropRequest by mutableStateOf<Pair<String, Int>?>(null)
    var hoverId by mutableStateOf<Int?>(null)
    var railRevealed by mutableStateOf(false)
    var railBounds by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    var mergeRequest by mutableStateOf<Int?>(null)
    var menuGroupId by mutableStateOf<Int?>(null)
    var joinNextAppKey by mutableStateOf<String?>(null)
    var ghosts by mutableStateOf<List<StageWindowGhost>>(emptyList())
    val layoutStamps = mutableMapOf<Int, StageLayoutStamp>()
    val savedLayouts = mutableMapOf<Int, StageSavedLayout>()
    val layoutFailures = mutableMapOf<Int, StageLayoutStamp>()
    var snapRequest by mutableStateOf<StageSnapRequest?>(null)
    var tilingRequest by mutableStateOf<io.github.lengsukq.opaldesk.protocol.WindowTilingLayout?>(null)
    var frameRequest by mutableStateOf<StageLinkedFrameRequest?>(null)
    var linkedPreview by mutableStateOf<Map<Int, io.github.lengsukq.opaldesk.protocol.WindowRect>>(emptyMap())
    var linkedUndo by mutableStateOf<StageLinkedFrameRequest?>(null)
    var splitAssist by mutableStateOf<StageSplitAssist?>(null)
    var splitSelection by mutableStateOf<StageSplitSelection?>(null)
    var pendingSplit by mutableStateOf<StageSplitSelection?>(null)
    val managedWindows = mutableSetOf<Int>()
    val dropTargets = mutableMapOf<Int, androidx.compose.ui.geometry.Rect>()

    fun clearTransientRequests() {
        addAppPicker = false
        newGroupPicker = false
        pickerSplitAssist = null
        moveRequest = null
        switchRequest = null
        appDropRequest = null
        failedRestoreGroup = null
        catalogDrop = null
        catalogLaunch = null
        catalogReturnGroup = null
        catalogDragging = false
        mergeRequest = null
        snapRequest = null
        tilingRequest = null
        frameRequest = null
        linkedPreview = emptyMap()
        linkedUndo = null
        splitAssist = null
        splitSelection = null
        pendingSplit = null
        joinNextAppKey = null
        hoverId = null
        menuGroupId = null
        railRevealed = false
        railBounds = null
        dropTargets.clear()
    }
}
