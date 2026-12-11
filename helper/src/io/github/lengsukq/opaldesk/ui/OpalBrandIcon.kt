package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import io.github.lengsukq.opaldesk.R

/** Reuse the existing OpalDesk emblem at toolbar sizes, with light/dark theme tint. */
@Composable
internal fun OpalBrandIcon(modifier: Modifier = Modifier, tint: Color = OpalPalette.TextPrimary) {
    Image(
        painter = painterResource(R.drawable.ic_stat_opaldesk),
        contentDescription = "OpalDesk",
        modifier = modifier,
        colorFilter = ColorFilter.tint(tint),
    )
}
