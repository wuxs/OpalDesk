package io.github.lengsukq.opaldesk.settings

import io.github.lengsukq.opaldesk.ui.OpalShapes

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.key
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import io.github.lengsukq.opaldesk.protocol.CompositorGeometry
import io.github.lengsukq.opaldesk.ui.WindowTrafficLightCluster
import io.github.lengsukq.opaldesk.ui.desktopPanelEntrance
import io.github.lengsukq.opaldesk.ui.desktopMotionClick
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.lengsukq.opaldesk.ui.desktopVerticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.compositor.WorkspaceUiState
import io.github.lengsukq.opaldesk.notifications.OpalNotificationStore
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.ProfileConfigStore
import io.github.lengsukq.opaldesk.ui.ChromeGlyph
import io.github.lengsukq.opaldesk.ui.LocalOpalColors
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalGlyphButton
import io.github.lengsukq.opaldesk.ui.OpalGlyphIcon
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.OpalTextInput
import io.github.lengsukq.opaldesk.ui.LocalSettingSearchTarget
import io.github.lengsukq.opaldesk.ui.SettingSearchTarget
import io.github.lengsukq.opaldesk.ui.liquidGlassSurface

/**
 * Standalone adaptive DeX Settings overlay for Phone (< 520.dp), Tablet (520..719.dp),
 * and PC / External Monitor (>= 720.dp) built exclusively on Compose Foundation + OpalPrimitives.
 */
@Composable
internal fun DexSettingsOverlay(
    bridge: BridgeClient,
    uiState: WorkspaceUiState,
    initialCategory: DexSettingsCategory = DexSettingsCategory.APPEARANCE,
    onPickCustomWallpaper: () -> Unit,
    onOpenWidgetStore: () -> Unit,
    onToggleWidgetEdit: () -> Unit,
    onOpenKeyBindings: () -> Unit,
    onOpenFaq: () -> Unit,
    onUploadLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val languagePref by AppPrefs.languagePrefFlow.collectAsState()
    val isZh = remember(languagePref) { isDexSettingsZh(languagePref) }

    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var searchQuery by remember { mutableStateOf("") }
    var searchTarget by remember { mutableStateOf<SettingSearchTarget?>(null) }
    var searchSequence by remember { mutableStateOf(0L) }
    var phoneInDetail by remember(initialCategory) { mutableStateOf(initialCategory != DexSettingsCategory.APPEARANCE) }
    val swapHeaderButtons by AppPrefs.swapWindowHeaderButtonsFlow.collectAsState()
    var maximized by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current

    val searchResults = remember(searchQuery) { DexSettingsSearchIndex.search(searchQuery) }
    val filteredCategories = remember(searchQuery, searchResults) {
        (filterDexSettingsCategories(searchQuery) + searchResults.map { it.category }).distinct()
    }
    fun selectResult(result: DexSettingResult) {
        selectedCategory = result.category
        searchSequence += 1L
        searchTarget = SettingSearchTarget(result.title(isZh), searchSequence)
        phoneInDetail = true
        searchQuery = ""
    }

    LaunchedEffect(Unit) {
        AppPrefs.hydrateFlows(ctx)
        ProfileConfigStore.hydrate(ctx)
        OpalNotificationStore.refreshAccessState(ctx)
        if (bridge.statusFlow.value.connected) {
            bridge.refreshDexImeStateAsync()
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val desktopLayout = computeDexSettingsLayoutMode(maxWidth.value)
        val windowWidth = if (maximized) maxWidth else when (desktopLayout) {
            DexSettingsLayoutMode.EXPANDED_PC -> (maxWidth * 0.84f).coerceAtMost(980.dp)
            DexSettingsLayoutMode.MEDIUM_TABLET -> (maxWidth * 0.94f).coerceAtMost(700.dp)
            DexSettingsLayoutMode.COMPACT_PHONE -> maxWidth
        }
        val windowHeight = if (maximized) maxHeight else (maxHeight * 0.88f).coerceAtMost(680.dp)
        val layoutMode = computeDexSettingsLayoutMode(windowWidth.value)
        val aboutVisible = selectedCategory == DexSettingsCategory.ABOUT && uiState.dexSettingsFocused &&
            (layoutMode != DexSettingsLayoutMode.COMPACT_PHONE || phoneInDetail)
        val leaveAbout: () -> Unit = {
            if (layoutMode == DexSettingsLayoutMode.COMPACT_PHONE) phoneInDetail = false else onDismiss()
        }
        if (aboutVisible && LocalOnBackPressedDispatcherOwner.current != null) {
            BackHandler(onBack = leaveAbout)
        }
        val outerShape = if (maximized) OpalShapes.compact else OpalShapes.panel
        val limitX = with(density) { ((maxWidth - windowWidth) / 2f).toPx() }.coerceAtLeast(0f)
        val limitY = with(density) { ((maxHeight - windowHeight) / 2f).toPx() }.coerceAtLeast(0f)
        val containerModifier = Modifier
            .onPreviewKeyEvent { event ->
                if (aboutVisible && event.key == Key.Escape) {
                    if (event.type == KeyEventType.KeyUp) leaveAbout()
                    true
                } else false
            }
            .offset {
                if (maximized) IntOffset.Zero else IntOffset(
                    dragOffset.x.coerceIn(-limitX, limitX).roundToInt(),
                    dragOffset.y.coerceIn(-limitY, limitY).roundToInt(),
                )
            }
            .width(windowWidth)
            .height(windowHeight)
            .desktopPanelEntrance()

        Column(
            modifier = containerModifier
                .liquidGlassSurface(
                    shape = outerShape,
                    fill = OpalPalette.SolidPopoverFill,
                    rim = OpalPalette.LiquidGlassRim,
                    elevation = if (maximized) 0.dp else 24.dp,
                    borderWidth = 0.9.dp,
                )
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        uiState.dexSettingsFocused = true
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CompositorGeometry.HEADER_HEIGHT_DP.dp + 8.dp)
                    .background(if (uiState.dexSettingsFocused) OpalPalette.GlassHeaderFocused else OpalPalette.GlassHeaderUnfocused)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!swapHeaderButtons) {
                    WindowTrafficLightCluster(
                        focused = uiState.dexSettingsFocused, isFullscreen = maximized,
                        onClose = onDismiss, onMinimize = { uiState.minimizeDexSettings(selectedCategory) },
                        onToggleFullscreen = { maximized = !maximized },
                    )
                }
                Row(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .pointerInput(maximized, limitX, limitY) {
                            detectDragGestures { change, amount ->
                                if (!maximized) {
                                    change.consume()
                                    dragOffset = Offset(
                                        (dragOffset.x + amount.x).coerceIn(-limitX, limitX),
                                        (dragOffset.y + amount.y).coerceIn(-limitY, limitY),
                                    )
                                }
                            }
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OpalGlyphIcon(glyph = ChromeGlyph.CONTROL_CENTER, tint = OpalPalette.TextSecondary, size = 14.dp)
                    Spacer(Modifier.width(7.dp))
                    OpalText(text = if (isZh) "设置" else "Settings",
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                if (swapHeaderButtons) {
                    WindowTrafficLightCluster(
                        focused = uiState.dexSettingsFocused, isFullscreen = maximized, rightAligned = true,
                        onClose = onDismiss, onMinimize = { uiState.minimizeDexSettings(selectedCategory) },
                        onToggleFullscreen = { maximized = !maximized },
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(0.8.dp).background(OpalPalette.DividerColor))
            Box(Modifier.weight(1f).fillMaxWidth()) {
            when (layoutMode) {
                DexSettingsLayoutMode.EXPANDED_PC,
                DexSettingsLayoutMode.MEDIUM_TABLET,
                -> {
                    val sidebarWidth = if (layoutMode == DexSettingsLayoutMode.EXPANDED_PC) 214.dp else 172.dp
                    DexSettingsDualPaneLayout(
                        sidebarWidth = sidebarWidth,
                        isZh = isZh,
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it; searchTarget = null },
                        searchResults = searchResults,
                        onSelectResult = ::selectResult,
                        categories = filteredCategories,
                        selectedCategory = selectedCategory,
                        onSelectCategory = { selectedCategory = it; searchTarget = null; searchQuery = "" },
                        onDismiss = onDismiss,
                    ) { page ->
                        CompositionLocalProvider(LocalSettingSearchTarget provides searchTarget.takeIf { page == selectedCategory }) {
                            DexSettingsCategoryContent(
                                category = page,
                                bridge = bridge,
                                uiState = uiState,
                                isZh = isZh,
                                onPickCustomWallpaper = onPickCustomWallpaper,
                                onOpenWidgetStore = onOpenWidgetStore,
                                onToggleWidgetEdit = onToggleWidgetEdit,
                                onOpenKeyBindings = onOpenKeyBindings,
                                onOpenFaq = onOpenFaq,
                                onUploadLogs = onUploadLogs,
                                onDismiss = onDismiss,
                            )
                        }
                    }
                }

                DexSettingsLayoutMode.COMPACT_PHONE -> {
                    DexSettingsPhoneLayout(
                        isZh = isZh,
                        inDetail = phoneInDetail,
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it; searchTarget = null },
                        searchResults = searchResults,
                        onSelectResult = ::selectResult,
                        categories = filteredCategories,
                        selectedCategory = selectedCategory,
                        onOpenCategory = { cat ->
                            selectedCategory = cat
                            searchTarget = null
                            phoneInDetail = true
                            searchQuery = ""
                        },
                        onBackToList = { phoneInDetail = false },
                        onDismiss = onDismiss,
                    ) {
                        CompositionLocalProvider(LocalSettingSearchTarget provides searchTarget) {
                            DexSettingsCategoryContent(
                                category = selectedCategory,
                                bridge = bridge,
                                uiState = uiState,
                                isZh = isZh,
                                onPickCustomWallpaper = onPickCustomWallpaper,
                                onOpenWidgetStore = onOpenWidgetStore,
                                onToggleWidgetEdit = onToggleWidgetEdit,
                                onOpenKeyBindings = onOpenKeyBindings,
                                onOpenFaq = onOpenFaq,
                                onUploadLogs = onUploadLogs,
                                onDismiss = onDismiss,
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun DexSettingsDualPaneLayout(
    sidebarWidth: Dp,
    isZh: Boolean,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    searchResults: List<DexSettingResult>,
    onSelectResult: (DexSettingResult) -> Unit,
    categories: List<DexSettingsCategory>,
    selectedCategory: DexSettingsCategory,
    onSelectCategory: (DexSettingsCategory) -> Unit,
    onDismiss: () -> Unit,
    detailContent: @Composable ColumnScope.(DexSettingsCategory) -> Unit,
) {
    val colors = LocalOpalColors.current
    val sidebarBg = if (colors.isDark) Color(0x30121723) else Color(0x77EEF1F6)
    val navScroll = rememberScrollState()
    Row(modifier = Modifier.fillMaxSize()) {
        // Left frosted glass navigation sidebar
        Column(
            modifier = Modifier
                .width(sidebarWidth)
                .fillMaxHeight()
                .background(sidebarBg)
                .padding(horizontal = 10.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DexSettingsCategoryIconBadge(
                    glyph = ChromeGlyph.CONTROL_CENTER,
                    accent = OpalPalette.AccentBlue,
                    size = 28.dp,
                )
                OpalText(
                    text = if (isZh) "DeX 设置" else "DeX Settings",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }

            SettingsSearchField(searchQuery, onSearchChange, isZh)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .desktopVerticalScroll(navScroll),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DexSettingResultList(searchResults, isZh, onSelectResult)
                if (categories.isEmpty()) {
                    OpalText(
                        text = if (isZh) "未找到匹配分类" else "No matching categories",
                        fontSize = 12.sp,
                        color = OpalPalette.TextMuted,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                } else {
                    settingsNavigationGroups(categories, isZh).forEach { (heading, entries) ->
                        OpalText(heading, fontSize = 10.sp, color = OpalPalette.TextMuted,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 9.dp, top = 9.dp, bottom = 3.dp))
                        entries.forEach { cat ->
                            SettingsNavRow(cat, isZh, cat == selectedCategory, compact = true) { onSelectCategory(cat) }
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .width(0.8.dp)
                .fillMaxHeight()
                .background(OpalPalette.DividerColor),
        )

        // Right scrollable detail content pane
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            AnimatedContent(
                targetState = selectedCategory,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(100)) },
                modifier = Modifier.fillMaxSize(),
                label = "settingsPage",
            ) { page ->
                val detailScroll = rememberScrollState()
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SettingsPageHeader(page, isZh)
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().desktopVerticalScroll(detailScroll),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        content = { detailContent(page) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DexSettingsPhoneLayout(
    isZh: Boolean,
    inDetail: Boolean,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    searchResults: List<DexSettingResult>,
    onSelectResult: (DexSettingResult) -> Unit,
    categories: List<DexSettingsCategory>,
    selectedCategory: DexSettingsCategory,
    onOpenCategory: (DexSettingsCategory) -> Unit,
    onBackToList: () -> Unit,
    onDismiss: () -> Unit,
    detailContent: @Composable ColumnScope.(DexSettingsCategory) -> Unit,
) {
    val listScroll = rememberScrollState()
    val detailScroll = rememberScrollState()
    LaunchedEffect(selectedCategory, inDetail) { detailScroll.scrollTo(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        if (!inDetail) {
            Column(Modifier.fillMaxSize().desktopPanelEntrance(travelDp = 4f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    DexSettingsCategoryIconBadge(
                        glyph = ChromeGlyph.CONTROL_CENTER,
                        accent = OpalPalette.AccentBlue,
                        size = 30.dp,
                    )
                    OpalText(
                        text = if (isZh) "DeX 设置" else "DeX Settings",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(8.dp))
            }

            Spacer(Modifier.height(10.dp))
            SettingsSearchField(searchQuery, onSearchChange, isZh)
            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .desktopVerticalScroll(listScroll),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DexSettingResultList(searchResults, isZh, onSelectResult)
                if (categories.isEmpty()) {
                    OpalText(
                        text = if (isZh) "未找到匹配分类，试试其他关键词" else "No matching categories found",
                        fontSize = 13.sp,
                        color = OpalPalette.TextMuted,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                } else {
                    settingsNavigationGroups(categories, isZh).forEach { (heading, entries) ->
                        OpalText(heading, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            color = OpalPalette.TextMuted, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(OpalPalette.GlassSurface)) {
                            entries.forEachIndexed { index, cat ->
                                if (index > 0) Box(Modifier.padding(start = 54.dp, end = 12.dp)) { DexSettingsDivider() }
                                SettingsNavRow(cat, isZh, false, compact = false) { onOpenCategory(cat) }
                            }
                        }
                    }
                }
            }
            }
        } else {
            Column(Modifier.fillMaxSize().desktopPanelEntrance(travelDp = 4f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    OpalButton(
                        label = if (isZh) "← 设置" else "← Settings",
                        compact = true,
                        filled = false,
                        accent = OpalPalette.AccentBlue,
                        onClick = onBackToList,
                    )

                }
                Spacer(Modifier.width(8.dp))
            }

            Spacer(Modifier.height(16.dp))
            SettingsPageHeader(selectedCategory, isZh)
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .desktopVerticalScroll(detailScroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = { detailContent(selectedCategory) },
            )
            }
        }
    }
}

@Composable
private fun DexSettingsCategoryContent(
    category: DexSettingsCategory,
    bridge: BridgeClient,
    uiState: WorkspaceUiState,
    isZh: Boolean,
    onPickCustomWallpaper: () -> Unit,
    onOpenWidgetStore: () -> Unit,
    onToggleWidgetEdit: () -> Unit,
    onOpenKeyBindings: () -> Unit,
    onOpenFaq: () -> Unit,
    onUploadLogs: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (category) {
        DexSettingsCategory.APPEARANCE -> DexAppearanceSettingsSection(
            bridge = bridge,
            uiState = uiState,
            isZh = isZh,
            onPickCustomWallpaper = onPickCustomWallpaper,
            onOpenWidgetStore = onOpenWidgetStore,
            onToggleWidgetEdit = onToggleWidgetEdit,
            onDismiss = onDismiss,
        )
        DexSettingsCategory.THEME -> DexThemeCenter(isZh, uiState, onPickCustomWallpaper)
        DexSettingsCategory.ABOUT -> DexAboutSettingsSection()
        DexSettingsCategory.PLUGINS -> {
            val status by bridge.statusFlow.collectAsState()
            io.github.lengsukq.opaldesk.ui.OfficialPluginsSection(status.connected, isZh)
        }
        DexSettingsCategory.DOCK -> DexDockSettingsSection(isZh = isZh)
        DexSettingsCategory.DISPLAY_CAST -> DexDisplayCastSettingsSection(
            bridge = bridge,
            isZh = isZh,
        )
        DexSettingsCategory.AUDIO -> DexAudioSettingsSection(
            bridge = bridge,
            isZh = isZh,
        )
        DexSettingsCategory.INPUT_IME -> DexInputImeSettingsSection(
            bridge = bridge,
            isZh = isZh,
            onOpenKeyBindings = onOpenKeyBindings,
            onDismiss = onDismiss,
        )
        DexSettingsCategory.WINDOWS -> DexWindowsSettingsSection(
            bridge = bridge,
            uiState = uiState,
            isZh = isZh,
        )
        DexSettingsCategory.SYSTEM_DIAG -> DexSystemDiagSettingsSection(
            bridge = bridge,
            isZh = isZh,
            onOpenFaq = onOpenFaq,
            onUploadLogs = onUploadLogs,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun DexSettingResultList(results: List<DexSettingResult>, isZh: Boolean, onSelect: (DexSettingResult) -> Unit) {
    if (results.isEmpty()) return
    OpalText(text = if (isZh) "设置项" else "Matching settings", color = OpalPalette.TextMuted, fontSize = 11.sp, modifier = Modifier.padding(6.dp))
    results.forEach { result ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(OpalPalette.GlassSurface)
            .desktopMotionClick { onSelect(result) }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OpalText(text = result.title(isZh), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                OpalText(text = result.category.meta().title(isZh), fontSize = 10.sp, color = OpalPalette.TextMuted, maxLines = 1)
            }
            OpalText(text = "›", color = OpalPalette.AccentBlue, fontSize = 15.sp)
        }
    }
    Spacer(Modifier.height(6.dp))
    DexSettingsDivider()
}

@Composable
internal fun DexSettingsGroupCard(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = OpalShapes.card
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(OpalPalette.GlassSurface)
            .border(0.65.dp, OpalPalette.BorderHairline, shape)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OpalText(text = title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotEmpty()) {
                OpalText(text = subtitle, fontSize = 12.sp, color = OpalPalette.TextSecondary)
            }
        }
        content()
    }
}

@Composable
internal fun DexSettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.75.dp)
            .background(OpalPalette.DividerColor),
    )
}

@Composable
internal fun DexSettingsCategoryIconBadge(
    glyph: ChromeGlyph,
    accent: Color,
    size: Dp = 28.dp,
) {
    val shape = RoundedCornerShape(size * 0.30f)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(accent.copy(alpha = if (OpalPalette.isDark) 0.85f else 0.92f))
            .border(0.6.dp, Color.White.copy(alpha = 0.30f), shape),
        contentAlignment = Alignment.Center,
    ) {
        OpalGlyphIcon(glyph = glyph, tint = Color.White, size = size * 0.54f)
    }
}

@Composable
internal fun DexSettingsActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    accent: Color = OpalPalette.AccentBlue,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            OpalText(text = title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotEmpty()) {
                OpalText(text = subtitle, fontSize = 11.5.sp, color = OpalPalette.TextSecondary)
            }
        }
        Spacer(Modifier.width(10.dp))
        OpalButton(
            label = actionLabel,
            compact = true,
            filled = filled,
            accent = accent,
            onClick = onClick,
        )
    }
}

@Composable
internal fun DexSettingsInlineChip(
    label: String,
    selected: Boolean,
    accent: Color = OpalPalette.AccentBlue,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = CircleShape
    val bg = if (selected) {
        accent.copy(alpha = if (OpalPalette.isDark) 0.28f else 0.16f)
    } else {
        OpalPalette.ChipFill
    }
    val borderCol = if (selected) {
        accent.copy(alpha = if (OpalPalette.isDark) 0.54f else 0.40f)
    } else {
        OpalPalette.BorderHairline
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(0.8.dp, borderCol, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        OpalText(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) accent else OpalPalette.TextSecondary,
            maxLines = 1,
        )
    }
}

private fun settingsNavigationGroups(categories: List<DexSettingsCategory>, isZh: Boolean): List<Pair<String, List<DexSettingsCategory>>> =
    listOf(
        (if (isZh) "个性化" else "Personalization") to listOf(DexSettingsCategory.APPEARANCE, DexSettingsCategory.THEME, DexSettingsCategory.DOCK),
        (if (isZh) "工作空间" else "Workspace") to listOf(DexSettingsCategory.WINDOWS, DexSettingsCategory.DISPLAY_CAST, DexSettingsCategory.INPUT_IME, DexSettingsCategory.AUDIO),
        (if (isZh) "系统" else "System") to listOf(DexSettingsCategory.PLUGINS, DexSettingsCategory.SYSTEM_DIAG, DexSettingsCategory.ABOUT),
    ).map { (heading, entries) -> heading to entries.filter { it in categories } }.filter { it.second.isNotEmpty() }

@Composable
private fun SettingsSearchField(query: String, onChange: (String) -> Unit, isZh: Boolean) {
    OpalTextInput(value = query, onValueChange = onChange,
        placeholder = if (isZh) "搜索设置" else "Search settings", modifier = Modifier.fillMaxWidth(),
        leading = { OpalGlyphIcon(ChromeGlyph.SEARCH, tint = OpalPalette.TextMuted, size = 15.dp) },
        trailing = if (query.isEmpty()) null else ({ OpalGlyphButton(ChromeGlyph.CLOSE, size = 20.dp, onClick = { onChange("") }) }),
    )
}

@Composable
private fun SettingsNavRow(category: DexSettingsCategory, isZh: Boolean, selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    val meta = category.meta()
    val fill by animateColorAsState(if (selected) OpalPalette.ChipActiveFill else Color.Transparent, tween(160), label = "settingsNavSelection")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(fill)
        .desktopMotionClick(onClick = onClick).padding(horizontal = 9.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DexSettingsCategoryIconBadge(meta.glyph, meta.badgeColor, if (compact) 25.dp else 32.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            OpalText(meta.title(isZh), fontSize = if (compact) 13.sp else 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
            if (!compact) OpalText(meta.subtitle(isZh), fontSize = 11.sp, color = OpalPalette.TextSecondary, maxLines = 2)
        }
        if (!compact) OpalText("›", color = OpalPalette.TextMuted, fontSize = 18.sp)
    }
}

@Composable
private fun SettingsPageHeader(category: DexSettingsCategory, isZh: Boolean) {
    val meta = category.meta()
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        DexSettingsCategoryIconBadge(meta.glyph, meta.badgeColor, 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            OpalText(meta.title(isZh), fontSize = 21.sp, fontWeight = FontWeight.Bold)
            OpalText(meta.subtitle(isZh), fontSize = 12.sp, color = OpalPalette.TextSecondary, maxLines = 2)
        }
    }
}
