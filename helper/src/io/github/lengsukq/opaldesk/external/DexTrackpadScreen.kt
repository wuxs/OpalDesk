package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.ui.ChromeGlyph
import io.github.lengsukq.opaldesk.ui.OpalAmbientBackdrop
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalGlassSlider
import io.github.lengsukq.opaldesk.ui.OpalGlyphIcon
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalStatusBadge
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.OpalTextInput
import io.github.lengsukq.opaldesk.ui.liquidGlassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

private val CTRL_META = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON

/**
 * Samsung DeX-style Display 0 Precision Trackpad & External Monitor Control Deck.
 *
 * Shown on the phone/tablet screen while [ExternalMonitorPresentation] renders the full-bleed
 * desktop natively on the connected USB-C / HDMI monitor (e.g. 2560×1440 @ 100Hz).
 * Touch surface & bottom hardware-style click deck live in [DexTrackpadDeckAndSurface.kt].
 */
@Composable
internal fun DexTrackpadScreen(
    monitorSummary: String,
    externalDisplayId: Int,
    badgePrefix: String = "",
    allowSwitchToLocalDesktop: Boolean = true,
    exitButtonLabel: String = "",
    showOverscanControl: Boolean = false,
    isWirelessDisplay: Boolean = false,
    onMoveCursor: (Float, Float) -> Unit,
    onSetPrimaryButton: (Boolean) -> Unit,
    onTapPrimary: () -> Unit,
    onScroll: (Float, Float) -> Unit,
    onSecondaryAction: () -> Unit,
    onSendKeyTap: (Int, Int) -> Unit,
    onCommitTextToFocusedWindow: (String) -> Unit,
    onSwitchToLocalDesktop: () -> Unit,
    onOpenConsole: () -> Unit,
    onExitExternal: () -> Unit,
    onImeBarVisibilityChanged: (Boolean) -> Unit = {},
    airMouseSessionKey: Any? = null,
    createAirMouseTarget: (() -> AirMouseTarget?)? = null,
    onCancelTrackpad: () -> Unit = { onSetPrimaryButton(false) },
    onMouseSecondary: (() -> Unit)? = null,
    onTouchSwipeStart: (() -> Boolean)? = null,
    onTouchSwipeMove: (Float, Float) -> Unit = { _, _ -> },
    onTouchSwipeEnd: (Boolean) -> Unit = {},
    sessionReady: Boolean = true,
    touchSwipeCapable: Boolean = true,
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val status by BridgeClient.statusFlow.collectAsState()
    val uiScale by AppPrefs.externalUiScaleFlow.collectAsState()
    val overscanPct by AppPrefs.externalOverscanPctFlow.collectAsState()
    val sensitivity by AppPrefs.trackpadSensitivityFlow.collectAsState()
    val wallpaperPreset by AppPrefs.wallpaperPresetFlow.collectAsState()
    val mouseTarget by AppPrefs.mouseTargetFlow.collectAsState()
    val rescueSession by ExternalInputRescue.session.collectAsState()
    val externalSession by ExternalTrackpadBridge.sessionFlow.collectAsState()
    val rescueActive = rescueSession?.displayId == externalDisplayId &&
        rescueSession?.epoch == ExternalTrackpadBridge.currentSessionEpoch()
    val autoEdge by AppPrefs.mouseAutoEdgeFlow.collectAsState()
    val canAutoEdge = externalSession.isPhysicalActive && externalSession.displayId == externalDisplayId
    val effectiveMouseTarget = if (rescueActive) status.mouseTargetMode
        else MouseTargetSelectionPolicy.selectedIndex(autoEdge && canAutoEdge, mouseTarget)
    val store = remember(ctx) { TrackpadControlPreferenceStore(ctx) }
    var prefs by remember(store) { mutableStateOf(store.read()) }
    fun updatePrefs(next: TrackpadControlPreferences) { prefs = next; store.write(next) }

    val sessionKey = airMouseSessionKey ?: externalDisplayId
    val owners = remember(sessionKey) { TrackpadButtonOwners() }
    var held by remember(sessionKey) { mutableStateOf(false) }
    var lockHeld by remember(sessionKey) { mutableStateOf(false) }
    var rightHeld by remember(sessionKey) { mutableStateOf(false) }
    var swipeActive by remember(sessionKey) { mutableStateOf(false) }
    var mode by remember(sessionKey) { mutableStateOf(TrackpadMode.TOUCHPAD) }
    var settingsOpen by remember(sessionKey) { mutableStateOf(false) }
    var dimmed by remember(sessionKey) { mutableStateOf(false) }
    var imeVisible by remember(sessionKey) { mutableStateOf(false) }
    var imeDraft by remember(sessionKey) { mutableStateOf("") }
    val latestIme by rememberUpdatedState(onImeBarVisibilityChanged)
    val latestCancel by rememberUpdatedState(onCancelTrackpad)
    val latestSwipeEnd by rememberUpdatedState(onTouchSwipeEnd)
    val latestPrimary by rememberUpdatedState(onSetPrimaryButton)
    var surfaceEpoch by remember(sessionKey) { mutableIntStateOf(0) }
    val ready = status.connected && externalDisplayId > 0 && sessionReady
    val canSwipe = onTouchSwipeStart != null && touchSwipeCapable
    val haptic = { if (prefs.haptic) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); Unit }
    fun setOwner(owner: PrimaryOwner, down: Boolean) {
        if (down && (swipeActive || !ready)) return
        val changed = owners.set(owner, down)
        held = owners.pressed
        lockHeld = owners.holds(PrimaryOwner.LOCK)
        if (changed != null) latestPrimary(changed)
        if (down) haptic()
    }
    fun cancelOwner(owner: PrimaryOwner) {
        val changed = owners.set(owner, false)
        held = owners.pressed
        lockHeld = owners.holds(PrimaryOwner.LOCK)
        if (changed == false) latestCancel()
    }
    fun cleanup() {
        val hadSwipe = swipeActive
        swipeActive = false
        if (hadSwipe) latestSwipeEnd(true)
        owners.clear()
        held = false; lockHeld = false; rightHeld = false
        latestCancel()
        surfaceEpoch++
    }
    // A session-scoped snapshot must release the old transport, not the replacement target.
    DisposableEffect(sessionKey, lifecycle) {
        val cancelOld = onCancelTrackpad
        val endOld = onTouchSwipeEnd
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) cleanup()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (swipeActive) endOld(true)
            owners.clear()
            cancelOld()
            latestIme(false)
        }
    }
    LaunchedEffect(ready) { if (!ready) cleanup() }
    LaunchedEffect(canSwipe) { if (!canSwipe && swipeActive) cleanup() }
    LaunchedEffect(imeVisible, settingsOpen, mode, dimmed) {
        latestIme(imeVisible && !settingsOpen && mode == TrackpadMode.TOUCHPAD && !dimmed)
    }
    fun changeMode(next: TrackpadMode) {
        if (next == mode) return
        cleanup()
        imeVisible = false; dimmed = false
        mode = next
    }
    fun openSettings() { cleanup(); imeVisible = false; settingsOpen = true }
    fun openDim() { cleanup(); imeVisible = false; dimmed = true }
    fun leaveDim() { cleanup(); dimmed = false }
    BackHandler(enabled = settingsOpen || dimmed) {
        if (settingsOpen) settingsOpen = false else if (dimmed) leaveDim()
    }
    val airTarget = remember(mode, sessionKey, settingsOpen) {
        if (mode == TrackpadMode.AIR && !settingsOpen) createAirMouseTarget?.invoke() else null
    }
    LaunchedEffect(mode, settingsOpen, airTarget) {
        if (mode == TrackpadMode.AIR && !settingsOpen && airTarget == null) {
            mode = TrackpadMode.TOUCHPAD
            Toast.makeText(ctx, R.string.air_mouse_disconnected, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(status.connected, status.hostScreenOff) {
        if (status.connected && status.hostScreenOff) while (true) {
            delay(2_000L)
            withContext(Dispatchers.IO) { BridgeClient.refreshStatus() }
        }
    }
    val secondary = {
        if (ready && !held && !swipeActive) {
            haptic()
            if (prefs.trackpadRightClick && onMouseSecondary != null) onMouseSecondary() else onSecondaryAction()
        }
    }
    val surface: @Composable (Modifier, Boolean) -> Unit = { modifier, black ->
        key(surfaceEpoch, sessionKey, black) {
            Box(modifier.then(if (black) Modifier.background(Color.Black) else Modifier.liquidGlassSurface(
                RoundedCornerShape(24.dp), OpalPalette.LiquidDockFill, OpalPalette.LiquidGlassRim, elevation = 12.dp))) {
                TrackpadTouchSurface(
                    sensitivity = sensitivity,
                    onMoveCursor = { dx, dy -> if (ready && !swipeActive) onMoveCursor(dx, dy) },
                    onSetPrimaryButton = { setOwner(PrimaryOwner.SURFACE, it) },
                    onMousePrimaryChanged = { setOwner(PrimaryOwner.PHYSICAL_MOUSE, it) },
                    onCancelSurfacePrimary = { cancelOwner(PrimaryOwner.SURFACE) },
                    onCancelMousePrimary = { cancelOwner(PrimaryOwner.PHYSICAL_MOUSE) },
                    onTapPrimary = {
                        if (ready && !swipeActive) {
                            if (lockHeld) setOwner(PrimaryOwner.LOCK, false)
                            else if (!held) { haptic(); onTapPrimary() }
                        }
                    },
                    onScroll = { h, v -> if (ready && !held && !swipeActive) onScroll(h, v) },
                    onSecondaryAction = secondary,
                    modifier = Modifier.fillMaxSize(),
                    edgeScrollEnabled = prefs.edgeWheel,
                    longPressDragEnabled = prefs.holdDrag,
                    touchSwipeEnabled = prefs.touchSwipe && canSwipe,
                    onBeginSwipe = {
                        val started = ready && !held && !swipeActive && onTouchSwipeStart?.invoke() == true
                        if (started) { swipeActive = true; haptic() }
                        started
                    },
                    onSwipeMove = { dx, dy -> if (swipeActive) onTouchSwipeMove(dx, dy) },
                    onEndSwipe = { cancelled ->
                        if (swipeActive) { swipeActive = false; onTouchSwipeEnd(cancelled) }
                    },
                )
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val padHeight = maxHeight
                    if (prefs.edgeWheel && maxWidth > 120.dp) {
                        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(40.dp)
                            .padding(5.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (black) Color(0xFF151515) else OpalPalette.TextMuted.copy(alpha = .13f)),
                            contentAlignment = Alignment.Center) {
                            OpalText("↕", fontSize = 16.sp, color = if (black) Color.DarkGray else OpalPalette.TextSecondary)
                        }
                    }
                    if (!black) {
                        Column(Modifier.align(Alignment.Center).padding(start = 12.dp, end = if (prefs.edgeWheel) 48.dp else 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            if (padHeight >= 110.dp) {
                                OpalGlyphIcon(ChromeGlyph.EXTERNAL_MONITOR, OpalPalette.TextMuted.copy(alpha = .45f), 30.dp)
                                Spacer(Modifier.height(6.dp))
                            }
                            OpalText(stringResource(when {
                                !ready -> R.string.air_mouse_disconnected
                                lockHeld -> R.string.trackpad_drag_locked
                                swipeActive -> R.string.trackpad_touch_swipe_active
                                held -> R.string.trackpad_left_dragging
                                else -> R.string.trackpad_surface_title
                            }), fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                color = if (held || swipeActive) OpalPalette.AccentBlue else OpalPalette.TextSecondary)
                            if (padHeight >= 80.dp && !held && !swipeActive) {
                                OpalText(stringResource(if (prefs.touchSwipe && canSwipe) R.string.trackpad_hint_touch_swipe else R.string.trackpad_hint_wheel),
                                    fontSize = 11.sp, color = OpalPalette.TextMuted, textAlign = TextAlign.Center)
                                OpalText(stringResource(if (prefs.holdDrag) R.string.trackpad_hint_hold else R.string.trackpad_hint_double_hold),
                                    fontSize = 11.sp, color = OpalPalette.TextMuted, textAlign = TextAlign.Center)
                                if (padHeight >= 135.dp) OpalText(stringResource(if (prefs.trackpadRightClick && onMouseSecondary != null) R.string.trackpad_hint_two_finger_right else R.string.trackpad_hint_two_finger_back),
                                    fontSize = 11.sp, color = OpalPalette.TextMuted, textAlign = TextAlign.Center)
                            }
                        }
                    } else if (held || swipeActive) {
                        OpalText(stringResource(if (lockHeld) R.string.trackpad_drag_locked else R.string.trackpad_left_dragging),
                            color = Color(0xFF777777), fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
                    }
                }
            }
        }
    }
    if (dimmed) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            surface(Modifier.fillMaxSize(), true)
            Box(Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(8.dp)
                .clip(RoundedCornerShape(18.dp)).background(Color(0xFF151515))
                .pointerInput(Unit) { detectVerticalDragGestures { _, amount -> if (amount > 6f && dimmed) leaveDim() } }
                .clickable { leaveDim() }
                .padding(horizontal = 18.dp, vertical = 12.dp)) {
                OpalText(stringResource(R.string.trackpad_wake_toolbar), color = Color(0xFFAAAAAA), fontSize = 12.sp)
            }
        }
        return
    }
    val exitLabel = exitButtonLabel.ifBlank { stringResource(R.string.trackpad_exit_default) }
    val label = badgePrefix.ifBlank { stringResource(R.string.trackpad_badge_default) }
    val deck: @Composable () -> Unit = {
        TrackpadControlDeck(
            leftButtonHeld = held, rightButtonHeld = rightHeld, dragLockToggled = lockHeld,
            hostScreenOff = status.hostScreenOff,
            secondaryLabel = stringResource(if (prefs.trackpadRightClick && onMouseSecondary != null) R.string.air_mouse_right else R.string.trackpad_right_back),
            onLeftPressChange = { setOwner(PrimaryOwner.BUTTON, it) },
            onLeftCancel = { cancelOwner(PrimaryOwner.BUTTON) },
            onRightPressChange = { rightHeld = it },
            onRightClick = secondary,
            onToggleDragLock = { setOwner(PrimaryOwner.LOCK, !lockHeld) },
            onShowDesktop = {
                cleanup()
                BridgeClient.sceneFlow.value.visibleWindows.forEach { win ->
                    BridgeClient.sendWindowActionAsync(win.windowId, BridgeProtocol.WinAction.MINIMIZE)
                }
            },
            onToggleHostScreenPower = { cleanup(); toggleTrackpadHostScreenPower(ctx, screenOn = status.hostScreenOff) },
        )
    }
    val keyboard: @Composable () -> Unit = {
        if (imeVisible) TrackpadImeBar(imeDraft, { imeDraft = it }, {
            onCommitTextToFocusedWindow(imeDraft); imeDraft = ""
        }, onSendKeyTap)
    }
    OpalAmbientBackdrop(Modifier.fillMaxSize(), wallpaperPreset = wallpaperPreset) {
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            val landscape = maxWidth > maxHeight && maxWidth >= 440.dp
            val short = maxHeight < 330.dp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (short) 5.dp else 8.dp)) {
                if (settingsOpen) {
                    TrackpadSettingsPanel(
                        prefs = prefs, onPrefs = ::updatePrefs, sensitivity = sensitivity,
                        onSensitivity = { AppPrefs.setTrackpadSensitivity(ctx, it) },
                        uiScale = uiScale, onScale = { AppPrefs.setExternalUiScale(ctx, it) },
                        overscan = overscanPct, onOverscan = { AppPrefs.setExternalOverscanPct(ctx, it) },
                        showOverscan = showOverscanControl, wirelessDisplay = isWirelessDisplay,
                        mouseTarget = effectiveMouseTarget, mouseCount = status.connectedMouseCount,
                        canAutoEdge = canAutoEdge,
                        onMouseTarget = { selected ->
                            applyMouseTargetSelection(ctx, selected, externalDisplayId, mouseTarget)
                        },
                        canRescue = ready && externalSession.isPhysicalActive && externalSession.displayId == externalDisplayId,
                        rescueActive = rescueActive, rescueRestoring = rescueSession?.phase == ExternalInputRescue.Phase.RESTORING,
                        rescueSeconds = rescueSession?.remainingSeconds ?: 0, onRescue = { ExternalInputRescue.toggle(ctx) },
                        canSwipe = canSwipe, canRightClick = onMouseSecondary != null,
                        onBack = { settingsOpen = false },
                        onReset = { updatePrefs(TrackpadControlPreferences()); AppPrefs.setTrackpadSensitivity(ctx, AppPrefs.DEFAULT_TRACKPAD_SENSITIVITY) },
                        onDim = { settingsOpen = false; changeMode(TrackpadMode.TOUCHPAD); openDim() },
                        onConsole = { cleanup(); onOpenConsole() },
                        onLocal = if (allowSwitchToLocalDesktop) ({ cleanup(); onSwitchToLocalDesktop() }) else null,
                        exitLabel = exitLabel, onExit = { cleanup(); onExitExternal() },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    TrackpadTopBar(label, monitorSummary, ready, mode, createAirMouseTarget != null,
                        short = short && landscape, onMode = ::changeMode, onSettings = ::openSettings)
                    if (mode == TrackpadMode.AIR && airTarget != null) {
                        Box(Modifier.weight(1f)) {
                            AirMousePanel(airTarget, monitorSummary, onTrackpad = { changeMode(TrackpadMode.TOUCHPAD) },
                                onExit = { cleanup(); onExitExternal() }, embedded = true,
                                rightClick = prefs.airRightClick, hapticEnabled = prefs.airHaptic,
                                onBackAction = onSecondaryAction)
                        }
                    } else if (landscape) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            surface(Modifier.weight(1.7f).fillMaxHeight(), false)
                            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                deck()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OpalButton(stringResource(if (imeVisible) R.string.trackpad_hide_ime else R.string.trackpad_show_ime),
                                        modifier = Modifier.weight(1f), filled = imeVisible, compact = true,
                                        onClick = { imeVisible = !imeVisible })
                                    if (prefs.trackpadRightClick && onMouseSecondary != null) OpalButton(stringResource(R.string.trackpad_back_action), modifier = Modifier.weight(1f),
                                        filled = false, compact = true, onClick = { if (ready && !held && !swipeActive) onSecondaryAction() })
                                }
                                keyboard()
                            }
                        }
                    } else {
                        keyboard()
                        surface(Modifier.weight(1f).fillMaxWidth(), false)
                        if (!short || !imeVisible) deck()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OpalButton(stringResource(if (imeVisible) R.string.trackpad_hide_ime else R.string.trackpad_show_ime),
                                modifier = Modifier.weight(1f), compact = true, filled = imeVisible,
                                onClick = { imeVisible = !imeVisible })
                            if (prefs.trackpadRightClick && onMouseSecondary != null) OpalButton(stringResource(R.string.trackpad_back_action), modifier = Modifier.weight(1f),
                                compact = true, filled = false, onClick = { if (ready && !held && !swipeActive) onSecondaryAction() })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackpadImeBar(
    imeDraft: String,
    onDraftChange: (String) -> Unit,
    onCommitText: () -> Unit,
    onSendKeyTap: (Int, Int) -> Unit,
) {
    val imeShape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(imeShape)
            .background(OpalPalette.LiquidDockFill)
            .border(0.9.dp, OpalPalette.LiquidGlassRim, imeShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OpalTextInput(
                value = imeDraft,
                onValueChange = onDraftChange,
                placeholder = stringResource(R.string.trackpad_ime_placeholder),
                modifier = Modifier.weight(1f),
            )
            OpalButton(
                label = stringResource(R.string.trackpad_send_to_window),
                compact = true,
                enabled = imeDraft.isNotEmpty(),
                onClick = onCommitText,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val shortcutKeys = listOf(
                Triple("Enter", KeyEvent.KEYCODE_ENTER, 0),
                Triple(stringResource(R.string.trackpad_key_backspace), KeyEvent.KEYCODE_DEL, 0),
                Triple(stringResource(R.string.trackpad_key_space), KeyEvent.KEYCODE_SPACE, 0),
                Triple("Esc", KeyEvent.KEYCODE_ESCAPE, 0),
                Triple("Tab", KeyEvent.KEYCODE_TAB, 0),
                Triple("Ctrl+A", KeyEvent.KEYCODE_A, CTRL_META),
                Triple("Ctrl+C", KeyEvent.KEYCODE_C, CTRL_META),
                Triple("Ctrl+V", KeyEvent.KEYCODE_V, CTRL_META),
                Triple("↑", KeyEvent.KEYCODE_DPAD_UP, 0),
                Triple("↓", KeyEvent.KEYCODE_DPAD_DOWN, 0),
                Triple("←", KeyEvent.KEYCODE_DPAD_LEFT, 0),
                Triple("→", KeyEvent.KEYCODE_DPAD_RIGHT, 0),
                Triple("Home", KeyEvent.KEYCODE_HOME, 0),
            )
            shortcutKeys.forEach { (label, keyCode, meta) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(OpalPalette.ChipFill)
                        .border(0.6.dp, OpalPalette.BorderHairline, RoundedCornerShape(8.dp))
                        .clickable { onSendKeyTap(keyCode, meta) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    OpalText(text = label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

private fun toggleTrackpadHostScreenPower(ctx: Context, screenOn: Boolean) {
    BridgeClient.setHostScreenPowerAsync(screenOn) { ok ->
        val msg = when {
            !ok -> ctx.getString(R.string.toast_host_screen_unsupported)
            screenOn -> ctx.getString(R.string.toast_host_screen_on)
            else -> ctx.getString(R.string.toast_host_screen_off_hint)
        }
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }
}
