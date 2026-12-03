package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.hardware.display.DisplayManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.lengsukq.opaldesk.prefs.AppPrefs

/**
 * Live, reconciled display arrangement shared by the Settings preview card and the opt-in
 * workspace edge hint.
 *
 * Reading lives here instead of the card so both surfaces observe the same
 * [DisplayManager.DisplayListener] and the same [DisplayArrangementPolicy.reconcile] result; a
 * hotplug therefore invalidates both the preview and any workspace hint at the same time.
 */
internal fun readConnectedArrangementDisplays(ctx: Context): List<ArrangedDisplay> {
    val manager = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return emptyList()
    return manager.displays
        .mapNotNull { display ->
            val eligible = DisplayArrangementPolicy.isArrangementEligible(
                displayId = display.displayId,
                name = display.name,
                flags = display.flags,
                state = display.state,
                isValid = display.isValid,
            )
            if (!eligible) return@mapNotNull null

            val mode = display.mode
            val oriented = DisplayArrangementPolicy.orientedDisplaySize(
                widthPx = mode?.physicalWidth?.takeIf { it > 0 } ?: 1920,
                heightPx = mode?.physicalHeight?.takeIf { it > 0 } ?: 1080,
                rotationDegrees = display.rotation * 90,
            )
            ArrangedDisplay(
                displayId = display.displayId,
                widthPx = oriented.first,
                heightPx = oriented.second,
                label = display.name?.takeIf { it.isNotBlank() } ?: "Display ${display.displayId}",
            )
        }
        .sortedBy { it.displayId }
}

/** Connected displays that participate in the saved arrangement, refreshed on every hotplug. */
@Composable
internal fun rememberConnectedArrangementDisplays(): List<ArrangedDisplay> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var displays by remember(ctx) { mutableStateOf(readConnectedArrangementDisplays(ctx)) }
    DisposableEffect(ctx) {
        val manager = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                displays = readConnectedArrangementDisplays(ctx)
            }

            override fun onDisplayRemoved(displayId: Int) {
                displays = readConnectedArrangementDisplays(ctx)
            }

            override fun onDisplayChanged(displayId: Int) {
                displays = readConnectedArrangementDisplays(ctx)
            }
        }
        manager?.registerDisplayListener(listener, null)
        onDispose { manager?.unregisterDisplayListener(listener) }
    }
    return displays
}

/**
 * Saved arrangement reconciled with the displays connected right now.
 *
 * Display sizes always come from the live hardware; only the saved relative positions are restored.
 * An empty saved layout still yields the deterministic left-to-right default, which keeps the
 * prototype usable before the user ever edits the arrangement.
 */
@Composable
internal fun rememberDisplayArrangementLayout(): List<ArrangedDisplay> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(ctx) { AppPrefs.hydrateFlows(ctx) }
    val saved by AppPrefs.displayArrangementFlow.collectAsState()
    val connected = rememberConnectedArrangementDisplays()
    return remember(saved, connected) {
        if (connected.isEmpty()) emptyList() else DisplayArrangementPolicy.reconcile(saved, connected)
    }
}
