package io.github.lengsukq.opaldesk.bar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.compositor.SystemTrayInfo
import io.github.lengsukq.opaldesk.ui.OpalPalette

@Composable
internal fun TrayNetworkGlyph(tray: SystemTrayInfo) {
    if (!tray.wifiConnected && !tray.ethernetConnected && !tray.wifiEnabled) return
    val color = OpalPalette.TextPrimary
    Canvas(Modifier.size(15.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.3.dp.toPx()
        if (tray.ethernetConnected && !tray.wifiConnected) {
            drawRect(color, Offset(w*.14f,h*.2f), Size(w*.72f,h*.60f), style = Stroke(sw))
            for (x in 1..3) drawLine(color, Offset(w*(.25f+x*.125f),h*.24f), Offset(w*(.25f+x*.125f),h*.46f), sw, StrokeCap.Round)
        } else {
            val level = if (!tray.wifiConnected) 0 else if (tray.wifiSignalLevel < 0) 3 else tray.wifiSignalLevel
            // Center the drawn silhouette, not the center of its invisible circle.
            val dotRadius = w * .065f
            val outerRadius = w * .49f
            val tipY = (h + outerRadius + sw / 2 - dotRadius) / 2
            for (i in 1..3) {
                val r = w*(.13f + i*.12f)
                drawArc(color.copy(alpha = if (i <= level) 1f else .22f), 225f, 90f, false,
                    Offset(w/2-r,tipY-r), Size(r*2,r*2), style = Stroke(sw, cap = StrokeCap.Round))
            }
            drawCircle(color.copy(alpha = if (tray.wifiConnected) 1f else .45f), dotRadius, Offset(w*.5f,tipY))
        }
    }
}
