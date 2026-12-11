package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * A single gesture owns one draft and at most one commit. Cancellation never commits.
 * The policy has no Compose/Android dependencies, so gesture transaction rules can be tested.
 */
internal class SliderEditSession(private val initial: Float) {
    private var pending = initial
    private var open = true

    fun update(value: Float) {
        if (open && value.isFinite()) pending = value
    }

    fun finish(): Float? {
        if (!open) return null
        open = false
        return pending.takeUnless { it == initial }
    }

    fun cancel() { open = false }
}

/**
 * Commit-only slider. During a gesture the draft is read by the draw phase, not
 * layout or the surrounding settings screen. Optional draft observers must stay
 * local to the control (e.g. its numeric label), never apply settings.
 */
@Composable
fun OpalGlassSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onDraft: ((Float?) -> Unit)? = null,
) {
    val colors = LocalOpalColors.current
    val currentValue = rememberUpdatedState(value)
    val currentCommit = rememberUpdatedState(onCommit)
    val currentDraft = rememberUpdatedState(onDraft)
    val gestureDraft = remember { mutableStateOf<Float?>(null) }
    val start = valueRange.start
    val end = valueRange.endInclusive
    val span = end - start

    fun bounded(v: Float): Float = if (v.isFinite()) v.coerceIn(start, end) else start

    Box(
        modifier = modifier
            .height(30.dp)
            .drawBehind {
                val radius = minOf(10.dp.toPx(), size.width / 2f, size.height / 2f)
                val travel = (size.width - 2f * radius).coerceAtLeast(0f)
                val fraction = if (span > 0f) (bounded(gestureDraft.value ?: currentValue.value) - start) / span else 0f
                val x = radius + travel * fraction
                val h = minOf(6.dp.toPx(), size.height)
                val y = (size.height - h) / 2f
                drawRoundRect(colors.segmentedTrack, Offset(0f, y), Size(size.width, h), CornerRadius(h / 2f))
                if (fraction > 0f) drawRoundRect(colors.accentBlue, Offset(0f, y), Size(x, h), CornerRadius(h / 2f))
                drawCircle(Color.Black.copy(alpha = .12f), radius, Offset(x, size.height / 2f + 1.dp.toPx()))
                drawCircle(Color(0x300F172A), radius, Offset(x, size.height / 2f))
                drawCircle(Color.White, (radius - .5.dp.toPx()).coerceAtLeast(0f), Offset(x, size.height / 2f))
            }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(bounded(currentValue.value), valueRange)
                setProgress { next ->
                    val safe = bounded(next)
                    if (safe != bounded(currentValue.value)) {
                        currentCommit.value(safe)
                        true
                    } else false
                }
            }
            .pointerInput(start, end) {
                if (span <= 0f) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val initial = bounded(currentValue.value)
                    val session = SliderEditSession(initial)
                    val initialSize = size
                    val thumb = minOf(10.dp.toPx(), size.width / 2f)
                    val travel = (size.width - 2f * thumb).coerceAtLeast(1f)
                    fun update(x: Float) {
                        val v = start + ((x - thumb) / travel).coerceIn(0f, 1f) * span
                        session.update(v)
                        if (gestureDraft.value != v) {
                            gestureDraft.value = v
                            currentDraft.value?.invoke(v)
                        }
                    }
                    var dragging = false
                    val slop = viewConfiguration.touchSlop
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (size != initialSize || bounded(currentValue.value) != initial) break
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                            val dx = abs(change.position.x - down.position.x)
                            val dy = abs(change.position.y - down.position.y)
                            if (!dragging && dy > slop && dy > dx) break
                            if (!change.pressed) {
                                if (dragging || (dx <= slop && dy <= slop)) {
                                    update(change.position.x)
                                    change.consume()
                                    session.finish()?.let { currentCommit.value(it) }
                                }
                                break
                            }
                            if (!dragging && dx > slop && dx >= dy) dragging = true
                            if (dragging) {
                                change.consume()
                                update(change.position.x)
                            }
                        }
                    } finally {
                        session.cancel()
                        gestureDraft.value = null
                        currentDraft.value?.invoke(null)
                    }
                }
            },
    )
}
