package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Shared rounded visual language for controls and nested desktop surfaces. */
internal object OpalShapes {
    val compactRadius = 16.dp
    val controlRadius = 20.dp
    val cardRadius = 24.dp
    val panelRadius = 28.dp
    val windowRadius = 22.dp
    val capsule = CircleShape
    val compact = RoundedCornerShape(compactRadius)
    val control = RoundedCornerShape(controlRadius)
    val card = RoundedCornerShape(cardRadius)
    val panel = RoundedCornerShape(panelRadius)
    val window = RoundedCornerShape(windowRadius)
}
