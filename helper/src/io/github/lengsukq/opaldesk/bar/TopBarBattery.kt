package io.github.lengsukq.opaldesk.bar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText

@Composable
internal fun TopBarBattery(pct: Int, charging: Boolean, display: BatteryDisplay) {
    val valid = pct in 0..100
    val color = when {
        charging -> OpalPalette.AccentEmerald
        valid && pct <= 15 -> OpalPalette.AccentDanger
        else -> OpalPalette.TextPrimary
    }
    val label = if (valid) "$pct%" else "—"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (display != BatteryDisplay.PERCENT) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(width = if (display == BatteryDisplay.INSIDE) 32.dp else 21.dp, height = 14.dp)) {
                    val w = size.width; val h = size.height
                    drawRoundRect(color, Offset(w*.04f,h*.12f), Size(w*.85f,h*.76f), CornerRadius(2.dp.toPx()), style = Stroke(1.dp.toPx()))
                    drawRoundRect(color, Offset(w*.92f,h*.34f), Size(w*.07f,h*.32f), CornerRadius(1.dp.toPx()))
                    if (valid) drawRoundRect(color.copy(alpha = if (display == BatteryDisplay.INSIDE) .24f else .85f),
                        Offset(w*.10f,h*.24f), Size(w*.73f*pct/100f,h*.52f), CornerRadius(1.dp.toPx()))
                }
                if (display == BatteryDisplay.INSIDE) OpalText(if (valid) pct.toString() else "—", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
            }
        }
        if (charging) OpalText("⚡", fontSize = 10.sp, color = color, maxLines = 1)
        if (display == BatteryDisplay.PERCENT || display == BatteryDisplay.OUTSIDE)
            OpalText(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = color, maxLines = 1)
    }
}
