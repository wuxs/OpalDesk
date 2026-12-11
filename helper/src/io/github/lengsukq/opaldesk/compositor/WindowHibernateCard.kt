package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import kotlin.math.roundToInt

/**
 * Pure JVM-testable timing policy for masking Android `VirtualDisplay.resize()` intermediate
 * frames (`BLASTSyncEngine` + `CompositionEngine.setProjection` old-bounds/new-content top-left
 * shrink + `ShellTransitions` `CHANGE` animation) behind the window's crisp pre-resize frame.
 */
internal object ResizeBridgePolicy {
    const val SHRINK_MIN_SETTLE_MS = 380L
    const val EXPAND_MIN_SETTLE_MS = 320L
    const val NO_ANIM_MIN_SETTLE_MS = 160L
    const val MAX_MIN_SETTLE_MS = 560L
    const val POST_SETTLE_FRAME_WAIT_MS = 160L
    const val FADE_OUT_MS = 85L

    fun computeMinSettleDelayMs(
        oldW: Int,
        oldH: Int,
        newW: Int,
        newH: Int,
        transitionAnimScale: Float,
    ): Long {
        if (oldW <= 0 || oldH <= 0 || newW <= 0 || newH <= 0) return 0L
        if (oldW == newW && oldH == newH) return 0L
        if (transitionAnimScale <= 0.01f) {
            return NO_ANIM_MIN_SETTLE_MS
        }
        val shrinking = newW < oldW || newH < oldH
        val base = if (shrinking) SHRINK_MIN_SETTLE_MS else EXPAND_MIN_SETTLE_MS
        val scaled = (base * transitionAnimScale.coerceIn(0.5f, 1.5f)).roundToInt().toLong()
        return scaled.coerceIn(NO_ANIM_MIN_SETTLE_MS, MAX_MIN_SETTLE_MS)
    }
}

internal fun readTransitionAnimationScale(ctx: Context): Float = try {
    Settings.Global.getFloat(ctx.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
} catch (_: Throwable) {
    1f
}

internal enum class WindowRestoreReadiness {
    WAITING_DISPLAY, WAITING_TASK, WAITING_FRAME, READY, TIMED_OUT, FRAME_UNVERIFIED;
    companion object {
        fun evaluate(display: Int, task: Int, frame: Boolean, timedOut: Boolean): WindowRestoreReadiness =
            when {
                display > 0 && task > 0 && frame -> READY
                timedOut && display > 0 && frame -> FRAME_UNVERIFIED
                timedOut -> TIMED_OUT
                display <= 0 -> WAITING_DISPLAY
                task <= 0 -> WAITING_TASK
                else -> WAITING_FRAME
            }
    }
}

@Composable
internal fun WindowWakeSnapshotOverlay(
    window: CompositorWindow,
    hibernateBitmap: Bitmap?,
    readiness: WindowRestoreReadiness = WindowRestoreReadiness.WAITING_FRAME,
    showSnapshot: Boolean = true,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val zh = ctx.resources.configuration.locales[0].language == "zh"
    val snap = hibernateBitmap ?: LiveWindowPreviewRegistry.getCachedPreview(window.windowId)
    if (showSnapshot && snap != null && !snap.isRecycled) {
        Image(
            bitmap = snap.asImageBitmap(),
            contentDescription = window.title,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = if (showSnapshot) Alignment.Center else Alignment.TopCenter) {
        val label = when (readiness) {
            WindowRestoreReadiness.WAITING_DISPLAY -> if (zh) "正在恢复窗口资源…" else "Restoring window resources…"
            WindowRestoreReadiness.WAITING_TASK -> if (zh) "正在确认应用任务…" else "Confirming app task…"
            WindowRestoreReadiness.TIMED_OUT -> if (zh) "恢复尚未确认 · 可从窗口菜单重试" else "Restore not confirmed · retry from window menu"
            else -> if (zh) "正在等待应用首帧…" else "Waiting for first frame…"
        }
        OpalText(label, fontSize = 12.sp, color = OpalPalette.TextPrimary,
            modifier = Modifier.background(OpalPalette.SolidPopoverFill, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp))
    }
}

@Composable
internal fun WindowHibernateCard(
    window: CompositorWindow,
    hibernateBitmap: Bitmap?,
) {
    val snap = hibernateBitmap
    if (snap != null && !snap.isRecycled) {
        Image(
            bitmap = snap.asImageBitmap(),
            contentDescription = window.title,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x66080A10))
            .clickable {
                BridgeClient.sendWindowActionAsync(window.windowId, BridgeProtocol.WinAction.WAKE)
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(OpalPalette.GlassSurface)
                    .border(1.dp, OpalPalette.BorderFocused, CircleShape)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                OpalText(
                    text = "后台快照休眠 · 点击立即唤醒",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpalPalette.TextPrimary,
                )
            }
            Spacer(Modifier.height(6.dp))
            OpalText(
                text = if (androidx.compose.ui.platform.LocalContext.current.resources.configuration.locales[0].language == "zh")
                    "已释放显示资源，点击尝试恢复应用任务" else "Display resources released. Click to restore the app task.",
                fontSize = 11.sp,
                color = OpalPalette.TextSecondary,
            )
        }
    }
}
