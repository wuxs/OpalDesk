package io.github.lengsukq.opaldesk.widgets

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.ui.LocalOpalColors
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal object TallyCounter {
    const val MAX = 9999
    fun changed(value: Int, delta: Int): Int =
        (value.coerceIn(0, MAX).toLong() + delta).coerceIn(0, MAX.toLong()).toInt()

    private const val KEY = "value"
    private val value = MutableStateFlow(0)
    private var initialized = false
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("opaldesk_widget_tally", Context.MODE_PRIVATE)

    @Synchronized fun observe(ctx: Context): StateFlow<Int> {
        if (!initialized) {
            value.value = prefs(ctx).getInt(KEY, 0).coerceIn(0, MAX)
            initialized = true
        }
        return value
    }

    @Synchronized fun adjust(ctx: Context, delta: Int) {
        val before = observe(ctx).value
        val next = changed(before, delta)
        if (before != next) {
            prefs(ctx).edit().putInt(KEY, next).apply()
            value.value = next
        }
    }
}

@Composable
internal fun DockTallyBody(vertical: Boolean, isZh: Boolean, interactive: Boolean, optionIndex: Int) {
    val ctx = LocalContext.current
    // The store preview neither opens preferences nor accepts clicks.
    val value = if (interactive) remember(ctx) { TallyCounter.observe(ctx) }.collectAsState().value else 12
    val step = if (optionIndex == 1) 5 else 1
    val control: @Composable (Boolean) -> Unit = { add ->
        val colors = LocalOpalColors.current
        val enabled = if (add) value < TallyCounter.MAX else value > 0
        val desc = if (isZh) (if (add) "增加" else "减少") + step else (if (add) "Add " else "Subtract ") + step
        Box(
            Modifier.size(30.dp).clip(CircleShape)
                .background(if (add) colors.accentEmerald.copy(alpha = .18f) else colors.chipFill)
                .then(if (interactive) Modifier.semantics { contentDescription = desc }
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = desc) {
                        TallyCounter.adjust(ctx, if (add) step else -step)
                    } else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            OpalText(if (add) "+" else "−", fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                color = if (enabled) colors.textPrimary else colors.textMuted, maxLines = 1)
        }
    }
    val number: @Composable () -> Unit = {
        OpalText(value.toString(), modifier = Modifier.semantics {
            contentDescription = if (isZh) "当前计数：$value" else "Tally: $value"
        }, fontSize = if (value >= 1000) 13.sp else 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
    if (vertical) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        control(true); number(); control(false)
    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        control(false); number(); control(true)
    }
}

@Composable
internal fun TallyResetRow(isZh: Boolean) {
    val ctx = LocalContext.current
    val value by remember(ctx) { TallyCounter.observe(ctx) }.collectAsState()
    var confirming by remember { mutableStateOf(false) }
    if (value == 0) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OpalButton(label = if (confirming) (if (isZh) "确认清零" else "Confirm reset")
            else (if (isZh) "清零 · $value" else "Reset · $value"),
            compact = true, filled = false, onClick = {
                if (confirming) { TallyCounter.adjust(ctx, -TallyCounter.MAX); confirming = false }
                else confirming = true
            })
        if (confirming) OpalButton(label = if (isZh) "取消" else "Cancel", compact = true,
            filled = false, onClick = { confirming = false })
    }
}
