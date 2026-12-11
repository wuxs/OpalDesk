package io.github.lengsukq.opaldesk.compositor

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import io.github.lengsukq.opaldesk.R

/** Owned by the entire panel, not a tab. Never carry a screenshot across a reopen. */
internal class PendingDesktopShot {
    private var request: (() -> Unit)? = null
    fun arm(action: () -> Unit) { request = action }
    fun visibleAgain() { request = null }
    fun consume(open: Boolean): (() -> Unit)? {
        val action = request
        request = null
        return if (open) null else action
    }
}

@Composable
internal fun rememberAfterControlCenterExit(isOpen: () -> Boolean): (() -> Unit) -> Unit {
    val ctx = LocalContext.current
    val window = LocalDesktopCaptureWindow.current ?: ControlCenterActions.findActivity(ctx)?.window
    val decor = window?.decorView
    val owner = remember(decor) { PendingDesktopShot() }
    val currentOpen by rememberUpdatedState(isOpen)
    if (isOpen()) SideEffect {
        owner.visibleAgain()
        decor?.setTag(R.id.desktop_shot_owner, owner)
    }
    DisposableEffect(decor) {
        onDispose {
            val request = owner.consume(currentOpen())
            if (request != null) {
                if (decor?.isAttachedToWindow == true) {
                    // One frame removes the panel; the following frame can copy the clean desktop.
                    decor.postOnAnimation {
                        if (decor.isAttachedToWindow) decor.postOnAnimation {
                            if (decor.isAttachedToWindow && !currentOpen() &&
                                decor.getTag(R.id.desktop_shot_owner) === owner) request()
                        }
                    }
                } else Toast.makeText(ctx.applicationContext, R.string.region_shot_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }
    return owner::arm
}
