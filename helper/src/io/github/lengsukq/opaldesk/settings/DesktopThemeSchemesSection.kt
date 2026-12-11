package io.github.lengsukq.opaldesk.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.prefs.*
import io.github.lengsukq.opaldesk.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DesktopThemeSchemesSection(isZh: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val schemes by DesktopThemeSchemeStore.schemes.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun label(zh: String, en: String) = if (isZh) zh else en
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { DesktopThemeSchemeStore.hydrate(ctx) } }
    fun run(action: () -> Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { action() }.getOrDefault(false) }
            busy = false
            if (ok) { editing = null; deleting = null }
            Toast.makeText(ctx, if (ok) label("主题方案已更新", "Theme scheme updated") else label("无法完成操作", "Unable to update scheme"), Toast.LENGTH_SHORT).show()
        }
    }
    DexSettingsGroupCard(title = label("主题方案", "Theme schemes"), subtitle = label("保存配色、壁纸、图标与 Dock 材质", "Save colors, wallpaper, icons and Dock material")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            OpalText(text = "${schemes.size}/${DesktopThemeSchemeStore.LIMIT}", color = OpalPalette.TextSecondary, fontSize = 12.sp)
            OpalButton(label = label("+ 保存当前", "+ Save current"), compact = true, enabled = !busy && schemes.size < DesktopThemeSchemeStore.LIMIT, onClick = {
                editing = ""; draft = label("主题 ${schemes.size + 1}", "Theme ${schemes.size + 1}")
            })
        }
        AnimatedVisibility(visible = editing == "", enter = fadeIn(tween(140)) + expandVertically(tween(180)), exit = fadeOut(tween(100)) + shrinkVertically(tween(160))) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OpalTextInput(value = draft, onValueChange = { draft = it.take(60) }, placeholder = label("方案名称", "Scheme name"), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OpalButton(label = label("保存", "Save"), compact = true, enabled = !busy && draft.isNotBlank(), onClick = { val name = draft; run { DesktopThemeSchemeStore.save(ctx, name) } })
                    OpalButton(label = label("取消", "Cancel"), compact = true, filled = false, onClick = { editing = null })
                }
            }
        }
        if (schemes.isEmpty()) OpalText(text = label("暂无主题方案", "No saved themes"), color = OpalPalette.TextMuted, fontSize = 12.sp)
        schemes.forEach { scheme ->
            key(scheme.id) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(OpalPalette.ChipFill)
                    .border(.7.dp, OpalPalette.BorderHairline, RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Box(Modifier.size(48.dp, 36.dp).clip(RoundedCornerShape(8.dp))) {
                            WallpaperPreview(scheme.wallpaperPreset, scheme.themeMode == AppPrefs.THEME_DARK)
                            Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(12.dp).clip(RoundedCornerShape(50)).background(scheme.accent.color(scheme.themeMode == AppPrefs.THEME_DARK, scheme.wallpaperPreset)))
                        }
                        Column(Modifier.weight(1f)) {
                            OpalText(text = scheme.name, fontWeight = FontWeight.SemiBold, maxLines = 1, fontSize = 13.sp)
                            OpalText(text = if (scheme.customWallpaper) label("自定义壁纸", "Custom wallpaper") else label("内置壁纸", "Built-in wallpaper"), fontSize = 10.sp, color = OpalPalette.TextSecondary)
                        }
                        OpalButton(label = label("应用", "Apply"), compact = true, enabled = !busy, onClick = { run { DesktopThemeSchemeStore.apply(ctx, scheme.id) } })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OpalButton(label = label("重命名", "Rename"), compact = true, filled = false, enabled = !busy, onClick = { editing = scheme.id; draft = scheme.name })
                        OpalButton(label = label("删除", "Delete"), compact = true, filled = false, accent = OpalPalette.AccentDanger, enabled = !busy, onClick = { deleting = scheme.id })
                    }
                    AnimatedVisibility(editing == scheme.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            OpalTextInput(value = draft, onValueChange = { draft = it.take(60) }, placeholder = label("名称", "Name"), modifier = Modifier.fillMaxWidth())
                            OpalButton(label = label("确定", "Done"), compact = true, enabled = !busy && draft.isNotBlank(), onClick = { val name = draft; run { DesktopThemeSchemeStore.rename(ctx, scheme.id, name) } })
                        }
                    }
                    AnimatedVisibility(deleting == scheme.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            OpalText(text = label("删除此主题方案？当前桌面不会受影响。", "Delete this scheme? The current desktop is unaffected."), fontSize = 11.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OpalButton(label = label("确认删除", "Delete"), compact = true, accent = OpalPalette.AccentDanger, enabled = !busy, onClick = { run { DesktopThemeSchemeStore.remove(ctx, scheme.id) } })
                                OpalButton(label = label("取消", "Cancel"), compact = true, filled = false, onClick = { deleting = null })
                            }
                        }
                    }
                }
            }
        }
    }
}
