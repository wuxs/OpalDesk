package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

internal enum class BuiltinDesktopShortcut(val placementKey: String) {
    DEX_SETTINGS("builtin_dex_settings"), GUIDE("builtin_guide")
}

internal data class SpotlightDragItem(val appKey: String, val title: String, val icon: ImageBitmap?, val start: Offset, val position: Offset, val builtin: BuiltinDesktopShortcut? = null)
@Stable
internal class SpotlightDragController {
    var item by mutableStateOf<SpotlightDragItem?>(null)
        private set
    var settling by mutableStateOf(false)
    var sourceBounds by mutableStateOf<Rect?>(null)
    var onDrop: (SpotlightDragItem) -> Unit = {}
    var settlingBuiltin by mutableStateOf(false)
    val isTransferActive: Boolean get() = item?.let { it.builtin == null } ?: (settling && !settlingBuiltin)
    fun start(key: String, title: String, icon: ImageBitmap?, position: Offset, builtin: BuiltinDesktopShortcut? = null) {
        if (settling) return
        item = SpotlightDragItem(key, title, icon, position, position, builtin)
    }
    fun move(position: Offset) { item = item?.copy(position = position) }
    fun end(position: Offset) {
        val value = item?.copy(position = position)
        item = null
        if (value != null) onDrop(value)
    }
    fun cancel() { item = null }
}
internal val LocalSpotlightDrag = staticCompositionLocalOf<SpotlightDragController?> { null }
internal val LocalDockShortcutDrag = staticCompositionLocalOf<SpotlightDragController?> { null }
internal val LocalDesktopShortcutDrag = staticCompositionLocalOf<SpotlightDragController?> { null }

internal enum class ShortcutPressDecision { WAIT, TAP, DRAG, CANCEL }

/** The source owns the down/up pair; a competing scroll may consume movement, never launch. */
internal object ShortcutPressPolicy {
    fun classify(pressed: Boolean, consumed: Boolean, distance: Float, slop: Float,
                 immediateDrag: Boolean, multiplePointers: Boolean = false): ShortcutPressDecision = when {
        multiplePointers || consumed -> ShortcutPressDecision.CANCEL
        distance > slop -> if (pressed && immediateDrag) ShortcutPressDecision.DRAG else ShortcutPressDecision.CANCEL
        !pressed -> ShortcutPressDecision.TAP
        else -> ShortcutPressDecision.WAIT
    }
}

/** Tap launches, a held primary pointer lifts a shortcut; secondary click is optional. */
@Composable
internal fun Modifier.spotlightDragGesture(key: String, title: String, icon: ImageBitmap?, controller: SpotlightDragController, onSecondaryTap: ((Offset) -> Unit)? = null, immediateDrag: Boolean = false, builtin: BuiltinDesktopShortcut? = null, onTap: () -> Unit): Modifier {
    val origin = remember { mutableStateOf(Offset.Zero) }
    val latestIcon by rememberUpdatedState(icon)
    val latestTap by rememberUpdatedState(onTap)
    val latestSecondaryTap by rememberUpdatedState(onSecondaryTap)
    val latestTitle by rememberUpdatedState(title)
    return this.onGloballyPositioned { origin.value = it.positionInRoot() }.pointerInput(key, controller, immediateDrag, builtin) {
        awaitEachGesture {
            // Claim the press in Main before ancestor panel/background tap detectors can
            // also claim it and consume the eventual release. This is essential for
            // ordinary taps in Spotlight, floating Dock and the desktop grid.
            val down = awaitFirstDown(requireUnconsumed = true)
            if (currentEvent.buttons.isSecondaryPressed) {
                down.consume()
                latestSecondaryTap?.invoke(origin.value + down.position)
                while (currentEvent.changes.any { it.pressed }) {
                    awaitPointerEvent().changes.forEach { it.consume() }
                }
                return@awaitEachGesture
            }
            if (currentEvent.buttons.isTertiaryPressed || currentEvent.buttons.isBackPressed || currentEvent.buttons.isForwardPressed) {
                down.consume()
                return@awaitEachGesture
            }
            down.consume()
            val first = down.position
            var last = first
            val decision = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull ShortcutPressDecision.CANCEL
                    last = change.position
                    val next = ShortcutPressPolicy.classify(
                        pressed = change.pressed, consumed = change.isConsumed,
                        distance = (last - first).getDistance(), slop = viewConfiguration.touchSlop,
                        immediateDrag = immediateDrag || down.type == PointerType.Mouse, multiplePointers = event.changes.count { it.pressed } > 1,
                    )
                    if (next != ShortcutPressDecision.WAIT) {
                        if (next == ShortcutPressDecision.TAP || next == ShortcutPressDecision.DRAG) change.consume()
                        return@withTimeoutOrNull next
                    }
                    // A scrolling ancestor may claim movement later in this same event.
                    val final = awaitPointerEvent(PointerEventPass.Final)
                    if (final.changes.any { it.id == down.id && it.isConsumed }) return@withTimeoutOrNull ShortcutPressDecision.CANCEL
                }
                @Suppress("UNREACHABLE_CODE")
                ShortcutPressDecision.CANCEL
            }
            if (decision == ShortcutPressDecision.TAP) latestTap()
            else if (decision == null || decision == ShortcutPressDecision.DRAG) {
                val held = currentEvent.changes.firstOrNull { it.id == down.id && it.pressed } ?: return@awaitEachGesture
                held.consume()
                controller.start(key, latestTitle, latestIcon, origin.value + first, builtin)
                controller.move(origin.value + last)
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                        val position = origin.value + change.position
                        change.consume()
                        if (!change.pressed) { controller.end(position); break }
                        controller.move(position)
                    }
                } finally { controller.cancel() }
            }
        }
    }
}
