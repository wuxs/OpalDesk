package io.github.lengsukq.opaldesk.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BuildConfig
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.compositor.AppCatalogRepository
import io.github.lengsukq.opaldesk.guide.OpalGuidePolicy
import io.github.lengsukq.opaldesk.ui.OpalBrandIcon
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalShapes
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.openAllowedGuideUrl
import kotlinx.coroutines.delay

@Composable
internal fun DexAboutSettingsSection() {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    val logo = remember(context) { AppCatalogRepository.getAppIcon(context, context.packageName) }
    val hero = OpalShapes.panel
    val iconShape = RoundedCornerShape(16.dp)
    // The settings window already supplies backdrop glass and the page transition. Only draw a static tint here.
    Column(
        modifier = Modifier.fillMaxWidth().clip(hero)
            .background(OpalPalette.GlassSurface)
            .background(Brush.linearGradient(listOf(
                OpalPalette.AccentBlue.copy(alpha = if (OpalPalette.isDark) .15f else .10f),
                OpalPalette.AccentCyan.copy(alpha = .035f),
            )))
            .border(.8.dp, OpalPalette.LiquidGlassRim, hero)
            .padding(horizontal = 18.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(56.dp).clip(iconShape), contentAlignment = Alignment.Center) {
            if (logo != null) Image(bitmap = logo, contentDescription = null, modifier = Modifier.fillMaxSize())
            else OpalBrandIcon(Modifier.size(36.dp))
        }
        OpalText(appName, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        OpalText(stringResource(R.string.dex_about_tagline), fontSize = 13.sp,
            color = OpalPalette.TextSecondary, textAlign = TextAlign.Center)
    }
    DexAboutDeviceCard()
    DexSettingsGroupCard(stringResource(R.string.dex_about_software), contentPadding = PaddingValues(16.dp)) {
        // Use this Android host variant, not the companion receiver or the bridge protocol version.
        AboutValueRow(stringResource(R.string.dex_about_version), BuildConfig.VERSION_NAME)
        DexSettingsDivider()
        AboutValueRow(stringResource(R.string.dex_about_build), BuildConfig.VERSION_CODE.toString())
    }
    val repo = OpalGuidePolicy.GITHUB_REPO_URL
    var copyNotice by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(copyNotice) {
        if (copyNotice != null) { delay(2200L); copyNotice = null }
    }
    DexSettingsGroupCard(stringResource(R.string.dex_about_repo), contentPadding = PaddingValues(16.dp)) {
        OpalText(repo.removePrefix("https://"), fontSize = 14.sp, color = OpalPalette.TextPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OpalButton(label = stringResource(R.string.dex_about_open), onClick = { openAllowedGuideUrl(context, repo) })
            OpalButton(label = stringResource(R.string.dex_about_copy), filled = false, onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                copyNotice = try {
                    if (clipboard == null) R.string.dex_about_copy_failed
                    else {
                        clipboard.setPrimaryClip(ClipData.newPlainText(appName, repo))
                        R.string.dex_about_copied
                    }
                } catch (_: SecurityException) { R.string.dex_about_copy_failed }
            })
        }
        copyNotice?.let { message ->
            OpalText(stringResource(message), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = OpalPalette.TextSecondary, fontSize = 12.sp)
        }
    }
}

// These are model-family and OS fields from the host only. Never read device/account identifiers.
internal fun aboutReportedValue(raw: String?): String? =
    raw?.trim()?.takeUnless { it.isEmpty() || it.equals("unknown", ignoreCase = true) }

internal data class AboutDisplayPixels(val width: Int, val height: Int)

internal fun verifiedAboutDesktopPixels(displayId: Int, contextDisplayId: Int, width: Int, height: Int,
                                       maxWidth: Int, maxHeight: Int): AboutDisplayPixels? =
    if (displayId > Display.DEFAULT_DISPLAY && contextDisplayId == displayId && width > 0 && height > 0 &&
        width == maxWidth && height == maxHeight) AboutDisplayPixels(width, height) else null

private fun verifiedDesktopPixels(root: View): AboutDisplayPixels? {
    val display = root.display ?: return null
    if (!root.isAttachedToWindow || !display.isValid || display.displayId <= Display.DEFAULT_DISPLAY) return null
    // Use the visual context of the actual window, never application/default-display metrics or a cast preset.
    return try {
        val context = root.context
        val id = context.display?.displayId ?: return null
        val bounds = context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds ?: return null
        verifiedAboutDesktopPixels(display.displayId, id, root.width, root.height, bounds.width(), bounds.height())
    } catch (_: UnsupportedOperationException) { null }
      catch (_: IllegalStateException) { null }
      catch (_: WindowManager.InvalidDisplayException) { null }
}

@Composable
private fun DexAboutDeviceCard() {
    val brand = aboutReportedValue(Build.BRAND) ?: aboutReportedValue(Build.MANUFACTURER)
    val model = aboutReportedValue(Build.MODEL)
    val release = aboutReportedValue(Build.VERSION.RELEASE)
    val android = if (release != null) stringResource(R.string.dex_about_android_with_api, release, Build.VERSION.SDK_INT)
                  else stringResource(R.string.dex_about_api, Build.VERSION.SDK_INT)
    val root = LocalView.current.rootView
    val config = LocalConfiguration.current
    var pixels by remember(root, config) { mutableStateOf<AboutDisplayPixels?>(null) }
    DisposableEffect(root, config) {
        fun refresh() { pixels = verifiedDesktopPixels(root) }
        refresh()
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refresh() }
        root.addOnLayoutChangeListener(listener)
        onDispose { root.removeOnLayoutChangeListener(listener) }
    }
    DexSettingsGroupCard(stringResource(R.string.dex_about_device),
        subtitle = stringResource(R.string.dex_about_device_hint), contentPadding = PaddingValues(16.dp)) {
        brand?.let {
            AboutValueRow(stringResource(R.string.dex_about_brand), it)
            DexSettingsDivider()
        }
        model?.let {
            AboutValueRow(stringResource(R.string.dex_about_model), it)
            DexSettingsDivider()
        }
        AboutValueRow(stringResource(R.string.dex_about_android), android)
        pixels?.let {
            DexSettingsDivider()
            AboutValueRow(stringResource(R.string.dex_about_display),
                stringResource(R.string.dex_about_pixels, it.width, it.height))
        }
    }
}

@Composable
private fun AboutValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        OpalText(label, Modifier.weight(1f), color = OpalPalette.TextSecondary, fontSize = 13.sp)
        OpalText(value, Modifier.weight(1f), textAlign = TextAlign.End, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
