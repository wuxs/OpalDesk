package io.github.lengsukq.opaldesk.settings

import io.github.lengsukq.opaldesk.prefs.DesktopThemePrefs
import io.github.lengsukq.opaldesk.prefs.DesktopThemeConfig
import io.github.lengsukq.opaldesk.prefs.DesktopAccent
import io.github.lengsukq.opaldesk.prefs.DesktopIconStyle
import io.github.lengsukq.opaldesk.compositor.StageSnapPolicy
import org.junit.Assert.*
import org.junit.Test

class DesktopPersonalizationPolicyTest {
    @Test fun existingDefaultsRemainUnchanged() {
        val config = DesktopThemeConfig()
        assertEquals(DesktopAccent.DEFAULT, config.accent)
        assertEquals(DesktopIconStyle.NATIVE, config.iconStyle)
        assertEquals(1f, config.localUiScale, 0.0001f)
        assertFalse(config.desktopGestures)
        assertFalse(config.externalNavigationGestures)
        assertFalse(config.externalFourFingerExit)
        assertEquals(8, config.externalNavigationEdgeDp)
    }

    @Test fun consolidatedSettingsSearchPointsToTheirSingleDesktopCategory() {
        val restore = DexSettingsSearchIndex.search("自动恢复桌面布局")
        assertEquals(1, restore.size)
        assertEquals(DexSettingsCategory.APPEARANCE, restore.single().category)
        assertEquals(DexSettingsCategory.DOCK, DexSettingsSearchIndex.search("显示顶部菜单栏").single().category)
        assertEquals(DexSettingsCategory.DOCK, DexSettingsSearchIndex.search("显示 Dock 栏").first().category)
        assertEquals(DexSettingsCategory.DISPLAY_CAST, DexSettingsSearchIndex.search("打开应用自动进入 DeX 模式").single().category)
        assertTrue(DexSettingsSearchIndex.search("启动时自动恢复布局").isEmpty())
        assertTrue(DexSettingsSearchIndex.search("连接外接屏自动进入 DeX").isEmpty())
        assertEquals(DexSettingsCategory.INPUT_IME, DexSettingsSearchIndex.search("原生外设路由").single().category)
        assertEquals(DexSettingsCategory.INPUT_IME, DexSettingsSearchIndex.search("外接屏导航手势").single().category)
    }

    @Test fun scaleIsBoundedAndNonFiniteValuesFallBack() {
        assertEquals(.5f, DesktopThemePrefs.sanitizeScale(.1f), .0001f)
        assertEquals(2.5f, DesktopThemePrefs.sanitizeScale(10f), .0001f)
        assertEquals(1f, DesktopThemePrefs.sanitizeScale(Float.NaN), .0001f)
    }

    @Test fun settingsSearchFindsActualControlsInBothLanguages() {
        assertEquals(DexSettingsCategory.WINDOWS, DexSettingsSearchIndex.search("台前调度").first().category)
        assertEquals(DexSettingsCategory.THEME, DexSettingsSearchIndex.search("app icon style").first().category)
        assertTrue(DexSettingsSearchIndex.search("DPI").any { it.titleEn == "Window DPI Scale" })
        assertTrue(DexSettingsSearchIndex.search("无匹配设置 xyz").isEmpty())
    }

    @Test fun stageCenterSnapIsBounded() {
        assertTrue(StageSnapPolicy.isCenterTarget(500f, 300f, 1000, 600))
        assertFalse(StageSnapPolicy.isCenterTarget(200f, 300f, 1000, 600))
        assertFalse(StageSnapPolicy.isCenterTarget(500f, 20f, 1000, 600))
        assertFalse(StageSnapPolicy.isCenterTarget(0f, 0f, 0, 0))
    }
}
