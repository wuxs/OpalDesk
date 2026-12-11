package io.github.lengsukq.opaldesk.compositor

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import io.github.lengsukq.opaldesk.ui.LocalSpotlightDrag
import io.github.lengsukq.opaldesk.ui.SpotlightDragController
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.DockPosition
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorGeometry
import io.github.lengsukq.opaldesk.settings.DexSettingsCategory
import io.github.lengsukq.opaldesk.settings.DexSettingsOverlay
import io.github.lengsukq.opaldesk.ui.ConsoleSectionKeys
import io.github.lengsukq.opaldesk.ui.DesktopMotion
import io.github.lengsukq.opaldesk.ui.OpalFaqModal
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.PairingConsentModal
import io.github.lengsukq.opaldesk.widgets.DesktopWidgetStore
import io.github.lengsukq.opaldesk.widgets.DesktopWidgetStoreModal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Retain the live composition only until its exit ends. A rapid re-open reverses
// from the current opacity; the shared launcher keeps its single original entrance.
@Composable
internal fun KeepPanelForExit(visible: Boolean, content: @Composable (() -> Float) -> Unit) {
    var retained by remember { mutableStateOf(false) }
    if (!visible && !retained) return
    val motion = remember { WorkspacePanelExitMotion() }
    SideEffect { if (visible) retained = true }
    LaunchedEffect(visible) {
        motion.settle(visible)
        if (!visible) retained = false
    }
    content { motion.opacity }
}

internal class WorkspacePanelExitMotion {
    private val alpha = Animatable(1f)
    val opacity: Float get() = alpha.value

    suspend fun settle(visible: Boolean) {
        val target = if (visible) 1f else 0f
        if (alpha.value != target) alpha.animateTo(target, tween(DesktopMotion.EXIT, easing = DesktopMotion.Ease))
    }
}

// Record only this panel's display list (never a bitmap or the desktop). On
// retirement don't place, hit-test or focus its children; replay the last layer.
@Composable
internal fun PanelExitLayer(
    visible: Boolean,
    opacity: () -> Float,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val layer = rememberGraphicsLayer()
    val focusManager = LocalFocusManager.current
    var ownsFocus by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (!visible && ownsFocus) focusManager.clearFocus(force = true)
    }
    Layout(
        content = { Box { content() } },
        modifier = modifier
            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
            .onFocusChanged { ownsFocus = it.hasFocus }
            .focusGroup()
            .drawWithContent {
                if (visible) layer.record { this@drawWithContent.drawContent() }
                layer.alpha = opacity()
                drawLayer(layer)
            },
    ) { children, constraints ->
        if (visible) {
            val panel = children.single().measure(constraints)
            layout(panel.width, panel.height) { panel.place(0, 0) }
        } else {
            layout(constraints.constrainWidth(layer.size.width), constraints.constrainHeight(layer.size.height)) {}
        }
    }
}

@Composable
internal fun BoxScope.WorkspaceOverlayHost(
    ui: WorkspaceUiState,
    trayInfo: SystemTrayInfo,
    canvasW: Int,
    canvasH: Int,
    maxHeight: Dp,
    isCompactWidth: Boolean,
    densityVal: Float,
    effectiveDockInsetDp: Float,
    topBarVisible: Boolean = false,
    effectiveTopBarDp: Float = CompositorGeometry.TOP_BAR_DP,
    effectiveTopWorkInsetDp: Float = CompositorGeometry.TOP_BAR_DP,
    displaySummary: String,
    actualRefreshHz: Int,
    maxSupportedRefreshHz: Int,
    currentTargetKey: String,
    isExternalMonitor: Boolean,
    hasFullscreenWindow: Boolean,
    canControlPhoneTrackpad: Boolean,
    virtualCursorPx: Offset?,
    onPickCustomWallpaper: () -> Unit,
    onOpenConsole: () -> Unit,
    onOpenConsoleSection: ((tabIndex: Int, sectionKey: String) -> Unit)? = null,
    onExitDesktop: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberDesktopCommandScope()
    val status by BridgeClient.statusFlow.collectAsState()
    val scene by BridgeClient.sceneFlow.collectAsState()
    val desktopPkgs by AppPrefs.desktopShortcutsFlow.collectAsState()
    val dockPinnedPkgs by AppPrefs.dockPinnedFlow.collectAsState()
    val normalDockVisible by AppPrefs.dockVisibleFlow.collectAsState()
    val stagePrefs by remember(ctx) { io.github.lengsukq.opaldesk.prefs.StageModePrefs.observe(ctx) }.collectAsState(initial = io.github.lengsukq.opaldesk.prefs.StageModePrefs.current(ctx))
    val dockVisible = stagePrefs.dockVisible(ui.stageRequested, normalDockVisible)
    val dockScale by AppPrefs.dockScaleFlow.collectAsState()
    val storedDockCustom by remember(ctx) { io.github.lengsukq.opaldesk.prefs.DockCustomizationStore.observe(ctx) }.collectAsState()
    val dockCustom = storedDockCustom.copy(orbMode = stagePrefs.dockOrbMode(ui.stageRequested, storedDockCustom.orbMode))
    val effectiveDockPos = io.github.lengsukq.opaldesk.prefs.DockCustomizationStore.resolveEffectivePosition(
        position = dockCustom.position,
        orbMode = dockCustom.orbMode,
        topBarVisible = topBarVisible,
    )
    val dockEdgeInsets = DockAppearancePolicy.computeEdgeInsetsDp(
        visible = dockVisible,
        scale = dockScale,
        isCompactWidth = isCompactWidth,
        sizePreset = dockCustom.sizePreset,
        floatingStyle = dockCustom.floatingStyle,
        autoHide = stagePrefs.dockAutoHide(ui.stageRequested, dockCustom.autoHide),
        orbMode = dockCustom.orbMode,
        position = effectiveDockPos,
    )

    // Transparent outside-click dismiss scrim above live app windows & desktop widgets
    // (below Dock at 10_010f / Top Bar at 10_012f and popovers at 10_020f+) so tapping/clicking
    // anywhere outside floating popovers closes them cleanly for both touch and mouse.
    val showPopoverOutsideScrim = DockAppearancePolicy.shouldShowPopoverOutsideDismissScrim(
        showAppDrawer = ui.showAppDrawer,
        showControlCenter = ui.showControlCenter,
        showNotificationCenter = ui.showNotificationCenter,
        hasFullscreenWindow = hasFullscreenWindow,
        showDpiPopover = ui.showDpiPopover,
        showImePopover = ui.showImePopover,
        showShortcutsPopover = ui.showShortcutsPopover,
        showWorkstationMenu = ui.showWorkstationMenu,
        showTilingPopover = ui.showTilingPopover,
        hasContextMenu = ui.contextMenuTarget != null ||
            ui.guideIconMenuPos != null ||
            ui.wallpaperMenuPos != null,
    )
    if (showPopoverOutsideScrim) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10_009f)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        // A catalog cancellation must not discard the split transaction.
                        if (ui.showAppDrawer && ui.stageRequested) ui.showAppDrawer = false
                        else ui.dismissAllPopovers()
                    }
                },
        )
    }

    // Top Menu Bar Popovers: Workstation Brand Menu + Window Tiling Presets
    WorkspaceTopBarPopoversHost(
        ui = ui,
        scene = scene,
        hasFullscreenWindow = hasFullscreenWindow,
        effectiveTopBarDp = effectiveTopBarDp,
        effectiveDockInsetDp = effectiveDockInsetDp,
        effectiveTopWorkInsetDp = effectiveTopWorkInsetDp,
        canvasW = canvasW,
        canvasH = canvasH,
        densityVal = densityVal,
        onOpenConsole = onOpenConsole,
        dockPosition = effectiveDockPos,
        dockInsets = dockEdgeInsets,
        dockPopoverReserveDp = DockAppearancePolicy.computeMetrics(
            DockAppearancePolicy.effectiveScale(dockScale, dockCustom.sizePreset),
            isCompactWidth,
        ).estimatedTotalHeightDp + 8f,
    )

    val catalogDrag = remember { SpotlightDragController() }
    if (ui.showFileShelf && !hasFullscreenWindow) {
        val groupIds = if (ui.stageRequested) ui.stage.groups?.active?.windows?.toSet().orEmpty() else null
        io.github.lengsukq.opaldesk.fileshelf.FileShelfOverlay(
            windows = scene.visibleWindows.filter { groupIds == null || it.windowId in groupIds },
            onDismiss = { ui.showFileShelf = false },
            panelModifier = Modifier.padding(
                start = (dockEdgeInsets.left + 10f).dp,
                end = (dockEdgeInsets.right + 10f).dp,
                bottom = (dockEdgeInsets.bottom + 10f).dp,
                top = (effectiveTopBarDp + dockEdgeInsets.top + 10f).dp,
            ),
        )
    }
    val stageDragEnabled = ui.showAppDrawer && StageOverlayPolicy.from(ui, status.connected, hasFullscreenWindow).catalogDrag
    var catalogOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { catalogOrigin = it.positionInRoot() })
    fun targetAt(point: Offset): StageCatalogTarget? {
        if (!ui.showAppDrawer) return null
        val group = ui.stage.groups ?: return null
        if (!StageOverlayPolicy.from(ui, BridgeClient.statusFlow.value.connected, hasFullscreenWindow).catalogDrag) return null
        fun rootRect(frame: io.github.lengsukq.opaldesk.protocol.WindowRect) =
            androidx.compose.ui.geometry.Rect(frame.left + catalogOrigin.x, frame.top + catalogOrigin.y,
                frame.right + catalogOrigin.x, frame.bottom + catalogOrigin.y)
        val area = ui.stage.workArea?.let(::rootRect)
        val assist = ui.stage.pickerSplitAssist ?: ui.stage.splitAssist
        val frames = BridgeClient.sceneFlow.value.visibleWindows.filter { it.windowId in group.active.windows && !it.isFullscreen }.associate { it.windowId to it.frame }
        val vacancies = assist?.takeIf { snapshot -> ui.stage.workArea?.let { StageVacancyPolicy.matches(snapshot, group.activeId, it, frames) } == true }
            ?.vacancies.orEmpty().map { it to rootRect(it) }
        return StageCatalogDropPolicy.resolve(point, area, ui.stage.dropTargets.toMap(), group, vacancies)
    }
    SideEffect {
        catalogDrag.onDrop = { item ->
            val target = targetAt(item.position)
            if (target != null && (item.position - item.start).getDistance() >= 12f * densityVal &&
                ui.allApps.any { it.appKey == item.appKey }) {
                val assist = ui.stage.pickerSplitAssist ?: ui.stage.splitAssist
                ui.showAppDrawer = false
                if (target.vacancy != null && assist != null) ui.stage.splitAssist = assist
                if (target.vacancy == null || !WorkspaceWindowActions.selectSplitCompanion(ui, item.appKey, scene, target.vacancy)) {
                    ui.stage.catalogDrop = StageCatalogDrop(item.appKey, target.groupId, target.vacancy)
                }
            }
        }
    }
    LaunchedEffect(stageDragEnabled) {
        if (!stageDragEnabled) catalogDrag.cancel()
    }
    val catalogActive by remember(catalogDrag) { derivedStateOf { catalogDrag.item != null } }
    LaunchedEffect(catalogActive) {
        ui.stage.catalogDragging = catalogActive
        if (catalogActive) ui.stage.menuGroupId = null
        else ui.stage.hoverId = null
    }
    DisposableEffect(catalogDrag) {
        onDispose { catalogDrag.cancel(); catalogDrag.onDrop = {}; ui.stage.catalogDragging = false; ui.stage.hoverId = null }
    }
    StageCatalogDragFeedback(catalogDrag, catalogOrigin, ui, ::targetAt)

    // Floating Rounded Glass App Launcher Popover above Dock or below Top Menu Bar
    KeepPanelForExit(ui.showAppDrawer) { exitOpacity ->
        val drawerBottomPadDp = if (dockVisible && dockEdgeInsets.bottom > 0f) dockEdgeInsets.bottom + 8f else 16f
        val stageRailOpen = StageOverlayPolicy.from(ui, status.connected, hasFullscreenWindow).visible
        val topRail = StageWorkspaceLayout.usesTopRail(canvasW, canvasH)
        val railWidthDp = StageWorkspaceLayout.railWidthDp(canvasW, densityVal, isCompactWidth, dockEdgeInsets.left, dockEdgeInsets.right)
        val drawerTopPadDp = effectiveTopBarDp + (if (dockVisible && dockEdgeInsets.top > 0f) dockEdgeInsets.top + 8f else 10f) +
            (if (stageRailOpen && topRail) StageWorkspaceLayout.TOP_RAIL_HEIGHT_DP else 0f)
        val drawerStartPadDp = (if (dockVisible && dockEdgeInsets.left > 0f) dockEdgeInsets.left + 10f else 12f) +
            (if (stageRailOpen && !topRail) railWidthDp else 0f)
        val drawerEndPadDp = if (dockVisible && dockEdgeInsets.right > 0f) dockEdgeInsets.right + 10f else 12f
        val drawerAlignment = when {
            topBarVisible && (!dockVisible || dockCustom.orbMode) -> Alignment.TopStart
            !dockVisible || dockCustom.orbMode -> Alignment.BottomCenter
            effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.TOP -> Alignment.TopCenter
            effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.LEFT -> Alignment.CenterStart
            effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.RIGHT -> Alignment.CenterEnd
            else -> Alignment.BottomCenter
        }
        val drawerMaxH = (maxHeight - (drawerTopPadDp + drawerBottomPadDp + 16f).dp)
            .coerceIn(1.dp, 480.dp)
        PanelExitLayer(
            visible = ui.showAppDrawer,
            opacity = exitOpacity,
            modifier = Modifier.align(drawerAlignment).zIndex(10_020f)
                .padding(start = drawerStartPadDp.dp, end = drawerEndPadDp.dp, top = drawerTopPadDp.dp, bottom = drawerBottomPadDp.dp),
        ) {
            CompositionLocalProvider(LocalSpotlightDrag provides catalogDrag.takeIf { stageDragEnabled }) {
                DexAppDrawerPopover(
                    apps = ui.allApps,
                    desktopPkgs = if (ui.stageRequested) emptyList() else desktopPkgs,
                    dockPinnedPkgs = dockPinnedPkgs,
                    maxHeight = drawerMaxH,
                    stageAddMode = ui.stageRequested && ui.stage.addAppPicker,
                    stageNewGroupMode = ui.stageRequested && ui.stage.newGroupPicker,
                    stageDragEnabled = stageDragEnabled,
                    onLaunch = { entry ->
                        if (!ui.showAppDrawer) return@DexAppDrawerPopover
                        val stageGroup = ui.stage.pickerTargetGroupId()?.takeIf { ui.stageRequested }
                        val assist = ui.stage.pickerSplitAssist ?: ui.stage.splitAssist
                        if (ui.stageRequested) {
                            if (stageGroup == null || !StageOverlayPolicy.from(ui, status.connected, hasFullscreenWindow).catalogDrag) return@DexAppDrawerPopover
                            ui.showAppDrawer = false
                            if (stageGroup != StageTaskGroups.NEW_GROUP_TARGET && assist != null && assist.groupId == stageGroup) {
                                ui.stage.splitAssist = assist
                                if (WorkspaceWindowActions.selectSplitCompanion(ui, entry.appKey, scene)) return@DexAppDrawerPopover
                            }
                            ui.stage.catalogDrop = StageCatalogDrop(entry.appKey, stageGroup)
                        } else {
                            ui.showAppDrawer = false
                            AppPrefs.recordAppLaunch(ctx, entry.appKey)
                            scope.launch(Dispatchers.IO) {
                                BridgeClient.openWindow(
                                    pkg = entry.pkg,
                                    activityClass = entry.activityClass,
                                    userId = entry.userId,
                                    instanceKey = entry.instanceKey,
                                    intentAction = entry.intentAction,
                                    intentDataUri = entry.intentDataUri,
                                    customTitle = if (entry.isShortcutInstance) entry.label else "",
                                )
                            }
                        }
                    },
                    onContextApp = { entry, rootPos ->
                        if (!ui.showAppDrawer) return@DexAppDrawerPopover
                        val running = scene.windows.firstOrNull { it.appKey == entry.appKey }
                        ui.contextMenuTarget = Triple(entry.appKey, running, rootPos)
                    },
                    modifier = Modifier.graphicsLayer { alpha = if (catalogDrag.item != null) 0f else 1f },
                )
            }
        }
    }

    // Notification Center & Heads-Up Banner (anchors to Top Bar or active Dock edge)
    WorkspaceNotificationsHost(
        ui = ui,
        maxHeight = maxHeight,
        canvasW = canvasW,
        densityVal = densityVal,
        isCompactWidth = isCompactWidth,
        dockVisible = dockVisible,
        dockCustom = dockCustom,
        effectiveDockPos = effectiveDockPos,
        dockEdgeInsets = dockEdgeInsets,
        topBarVisible = topBarVisible,
        effectiveTopBarDp = effectiveTopBarDp,
        hasFullscreenWindow = hasFullscreenWindow,
    )

    // Unified 4-Tab Liquid Glass Control Center Popover (anchors cleanly to Top Bar, Fullscreen Bar, or Dock)
    val ccBottomPadDp = if (dockVisible && dockEdgeInsets.bottom > 0f) dockEdgeInsets.bottom + 10f else 16f
    val ccTopPadDp = effectiveTopBarDp + (if (dockVisible && dockEdgeInsets.top > 0f) dockEdgeInsets.top + 10f else 12f)
    val ccStartPadDp = if (dockVisible && dockEdgeInsets.left > 0f) dockEdgeInsets.left + 10f else 12f
    val ccEndPadDp = if (dockVisible && dockEdgeInsets.right > 0f) dockEdgeInsets.right + 10f else 12f
    val canvasWidthDp = if (densityVal > 0f) canvasW / densityVal else 0f
    val ccHorizontalShiftDp = when {
        isCompactWidth || !dockVisible || dockEdgeInsets.bottom <= 0f -> 0f
        canvasWidthDp >= 900f -> -124f
        else -> -72f
    }
    val ccFromTopBar = !hasFullscreenWindow && ui.controlCenterAnchor == PopoverAnchorSource.TOP_BAR
    val ccOpenFromTop = hasFullscreenWindow ||
        ccFromTopBar ||
        (dockVisible && !dockCustom.orbMode && effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.TOP)
    val ccAnchorModifier = when {
        hasFullscreenWindow -> Modifier
            .align(Alignment.TopCenter)
            .padding(top = 48.dp, start = 12.dp, end = 12.dp)
            .zIndex(10_020f)
        ccFromTopBar -> Modifier
            .align(Alignment.TopEnd)
            .padding(
                top = (if (topBarVisible) effectiveTopBarDp + 6f else 12f).dp,
                start = 12.dp,
                end = 10.dp,
                bottom = 12.dp,
            )
            .zIndex(10_020f)
        dockVisible && !dockCustom.orbMode && effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.TOP -> Modifier
            .align(Alignment.TopCenter)
            .padding(top = ccTopPadDp.dp, start = 12.dp, end = 12.dp)
            .zIndex(10_020f)
        dockVisible && !dockCustom.orbMode && effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.LEFT -> Modifier
            .align(Alignment.CenterStart)
            .padding(start = ccStartPadDp.dp, end = 12.dp, top = (effectiveTopBarDp + 8f).dp, bottom = 16.dp)
            .zIndex(10_020f)
        dockVisible && !dockCustom.orbMode && effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.RIGHT -> Modifier
            .align(Alignment.CenterEnd)
            .padding(start = 12.dp, end = ccEndPadDp.dp, top = (effectiveTopBarDp + 8f).dp, bottom = 16.dp)
            .zIndex(10_020f)
        else -> Modifier
            .align(Alignment.BottomCenter)
            .then(if (ccHorizontalShiftDp != 0f) Modifier.offset(x = ccHorizontalShiftDp.dp) else Modifier)
            .padding(start = 12.dp, end = 12.dp, top = (effectiveTopBarDp + 8f).dp, bottom = ccBottomPadDp.dp)
            .zIndex(10_020f)
    }
    val ccVerticalReserveDp = when {
        hasFullscreenWindow -> 56f
        ccFromTopBar -> (if (topBarVisible) effectiveTopBarDp else 12f) + ccBottomPadDp + 16f
        else -> effectiveTopBarDp + ccBottomPadDp + 18f
    }
    val ccMotion = AnchoredPanelMotion(
        if (ccOpenFromTop) DockPosition.TOP else if (dockVisible && !dockCustom.orbMode) effectiveDockPos else DockPosition.BOTTOM,
        ccFromTopBar,
    )
    AnimatedVisibility(
        visible = ui.showControlCenter,
        enter = ccMotion.enter(),
        exit = ccMotion.exit(),
        modifier = ccAnchorModifier,
    ) {
        WorkspaceControlCenterHost(
            ui = ui,
            trayInfo = trayInfo,
            canvasW = canvasW,
            canvasH = canvasH,
            maxHeight = maxHeight,
            densityVal = densityVal,
            effectiveDockInsetDp = effectiveDockInsetDp,
            effectiveTopWorkInsetDp = effectiveTopWorkInsetDp,
            verticalReserveDp = ccVerticalReserveDp,
            displaySummary = displaySummary,
            actualRefreshHz = actualRefreshHz,
            maxSupportedRefreshHz = maxSupportedRefreshHz,
            isExternalMonitor = isExternalMonitor,
            canControlPhoneTrackpad = canControlPhoneTrackpad,
            onPickCustomWallpaper = onPickCustomWallpaper,
            onOpenConsole = onOpenConsole,
        )
    }

    // In-DeX Utility Popovers, Feature Guide, Per-App DPI Editor, Exit Save Slot & Pairing Modal
    WorkspaceUtilityModalsHost(
        ui = ui,
        maxHeight = maxHeight,
        effectiveDockInsetDp = effectiveDockInsetDp,
        effectiveTopBarDp = effectiveTopBarDp,
        currentTargetKey = currentTargetKey,
        onOpenConsole = onOpenConsole,
        onExitDesktop = onExitDesktop,
    )

    // Desktop Liquid Glass Widget / Plugin Store Modal
    if (ui.showWidgetStore && !ui.stageRequested) {
        val widgetInstances by DesktopWidgetStore.instancesFlow.collectAsState()
        val storeMaxH = (maxHeight - (effectiveTopBarDp + effectiveDockInsetDp + 28f).dp)
            .coerceAtLeast(320.dp)
        DesktopWidgetStoreModal(
            instances = widgetInstances,
            maxHeight = storeMaxH,
            onAddWidget = { type -> DesktopWidgetStore.addWidget(ctx, type) },
            onRemoveWidget = { id -> DesktopWidgetStore.removeWidget(ctx, id) },
            onResetDefaults = { DesktopWidgetStore.resetToDefaults(ctx) },
            onEnterEditMode = {
                ui.showWidgetStore = false
                ui.isWidgetEditMode = true
            },
            onDismiss = { ui.showWidgetStore = false },
            modifier = Modifier.zIndex(10_029f),
        )
    }

    // Dedicated Full-Featured DeX Settings App Overlay
    if (ui.showDexSettings) {
        Box(modifier = Modifier.fillMaxSize()
            .padding(
                top = (effectiveTopBarDp + dockEdgeInsets.top + 8f).dp,
                bottom = (dockEdgeInsets.bottom + 8f).dp,
                start = (dockEdgeInsets.left + 8f).dp,
                end = (dockEdgeInsets.right + 8f).dp,
            )
            .zIndex(if (ui.dexSettingsFocused) 10_008f else 0.5f)) {
            DexSettingsOverlay(
                bridge = BridgeClient,
                uiState = ui,
                initialCategory = ui.dexSettingsInitialCategory,
                onPickCustomWallpaper = onPickCustomWallpaper,
                onOpenWidgetStore = {
                    if (!ui.stageRequested) {
                        ui.closeDexSettings()
                        ui.showWidgetStore = true
                    }
                },
                onToggleWidgetEdit = {
                    if (!ui.stageRequested) {
                        ui.closeDexSettings()
                        ui.isWidgetEditMode = !ui.isWidgetEditMode
                    }
                },
                onOpenKeyBindings = {
                    ui.closeDexSettings()
                    ui.showShortcutsPopover = true
                },
                onOpenFaq = {
                    ui.closeDexSettings()
                    ui.showFaqModal = true
                },
                onUploadLogs = {
                    ui.closeDexSettings()
                    openConsoleSectionAction(
                        ctx = ctx,
                        isExternalMonitor = isExternalMonitor,
                        onOpenConsoleSection = onOpenConsoleSection,
                        tabIndex = 3,
                        sectionKey = ConsoleSectionKeys.DIAGNOSTICS_LOGS,
                    )
                },
                onDismiss = { ui.closeDexSettings() },
            )
        }
    }

    if (ui.showFaqModal) {
        Box(modifier = Modifier.fillMaxSize().zIndex(10_035f)) {
            OpalFaqModal(onDismiss = { ui.showFaqModal = false })
        }
    }

    // Keep the presentation clock outside the conditional host: the first open starts at zero.
    ExposeOverviewFrame(
        isOpen = ui.showExposeOverview,
        hasReturning = ui.exposeMotion.hasReturning,
        modifier = Modifier.fillMaxSize().zIndex(10_030f),
    ) { presentation ->
        WorkspaceExposeHost(
            ui = ui,
            canvasW = canvasW,
            canvasH = canvasH,
            densityVal = densityVal,
            effectiveDockInsetDp = effectiveDockInsetDp,
            effectiveTopBarDp = effectiveTopWorkInsetDp,
            isCompactWidth = isCompactWidth,
            onOpenConsole = onOpenConsole,
            presentation = presentation,
        )
    }

    // Offline guard if daemon disconnected
    if (!status.connected) {
        OfflineDaemonPromptCard(
            onOpenConsole = onOpenConsole,
            onExit = onExitDesktop,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 16.dp)
                .zIndex(10_040f),
        )
    }

    // 应用自行绘制光标时，仅在其可见内容区隐藏虚拟指针；菜单和标题栏仍保留指针。
    val mouseProfile by io.github.lengsukq.opaldesk.prefs.ProfileConfigStore.stateFlow.collectAsState()
    virtualCursorPx?.let { pos ->
        val appOwnsCursor = !ui.hasAnyOpenOverlay() && scene.visibleWindows.any { win ->
            val frame = win.frame
            val header = if (win.isFullscreen) 0f else CompositorGeometry.HEADER_HEIGHT_DP * densityVal
            win.isLive && mouseProfile.workingConfig.mouseModeFor(win.pkg) ==
                io.github.lengsukq.opaldesk.prefs.AppMouseMode.NATIVE_APP_CURSOR &&
                pos.x >= frame.left && pos.x < frame.right &&
                pos.y >= frame.top + header && pos.y < frame.bottom &&
                !CompositorGeometry.isPointOccludedByHigherWindow(win, pos.x, pos.y, scene.visibleWindows)
        }
        if (!appOwnsCursor) {
            Box(modifier = Modifier.fillMaxSize().zIndex(10_070f)) {
                MacVirtualPointerCursor(positionPx = pos)
            }
        }
    }
}

@Composable
private fun BoxScope.WorkspaceNotificationsHost(
    ui: WorkspaceUiState,
    maxHeight: Dp,
    canvasW: Int,
    densityVal: Float,
    isCompactWidth: Boolean,
    dockVisible: Boolean,
    dockCustom: io.github.lengsukq.opaldesk.prefs.DockCustomizationConfig,
    effectiveDockPos: io.github.lengsukq.opaldesk.prefs.DockPosition,
    dockEdgeInsets: DockEdgeInsetsDp,
    topBarVisible: Boolean,
    effectiveTopBarDp: Float,
    hasFullscreenWindow: Boolean,
) {
    val ctx = LocalContext.current
    val scope = rememberDesktopCommandScope()
    val scene by BridgeClient.sceneFlow.collectAsState()
    val notifications by io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.notificationsFlow.collectAsState()
    val liveNotificationBanner by io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.bannerFlow.collectAsState()
    val notifAccessGranted by io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.accessGrantedFlow.collectAsState()
    val doNotDisturb by io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.doNotDisturbFlow.collectAsState()

    val ncBottomPadDp = if (dockVisible && dockEdgeInsets.bottom > 0f) dockEdgeInsets.bottom + 10f else 16f
    val ncTopPadDp = effectiveTopBarDp + (if (dockVisible && dockEdgeInsets.top > 0f) dockEdgeInsets.top + 10f else 12f)
    val ncStartPadDp = if (dockVisible && dockEdgeInsets.left > 0f) dockEdgeInsets.left + 10f else 12f
    val ncEndPadDp = if (dockVisible && dockEdgeInsets.right > 0f) dockEdgeInsets.right + 10f else 12f
    val canvasWidthDp = if (densityVal > 0f) canvasW / densityVal else 0f
    val ncHorizontalShiftDp = when {
        isCompactWidth || !dockVisible || dockEdgeInsets.bottom <= 0f -> 0f
        canvasWidthDp >= 900f -> 140f
        else -> 76f
    }
    val ncFromTopBar = ui.notificationCenterAnchor == PopoverAnchorSource.TOP_BAR
    val ncOpenFromTop = ncFromTopBar || (dockVisible && !dockCustom.orbMode && effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.TOP)
    val ncAnchorModifier = when {
        ncFromTopBar -> Modifier
            .align(Alignment.TopEnd)
            .padding(top = (if (topBarVisible) effectiveTopBarDp + 6f else 12f).dp, start = 12.dp, end = 10.dp, bottom = 12.dp)
            .zIndex(10_028f)
        ncOpenFromTop -> Modifier
            .align(Alignment.TopCenter)
            .padding(top = ncTopPadDp.dp, start = 12.dp, end = 12.dp)
            .zIndex(10_028f)
        dockVisible && !dockCustom.orbMode && effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.LEFT -> Modifier
            .align(Alignment.CenterStart)
            .padding(start = ncStartPadDp.dp, end = 12.dp, top = (effectiveTopBarDp + 8f).dp, bottom = 16.dp)
            .zIndex(10_028f)
        dockVisible && !dockCustom.orbMode && effectiveDockPos == io.github.lengsukq.opaldesk.prefs.DockPosition.RIGHT -> Modifier
            .align(Alignment.CenterEnd)
            .padding(start = 12.dp, end = ncEndPadDp.dp, top = (effectiveTopBarDp + 8f).dp, bottom = 16.dp)
            .zIndex(10_028f)
        else -> Modifier
            .align(Alignment.BottomCenter)
            .then(if (ncHorizontalShiftDp != 0f) Modifier.offset(x = ncHorizontalShiftDp.dp) else Modifier)
            .padding(start = 12.dp, end = 12.dp, top = (effectiveTopBarDp + 8f).dp, bottom = ncBottomPadDp.dp)
            .zIndex(10_028f)
    }
    val ncVerticalReserveDp = if (ncOpenFromTop) ncTopPadDp + 24f else effectiveTopBarDp + ncBottomPadDp + 20f
    val ncMaxH = (maxHeight - ncVerticalReserveDp.dp).coerceAtLeast(240.dp)

    val ncMotion = AnchoredPanelMotion(
        if (ncOpenFromTop) DockPosition.TOP else if (dockVisible && !dockCustom.orbMode) effectiveDockPos else DockPosition.BOTTOM,
        ncFromTopBar,
    )
    AnimatedVisibility(
        visible = ui.showNotificationCenter && !hasFullscreenWindow,
        enter = ncMotion.enter(),
        exit = ncMotion.exit(),
        modifier = ncAnchorModifier,
    ) {
        DesktopNotificationCenterPopover(
            notifications = notifications,
            accessGranted = notifAccessGranted,
            doNotDisturb = doNotDisturb,
            maxHeight = ncMaxH,
            onOpenApp = { pkg -> openNotificationAppAction(ctx, scope, ui, scene, pkg) },
            onDismissNotification = { key ->
                io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.cancelNotification(key)
            },
            onClearAll = {
                io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.clearAllNotifications()
            },
            onToggleDoNotDisturb = {
                io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.toggleDoNotDisturb()
            },
            onRequestAccess = {
                ui.showNotificationCenter = false
                io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.openNotificationAccessSettings(ctx)
            },
        )
    }

    val activeBanner = liveNotificationBanner
    if (activeBanner != null && !doNotDisturb && !ui.showNotificationCenter && !hasFullscreenWindow) {
        DesktopNotificationBanner(
            item = activeBanner,
            onOpenApp = { pkg -> openNotificationAppAction(ctx, scope, ui, scene, pkg) },
            onDismiss = { io.github.lengsukq.opaldesk.notifications.OpalNotificationStore.dismissBanner(activeBanner.key) },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = (effectiveTopBarDp + 10f).dp, end = 12.dp)
                .zIndex(10_032f),
        )
    }
}

@Composable
private fun BoxScope.WorkspaceUtilityModalsHost(
    ui: WorkspaceUiState,
    maxHeight: Dp,
    effectiveDockInsetDp: Float,
    effectiveTopBarDp: Float,
    currentTargetKey: String,
    onOpenConsole: () -> Unit,
    onExitDesktop: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberDesktopCommandScope()
    val status by BridgeClient.statusFlow.collectAsState()
    val scene by BridgeClient.sceneFlow.collectAsState()
    val remote by BridgeClient.remoteStatusFlow.collectAsState()
    val extDisplay by io.github.lengsukq.opaldesk.BridgeService.externalDisplayFlow.collectAsState()
    val pendingPairing by BridgeClient.pendingPairingFlow.collectAsState()

    // In-DeX Live DPI Settings Floating Panel (global + per-app DPI with real-time preview)
    if (ui.showDpiPopover) {
        val dpiMaxH = (maxHeight - (effectiveTopBarDp + 24f).dp).coerceAtLeast(240.dp)
        io.github.lengsukq.opaldesk.ui.DexDpiSettingsPopover(
            openWindows = scene.windows,
            allApps = ui.allApps,
            maxHeight = dpiMaxH,
            onDismiss = { ui.showDpiPopover = false },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = (effectiveTopBarDp + 8f).dp, start = 12.dp, end = 12.dp)
                .zIndex(10_022f),
        )
    }

    // In-DeX Custom Resolution & Refresh Rate Modal
    if (ui.showResolutionModal) {
        val resMaxH = (maxHeight - (effectiveTopBarDp + effectiveDockInsetDp + 28f).dp)
            .coerceAtLeast(300.dp)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10_027f)
                .background(OpalPalette.ScrimColor.copy(alpha = 0.28f))
                .pointerInput(Unit) { detectTapGestures { ui.showResolutionModal = false } }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            io.github.lengsukq.opaldesk.ui.DexCustomResolutionWindow(
                extDisplay = extDisplay,
                remote = remote,
                maxHeight = resMaxH,
                onDismiss = { ui.showResolutionModal = false },
            )
        }
    }

    // In-DeX IME Display Routing & Locked Keyboard Popover
    if (ui.showImePopover) {
        val imeMaxH = (maxHeight - (effectiveTopBarDp + 24f).dp).coerceAtLeast(240.dp)
        io.github.lengsukq.opaldesk.ui.DexImeSettingsPopover(
            maxHeight = imeMaxH,
            onOpenSystemImeSettings = {
                ui.showImePopover = false
                ui.dismissAllPopovers()
                launchSystemSettingsInDex(ctx, scope, status.connected, android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
            },
            onDismiss = { ui.showImePopover = false },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = (effectiveTopBarDp + 8f).dp, start = 12.dp, end = 12.dp)
                .zIndex(10_023f),
        )
    }

    // In-DeX Keyboard Shortcuts Cheatsheet & Toggle Popover
    if (ui.showShortcutsPopover) {
        val shortcutsMaxH = (maxHeight - (effectiveTopBarDp + 24f).dp).coerceAtLeast(240.dp)
        io.github.lengsukq.opaldesk.ui.DexKeyboardShortcutsPopover(
            maxHeight = shortcutsMaxH,
            onDismiss = { ui.showShortcutsPopover = false },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = (effectiveTopBarDp + 8f).dp, start = 12.dp, end = 12.dp)
                .zIndex(10_023f),
        )
    }

    // Built-in Liquid Glass Feature Guide Window (hot-updateable, zero VirtualDisplay quota)
    if (ui.showFeatureGuide) {
        val guideMaxH = (maxHeight - (effectiveTopBarDp + effectiveDockInsetDp + 28f).dp)
            .coerceAtLeast(300.dp)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(10_028f)
                .background(OpalPalette.ScrimColor.copy(alpha = 0.28f))
                .pointerInput(Unit) { detectTapGestures { ui.showFeatureGuide = false } }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            io.github.lengsukq.opaldesk.ui.DexFeatureGuideWindow(
                maxHeight = guideMaxH,
                onAction = { action, url ->
                    handleFeatureGuideAction(ctx, ui, action, url, onOpenConsole)
                },
                onDismiss = { ui.showFeatureGuide = false },
            )
        }
    }

    // Retain the editor data through its exit transition; only animate the small card,
    // never the desktop or the live TextureView surfaces underneath it.
    val dpiTarget = ui.editingAppDpiTarget
    var retainedDpiTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    SideEffect { if (dpiTarget != null) retainedDpiTarget = dpiTarget }
    AnimatedVisibility(
        visible = dpiTarget != null,
        enter = EnterTransition.None,
        exit = ExitTransition.None,
        modifier = Modifier.zIndex(10_055f),
    ) {
        (dpiTarget ?: retainedDpiTarget)?.let { (pkg, appLabel) ->
            val profileState by io.github.lengsukq.opaldesk.prefs.ProfileConfigStore.stateFlow.collectAsState()
            val working = profileState.workingConfig
            io.github.lengsukq.opaldesk.ui.PerAppDpiEditorModal(
                pkg = pkg,
                appLabel = appLabel,
                currentCustomDpi = working.appCustomDpis[pkg] ?: 0,
                baseDpi = scene.canvasDpi,
                globalScalePercent = if (working.globalCustomDpi > 0)
                    io.github.lengsukq.opaldesk.prefs.ProfileConfigStore.appScalePercent(working.globalCustomDpi, scene.canvasDpi)
                    else working.windowDpiScalePct,
                onChange = { nextDpi ->
                    if (ui.editingAppDpiTarget == dpiTarget && dpiTarget != null &&
                        nextDpi != (io.github.lengsukq.opaldesk.prefs.ProfileConfigStore.stateFlow.value.workingConfig.appCustomDpis[pkg] ?: 0)
                    ) {
                        BridgeClient.setAppCustomDpiAsync(ctx, pkg, nextDpi)
                    }
                },
                onDismiss = {
                    if (ui.editingAppDpiTarget == dpiTarget) ui.editingAppDpiTarget = null
                },
                isOpen = dpiTarget != null,
                panelModifier = Modifier.animateEnterExit(
                    enter = fadeIn(tween(160)) + scaleIn(tween(160), initialScale = 0.98f),
                    exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.98f),
                ),
            )
        }
    }

    // Exit DeX modal: lets user pick which of the 5 slots to save current config & layout into
    if (ui.showExitSlotModal) {
        io.github.lengsukq.opaldesk.ui.ExitSaveSlotModal(
            title = stringResource(R.string.workspace_exit_dex_title),
            subtitle = stringResource(R.string.workspace_exit_dex_sub),
            confirmLabel = stringResource(R.string.exit_app_save_and_exit),
            openWindowCount = scene.windows.size + ui.stage.groups?.groups.orEmpty().sumOf { it.deferred.size },
            busy = ui.savingOnExit || ui.stage.busy,
            onDismiss = { if (!ui.savingOnExit) ui.showExitSlotModal = false },
            onExitWithoutSaving = {
                if (!ui.savingOnExit) {
                    ui.showExitSlotModal = false
                    onExitDesktop()
                }
            },
            onSaveToSlotAndExit = { slotId, saveLayout ->
                if (!ui.savingOnExit) {
                    ui.savingOnExit = true
                    val stageSnapshot = captureStageSlot(ui, scene, ctx)
                    scope.launch(Dispatchers.IO) {
                        BridgeClient.pullDaemonWindowBoundsSync()
                        val saved = io.github.lengsukq.opaldesk.prefs.ProfileConfigStore.saveWorkingToSlot(
                            ctx = ctx,
                            targetSlotId = slotId,
                            scene = scene,
                            saveCurrentLayout = saveLayout,
                            bindTargetKey = currentTargetKey,
                            stageSnapshot = stageSnapshot,
                        )
                        withContext(Dispatchers.Main) {
                            ui.savingOnExit = false
                            ui.showExitSlotModal = false
                            Toast.makeText(ctx, ctx.getString(R.string.slot_saved_toast, slotId + 1, saved.name), Toast.LENGTH_SHORT).show()
                            onExitDesktop()
                        }
                    }
                }
            },
            modifier = Modifier.zIndex(10_058f),
        )
    }

    // Host-side interactive wireless pairing consent prompt (also active in Desktop mode)
    pendingPairing?.let { req ->
        PairingConsentModal(
            request = req,
            modifier = Modifier.zIndex(10_060f),
        )
    }
}


/** Menu-bar and Dock popovers travel toward their actual anchor, including vertical Docks. */
private class AnchoredPanelMotion(private val edge: DockPosition, private val topBar: Boolean) {
    private val origin = when (edge) {
        DockPosition.TOP -> TransformOrigin(if (topBar) .9f else .5f, 0f)
        DockPosition.BOTTOM -> TransformOrigin(.5f, 1f)
        DockPosition.LEFT -> TransformOrigin(0f, .5f)
        DockPosition.RIGHT -> TransformOrigin(1f, .5f)
    }
    private fun offset(width: Int, height: Int, divisor: Int): IntOffset = when (edge) {
        DockPosition.TOP -> IntOffset(0, -height / divisor)
        DockPosition.BOTTOM -> IntOffset(0, height / divisor)
        DockPosition.LEFT -> IntOffset(-width / divisor, 0)
        DockPosition.RIGHT -> IntOffset(width / divisor, 0)
    }
    fun enter(): EnterTransition =
        fadeIn(tween(DesktopMotion.ENTER, easing = DesktopMotion.Ease)) +
            slideIn(tween(DesktopMotion.ENTER, easing = DesktopMotion.Ease)) { offset(it.width, it.height, 18) } +
            scaleIn(tween(DesktopMotion.ENTER, easing = DesktopMotion.Ease), initialScale = .98f, transformOrigin = origin)

    fun exit(): ExitTransition =
        fadeOut(tween(DesktopMotion.EXIT, easing = DesktopMotion.Ease)) +
            slideOut(tween(DesktopMotion.EXIT, easing = DesktopMotion.Ease)) { offset(it.width, it.height, 24) } +
            scaleOut(tween(DesktopMotion.EXIT, easing = DesktopMotion.Ease), targetScale = .98f, transformOrigin = origin)
}
