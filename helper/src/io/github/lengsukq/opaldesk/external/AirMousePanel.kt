package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalGlassSlider
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.liquidGlassSurface
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
internal fun AirMousePanel(
    target: AirMouseTarget,
    summary: String,
    onTrackpad: () -> Unit,
    onExit: () -> Unit,
    embedded: Boolean = false,
    rightClick: Boolean = true,
    hapticEnabled: Boolean = true,
    onBackAction: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = remember(ctx) { ctx.getSharedPreferences("opal_air_mouse", Context.MODE_PRIVATE) }
    val controller = remember(ctx, view) { AirMouseController(ctx, view) }
    var sensitivity by remember(prefs) { mutableFloatStateOf(prefs.getFloat("sensitivity",1f).takeIf { it.isFinite() }?.coerceIn(.5f,3f) ?: 1f) }
    var active by remember(target) { mutableStateOf(false) }
    var ready by remember(target) { mutableStateOf(target.isAvailable()) }
    var sensorFailed by remember(target) { mutableStateOf(false) }
    var primaryHeld by remember(target) { mutableStateOf(false) }
    var dragLocked by remember(target) { mutableStateOf(false) }
    val owners = remember(target) { TrackpadButtonOwners() }
    var stationaryOwner by remember(target) { mutableStateOf(0) }
    fun primary(owner: PrimaryOwner, down: Boolean) {
        if (down && (!active || !ready || stationaryOwner != 0)) return
        owners.set(owner, down)?.let(target::primary)
        primaryHeld = owners.holds(PrimaryOwner.BUTTON)
        dragLocked = owners.holds(PrimaryOwner.LOCK)
    }
    fun claimStationary(owner: Int): Boolean {
        if (!active || !ready || owners.pressed || stationaryOwner != 0) return false
        stationaryOwner = owner
        controller.beginStationaryGesture()
        return true
    }
    fun endStationary(owner: Int) {
        if (stationaryOwner == owner) {
            stationaryOwner = 0
            controller.endStationaryGesture()
        }
    }
    fun release() {
        controller.stop()
        target.cancel()
        owners.clear()
        stationaryOwner = 0
        active = false
        primaryHeld = false
        dragLocked = false
    }
    fun toggle() {
        if (active) release()
        else if (ready && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            controller.sensitivity = sensitivity
            active = controller.start { dx, dy ->
                if (target.isAvailable() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) target.move(dx,dy)
                else release()
            }
            sensorFailed = !active
        }
    }
    DisposableEffect(lifecycle, controller, target) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) release()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            controller.stop()
            target.cancel()
        }
    }
    LaunchedEffect(target) {
        while (true) {
            ready = target.isAvailable()
            if (!ready && (active || primaryHeld || dragLocked)) release()
            delay(250L)
        }
    }
    SideEffect { controller.sensitivity = sensitivity }
    val haptic = { if (hapticEnabled) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); Unit }
    val statusText = stringResource(when {
        !controller.available || sensorFailed -> R.string.air_mouse_unavailable
        !ready -> R.string.air_mouse_disconnected
        active -> R.string.air_mouse_active
        else -> R.string.air_mouse_paused
    })
    BoxWithConstraints(Modifier.fillMaxSize().then(if (embedded) Modifier else Modifier.systemBarsPadding().padding(14.dp))) {
        val wide = maxWidth >= 440.dp && maxWidth > maxHeight
        val short = maxHeight < 260.dp
        val mouse: @Composable (Modifier) -> Unit = { modifier ->
            Column(
                modifier.liquidGlassSurface(RoundedCornerShape(30.dp), OpalPalette.LiquidDockFill,
                    OpalPalette.LiquidGlassRim, elevation = 12.dp).padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AirMousePressKey(stringResource(R.string.air_mouse_left), active && ready && stationaryOwner == 0,
                        primaryHeld || dragLocked, Modifier.weight(1f).fillMaxHeight(),
                        onDown = {
                            if (stationaryOwner == 0) {
                                haptic(); controller.suppressClickMotion()
                                primary(PrimaryOwner.BUTTON, true)
                            }
                        },
                        onRelease = { cancelled ->
                            if (owners.holds(PrimaryOwner.BUTTON)) {
                                if (cancelled) release() else primary(PrimaryOwner.BUTTON, false)
                                controller.suppressClickMotion()
                            }
                        })
                    Box(Modifier.width(46.dp).fillMaxHeight()
                        .clip(RoundedCornerShape(22.dp)).background(OpalPalette.ChipFill)
                        .pointerInput(active, ready, target, primaryHeld, dragLocked) {
                            if (!active || !ready || primaryHeld || dragLocked) return@pointerInput
                            detectVerticalDragGestures(
                                onDragStart = { if (claimStationary(1)) haptic() },
                                onDragEnd = { endStationary(1) },
                                onDragCancel = { endStationary(1) },
                            ) { change, amount ->
                                change.consume()
                                if (stationaryOwner == 1) target.scroll(0f, (amount / 28f).coerceIn(-3f,3f))
                            }
                        }, contentAlignment = Alignment.Center) {
                        OpalText(stringResource(R.string.air_mouse_wheel), fontSize = 11.sp,
                            color = OpalPalette.TextSecondary, textAlign = TextAlign.Center)
                    }
                    AirMousePressKey(stringResource(if (rightClick) R.string.air_mouse_right else R.string.trackpad_back_action), active && ready && !primaryHeld && !dragLocked && stationaryOwner != 1,
                        false, Modifier.weight(1f).fillMaxHeight(),
                        onDown = { if (claimStationary(2)) haptic() },
                        onRelease = { cancelled ->
                            if (stationaryOwner == 2) {
                                endStationary(2)
                                if (!cancelled) { if (rightClick) target.secondary() else onBackAction() }
                            }
                        })
                }
                if (!short) OpalText(stringResource(R.string.air_mouse_hint), fontSize = 12.sp,
                    color = OpalPalette.TextSecondary, textAlign = TextAlign.Center)
            }
        }
        val controls: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OpalText(statusText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    color = if (active) OpalPalette.AccentEmerald else OpalPalette.TextSecondary)
                if (!short) OpalText(stringResource(if (active) R.string.air_mouse_active_hint else R.string.air_mouse_calibration_hint),
                    fontSize = 11.sp, color = OpalPalette.TextSecondary)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OpalButton(label = stringResource(if (active) R.string.air_mouse_pause else R.string.air_mouse_start),
                        modifier = Modifier.weight(1f), filled = !active, enabled = ready && controller.available, onClick = { toggle() })
                    OpalButton(label = stringResource(R.string.air_mouse_recenter), modifier = Modifier.weight(1f),
                        compact = true, filled = false, enabled = active && !owners.pressed && stationaryOwner == 0,
                        onClick = { controller.suppressClickMotion(); haptic() })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OpalText(stringResource(R.string.air_mouse_speed), fontSize = 12.sp, color = OpalPalette.TextSecondary)
                    OpalGlassSlider(sensitivity, .5f..3f, onCommit = {
                        sensitivity = it
                        prefs.edit().putFloat("sensitivity", it).apply()
                    }, modifier = Modifier.weight(1f), onDraft = { controller.sensitivity = it ?: sensitivity })
                    OpalText(String.format(Locale.US,"%.2f×",sensitivity), fontSize = 12.sp)
                }
                OpalButton(label = stringResource(if (dragLocked) R.string.trackpad_drag_locked else R.string.trackpad_drag_lock),
                    modifier = Modifier.fillMaxWidth(), compact = true, filled = dragLocked, enabled = active && ready && !primaryHeld && stationaryOwner == 0,
                    onClick = {
                        haptic()
                        controller.suppressClickMotion()
                        primary(PrimaryOwner.LOCK, !dragLocked)
                    })
                if (rightClick) OpalButton(label = stringResource(R.string.trackpad_back_action), modifier = Modifier.fillMaxWidth(),
                    compact = true, filled = false, enabled = active && ready && !primaryHeld && !dragLocked && stationaryOwner == 0,
                    onClick = { controller.suppressClickMotion(); haptic(); onBackAction() })
            }
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!embedded) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OpalButton(label = stringResource(R.string.air_mouse_back_trackpad), compact = true, filled = false,
                    onClick = { release(); onTrackpad() })
                Column(Modifier.weight(1f)) {
                    OpalText(stringResource(R.string.air_mouse_title), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    OpalText(summary, fontSize = 11.sp, color = OpalPalette.TextSecondary, maxLines = 1)
                }
                OpalButton(label = stringResource(R.string.trackpad_exit_default), compact = true, filled = false,
                    accent = OpalPalette.AccentDanger, onClick = { release(); onExit() })
            }
            if (wide) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    mouse(Modifier.weight(1.15f).fillMaxHeight())
                    controls(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()))
                }
            } else {
                mouse(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun AirMousePressKey(label: String, enabled: Boolean, held: Boolean, modifier: Modifier,
    onDown: () -> Unit, onRelease: (Boolean) -> Unit) {
    val down by rememberUpdatedState(onDown)
    val release by rememberUpdatedState(onRelease)
    var pressed by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(20.dp))
        .background(if (held || pressed) OpalPalette.AccentBlue.copy(alpha = .24f) else OpalPalette.ChipFill)
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                pressed = true
                down()
                var cancelled = true
                try {
                    cancelled = waitForUpOrCancellation()?.also { it.consume() } == null
                } finally {
                    pressed = false
                    release(cancelled)
                }
            }
        }, contentAlignment = Alignment.Center) {
        OpalText(label, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            color = if (enabled) OpalPalette.TextPrimary else OpalPalette.TextMuted)
    }
}
