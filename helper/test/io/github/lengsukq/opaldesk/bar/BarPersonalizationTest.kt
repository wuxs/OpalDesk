package io.github.lengsukq.opaldesk.bar

import io.github.lengsukq.opaldesk.prefs.DockCustomizationStore
import io.github.lengsukq.opaldesk.compositor.DockAppearancePolicy
import io.github.lengsukq.opaldesk.wallpaper.WallpaperPlaybackPolicy
import java.util.Calendar
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class BarPersonalizationTest {
    @Test fun dockRecoveryDoesNotOverrideVisibleComponentPlacement() {
        val dock = BarComponentRegistry.default(BarKind.DOCK)
        val stage = DockCapabilities(true, true, true, true, true)
        val desktop = stage.copy(canCollapse = false, stageMode = false)
        assertTrue(DockComponentPolicy.resolve(dock, stage).recovery.isEmpty())
        val withoutSettings = dock.remove("settings")
        assertTrue(DockComponentPolicy.resolve(withoutSettings, desktop).recovery.isEmpty())
        assertEquals(listOf("settings"), DockComponentPolicy.resolve(withoutSettings.remove("control"), desktop).recovery)
        assertEquals(listOf("collapse", "apps", "expose"),
            DockComponentPolicy.resolve(dock.remove("collapse").remove("apps").remove("expose"), stage).recovery)
    }

    @Test fun hiddenItemsAndRegionsRetainTheirOrder() {
        val dock = BarComponentRegistry.default(BarKind.DOCK)
            .move("tile", BarRegion.LEFT, 0)
            .setItemVisible("notification", false)
            .changeZone(BarRegion.CENTER) { it.copy(visible = false) }
        val desktop = DockCapabilities(shelf = false, keyboard = false, widgets = false, canCollapse = false, stageMode = false)
        val plan = DockComponentPolicy.resolve(dock, desktop)
        assertEquals("tile", plan.regions.first().first())
        assertTrue(plan.regions[BarRegion.CENTER.ordinal].isEmpty())
        assertTrue(plan.orderedItems.none { it in setOf("notification", "shelf", "keyboard", "widgets", "collapse") })
        assertEquals(plan.orderedItems.distinct(), plan.orderedItems)
        assertFalse("desktop" in DockComponentPolicy.resolve(dock, desktop.copy(stageMode = true)).orderedItems)

        val original = BarComponentRegistry.default(BarKind.TOP)
        val hidden = original.setItemVisible("brand", false).move("brand", BarRegion.RIGHT, 1)
        assertFalse("brand" in hidden.visibleItems())
        val restored = hidden.setItemVisible("brand", true)
        assertEquals("brand", restored.zone(BarRegion.RIGHT).items[1].id)
        assertFalse("brand" in restored.visibleItems(BarRegion.LEFT))
        val regionHidden = restored.changeZone(BarRegion.RIGHT) { it.copy(visible = false) }
        assertTrue(regionHidden.visibleItems(BarRegion.RIGHT).isEmpty())
        assertEquals(restored, regionHidden.changeZone(BarRegion.RIGHT) { it.copy(visible = true) })
    }

    @Test fun allHiddenRequiresRecoveryForEveryBar() {
        for (kind in BarKind.entries) {
            val layout = BarLayout(BarRegion.entries.associateWith { BarZone(visible = false) })
            assertTrue(BarComponentRegistry.requiresRecovery(kind, layout))
            assertTrue(layout.visibleItems().isEmpty())
        }
    }

    @Test fun missingWindowActionsAndSettingsEntryRequireRecovery() {
        val window = BarComponentRegistry.default(BarKind.WINDOW)
        assertFalse(BarComponentRegistry.requiresRecovery(BarKind.WINDOW, window))
        assertTrue(BarComponentRegistry.requiresRecovery(BarKind.WINDOW, window.remove("close")))
        assertTrue(BarComponentRegistry.requiresRecovery(BarKind.WINDOW, window.remove("more")))
        val dock = BarComponentRegistry.default(BarKind.DOCK).remove("settings").remove("control")
        assertTrue(BarComponentRegistry.requiresRecovery(BarKind.DOCK, dock))
    }

    @Test fun persistedLayoutRoundTripsAndCorruptionFallsBack() {
        val layout = BarComponentRegistry.default(BarKind.TOP).remove("battery").move("clock", BarRegion.CENTER, 0)
            .setItemVisible("brand", false).changeZone(BarRegion.RIGHT) { it.copy(visible = false) }
        assertEquals(layout, BarLayoutStore.decode(BarKind.TOP, BarLayoutStore.encode(layout)))
        assertNull(BarLayoutStore.decode(BarKind.TOP, "invalid"))
        assertNull(BarLayoutStore.decode(BarKind.TOP, "{}"))
        assertNull(BarLayoutStore.decode(BarKind.TOP, """{"version":99}"""))
    }

    @Test fun invalidAndDuplicateComponentsAreRemoved() {
        val layout = BarLayout(mapOf(BarRegion.LEFT to BarZone(items = listOf(BarItem("brand"), BarItem("bogus"))),
            BarRegion.RIGHT to BarZone(items = listOf(BarItem("brand"), BarItem("clock")))))
        val clean = BarComponentRegistry.sanitize(BarKind.TOP, layout)
        assertEquals(listOf("brand","clock"), clean.visibleItems())
        assertEquals(listOf("clock"), clean.visibleItems(BarRegion.RIGHT))
    }

    @Test fun swappedWindowButtonPresetRetainsItsSide() {
        assertTrue("close" in BarComponentRegistry.default(BarKind.WINDOW, true).visibleItems(BarRegion.RIGHT))
        assertTrue("close" in BarComponentRegistry.default(BarKind.WINDOW, false).visibleItems(BarRegion.LEFT))
    }

    @Test fun hundredsOfDockEntriesFitBoundedRegions() {
        val result = allocateDockRegions(listOf(48f, 1000 * 48f, 96f), 400f)
        assertEquals(400f, result.sum(), 0.01f)
        assertEquals(48f, result[0], 0.01f)
        assertEquals(96f, result[2], 0.01f)
        assertTrue(result[1] > 0)
        assertEquals(listOf(40f, 80f, 40f), allocateDockRegions(listOf(40f, 80f, 40f), 300f))
        assertEquals(listOf(0f, 0f, 0f), allocateDockRegions(listOf(50f, 200f, 20f), 0f))
    }

    @Test fun dockWidgetsAreNotSilentlyEvicted() {
        var ids = emptyList<String>()
        repeat(100) { ids = DockCustomizationStore.applyDockWidgetToggle(ids, "widget-$it") }
        assertEquals(100, ids.size)
        assertEquals("widget-0", ids.first())
        assertEquals(99, DockCustomizationStore.applyDockWidgetToggle(ids, "widget-50").size)
    }

    @Test fun explicitDockAppsRespectProfileIdentityAndDoNotDuplicate() {
        val primary = "com.example.app"
        val clone = "com.example.app#u999"
        val running = "com.example.running"
        val id = BarComponentRegistry.dockAppId(clone)
        val layout = BarComponentRegistry.default(BarKind.DOCK).move(id, BarRegion.LEFT, 0)
        val restored = BarLayoutStore.decode(BarKind.DOCK, BarLayoutStore.encode(layout))!!
        assertEquals(id, restored.visibleItems(BarRegion.LEFT).first())
        val pins = setOf(primary, clone)
        val apps = listOf(primary, clone, running)
        val explicit = BarComponentRegistry.explicitDockApps(restored)
        assertEquals(listOf(primary, running), BarComponentRegistry.dockAppsForItem("pinned", explicit, pins, apps))
        assertEquals(listOf(clone), BarComponentRegistry.dockAppsForItem(id, explicit, pins, apps))
        assertEquals(emptyList<String>(), BarComponentRegistry.dockAppsForItem(id, explicit, setOf(primary), apps))
        assertNull(BarComponentRegistry.dockAppKey("app:../../broken"))
        assertNull(BarComponentRegistry.dockAppKey("app:com.example#u0"))
    }

    @Test fun dockRetainsUserScaleWhenRegionsOverflow() {
        val normal = DockAppearancePolicy.computeMetrics(1f, true)
        val large = DockAppearancePolicy.computeMetrics(2f, true)
        assertEquals(normal.appIconDp * 2f, large.appIconDp, 0.001f)
        assertEquals(normal.appTileDp * 2f, large.appTileDp, 0.001f)
        val allocation = allocateDockRegions(listOf(large.appTileDp * 100, 100f, 100f), 350f)
        assertEquals(350f, allocation.sum(), 0.001f)
    }

    @Test fun clockSupportsSystemAndSeconds() {
        val date = Calendar.getInstance().apply { clear(); set(2026, 11, 6, 14, 5, 9) }.time
        val config = TopBarAppearance(clock = ClockDisplay.SYSTEM, showDate = false, showWeekday = false, showSeconds = true)
        assertEquals("14:05:09" to "", TopBarClockFormatter.format(config, date, Locale.US, true))
        assertEquals("2:05:09 PM" to "", TopBarClockFormatter.format(config, date, Locale.US, false))
    }

    @Test fun wallpaperPlaybackIsDisabledDuringResourcePressure() {
        assertTrue(WallpaperPlaybackPolicy.allows(false, false, 0, false, false))
        assertFalse(WallpaperPlaybackPolicy.allows(true, false, 0, false, false))
        assertFalse(WallpaperPlaybackPolicy.allows(false, true, 0, false, false))
        assertFalse(WallpaperPlaybackPolicy.allows(false, false, 2, false, false))
        assertFalse(WallpaperPlaybackPolicy.allows(false, false, 0, true, false))
        assertFalse(WallpaperPlaybackPolicy.allows(false, false, 0, false, true))
    }
}
