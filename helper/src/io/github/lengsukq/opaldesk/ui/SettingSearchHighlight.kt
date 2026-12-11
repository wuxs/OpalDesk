package io.github.lengsukq.opaldesk.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal data class SettingSearchTarget(val title: String, val sequence: Long)
internal val LocalSettingSearchTarget = compositionLocalOf<SettingSearchTarget?> { null }

/** Scoped to the settings detail pane; other desktop text keeps its existing layout. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.settingSearchHighlight(text: String): Modifier {
    val target = LocalSettingSearchTarget.current
    if (target == null || target.title != text) return this
    val requester = remember { BringIntoViewRequester() }
    var emphasized by remember(target) { mutableStateOf(false) }
    val fill by animateColorAsState(if (emphasized) OpalPalette.AccentBlue.copy(alpha = .22f) else Color.Transparent, tween(220), label = "settingHighlight")
    LaunchedEffect(target) {
        delay(90)
        emphasized = true
        requester.bringIntoView()
        delay(1800)
        emphasized = false
    }
    return bringIntoViewRequester(requester).background(fill, RoundedCornerShape(5.dp))
}
