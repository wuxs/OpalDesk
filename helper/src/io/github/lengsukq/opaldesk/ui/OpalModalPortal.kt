package io.github.lengsukq.opaldesk.ui

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.external.MouseEdgeAutoController

/**
 * Pure JVM-testable modal hosting policy: prefers in-tree Compose overlays whenever a portal host
 * is present, and strictly forbids opening Android `TYPE_APPLICATION (2)` native `Dialog` windows
 * inside a secondary-display `Presentation` (`WindowContext` type `2037`) which triggers a fatal
 * `IllegalArgumentException: Window type mismatch` on Android 16/17+.
 */
internal object OpalModalWindowPolicy {
    fun shouldRenderViaNativeDialog(
        hasComposePortal: Boolean,
        isPresentationWindowContext: Boolean,
    ): Boolean = !hasComposePortal && !isPresentationWindowContext
}

internal class OpalModalPortalEntry(
    val modalKey: String,
    var dismissible: Boolean,
    var onDismissRequest: () -> Unit,
    var content: @Composable () -> Unit,
)

/**
 * In-tree Compose fullscreen modal portal used by [OpalConsoleScreen] and [OpalCompositorWorkspace]
 * so modals (Report Issue, Input Binding Recorder) render cleanly on both Display 0 and external
 * `Presentation` displays without spawning mismatched Android `Dialog` windows.
 */
class OpalModalPortalController internal constructor() {
    internal val entries = mutableStateListOf<OpalModalPortalEntry>()

    val hasOpenModal: Boolean
        get() = entries.isNotEmpty()

    fun dismissTop(): Boolean {
        val top = entries.lastOrNull() ?: return false
        if (top.dismissible) {
            top.onDismissRequest()
        }
        return true
    }

    internal fun upsert(
        modalKey: String,
        dismissible: Boolean,
        onDismissRequest: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        val idx = entries.indexOfFirst { it.modalKey == modalKey }
        if (idx >= 0) {
            val existing = entries[idx]
            existing.dismissible = dismissible
            existing.onDismissRequest = onDismissRequest
            existing.content = content
        } else {
            entries.add(OpalModalPortalEntry(modalKey, dismissible, onDismissRequest, content))
        }
    }

    internal fun remove(modalKey: String) {
        entries.removeAll { it.modalKey == modalKey }
    }
}

val LocalOpalModalPortal = staticCompositionLocalOf<OpalModalPortalController?> { null }

@Composable
fun ProvideOpalModalPortal(
    modifier: Modifier = Modifier,
    content: @Composable (OpalModalPortalController) -> Unit,
) {
    val controller = remember { OpalModalPortalController() }
    val backDispatcherOwner = LocalOnBackPressedDispatcherOwner.current
    val hasModal = controller.entries.isNotEmpty()

    if (backDispatcherOwner != null && hasModal) {
        DisposableEffect(backDispatcherOwner, controller) {
            val callback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    controller.dismissTop()
                }
            }
            backDispatcherOwner.onBackPressedDispatcher.addCallback(callback)
            onDispose { callback.remove() }
        }
    }

    CompositionLocalProvider(LocalOpalModalPortal provides controller) {
        Box(modifier = modifier) {
            content(controller)
            controller.entries.forEachIndexed { idx, entry ->
                key(entry.modalKey) {
                    Box(modifier = Modifier.matchParentSize().zIndex(20_000f + idx)) {
                        entry.content()
                    }
                }
            }
        }
    }
}

/**
 * Renders [content] into the nearest [LocalOpalModalPortal] when available (required inside
 * `ExternalMonitorPresentation` and shared across all workspaces), falling back to Android [Dialog]
 * only when mounted standalone outside a portal.
 */
@Composable
fun OpalPortalDialog(
    modalKey: String,
    dismissible: Boolean = true,
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    val portal = LocalOpalModalPortal.current
    if (portal != null) {
        val latestDismiss by rememberUpdatedState(onDismissRequest)
        val latestContent by rememberUpdatedState(content)
        val dismissCb: () -> Unit = { latestDismiss() }
        val renderCb: @Composable () -> Unit = { latestContent() }

        SideEffect {
            portal.upsert(modalKey, dismissible, dismissCb, renderCb)
        }
        DisposableEffect(portal, modalKey) {
            portal.upsert(modalKey, dismissible, dismissCb, renderCb)
            onDispose { portal.remove(modalKey) }
        }
    } else {
        Dialog(
            onDismissRequest = { if (dismissible) onDismissRequest() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = dismissible,
                dismissOnClickOutside = dismissible,
            ),
        ) {
            // This fallback owns a Dialog window. Compose's Dialog implements DialogWindowProvider,
            // and its decor view's parent chain exposes it, so we can install the same real
            // Window.Callback wrapper used everywhere else instead of guessing from Compose pointers.
            val dialogView = LocalView.current
            val dialogCtx = LocalContext.current
            DisposableEffect(dialogView) {
                val window = MouseEdgeAutoController.findDialogWindow(dialogView)
                MouseEdgeAutoController.installOnWindow(
                    window = window,
                    ctx = dialogCtx,
                    displayId = dialogView.display?.displayId ?: android.view.Display.DEFAULT_DISPLAY,
                    hostTag = "OpalPortalDialog",
                )
                onDispose { MouseEdgeAutoController.uninstallFromWindow(window) }
            }
            content()
        }
    }
}
