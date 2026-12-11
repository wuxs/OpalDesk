package io.github.lengsukq.opaldesk.bar

enum class BarKind { TOP, WINDOW, DOCK }
enum class BarRegion { LEFT, CENTER, RIGHT }

data class BarItem(val id: String, val visible: Boolean = true)
data class BarZone(val visible: Boolean = true, val items: List<BarItem> = emptyList())
data class BarLayout(val zones: Map<BarRegion, BarZone>) {
    fun zone(region: BarRegion): BarZone = zones[region] ?: BarZone()
    fun visibleItems(region: BarRegion): List<String> = zone(region).let { z ->
        if (z.visible) z.items.filter { it.visible }.map { it.id } else emptyList()
    }
    fun visibleItems(): List<String> = BarRegion.entries.flatMap(::visibleItems)
    fun changeZone(region: BarRegion, change: (BarZone) -> BarZone) =
        copy(zones = zones + (region to change(zone(region))))
    fun move(id: String, region: BarRegion, index: Int): BarLayout {
        val item = zones.values.flatMap { it.items }.firstOrNull { it.id == id } ?: BarItem(id)
        val clean = remove(id)
        return clean.changeZone(region) { z ->
            z.copy(items = z.items.toMutableList().apply { add(index.coerceIn(0, size), item) })
        }
    }
    fun remove(id: String): BarLayout = copy(zones = zones.mapValues { (_, z) ->
        z.copy(items = z.items.filterNot { it.id == id })
    })
    fun setItemVisible(id: String, visible: Boolean): BarLayout = copy(zones = zones.mapValues { (_, z) ->
        z.copy(items = z.items.map { if (it.id == id) it.copy(visible = visible) else it })
    })
}

data class BarComponent(val id: String, val zh: String, val en: String) {
    fun label(isZh: Boolean) = if (isZh) zh else en
}

/** Persisted component IDs must remain stable across layout upgrades. */
internal object BarComponentId {
    const val APPS = "apps"
    const val SEARCH = "search"
    const val CONTROL = "control"
    const val PINNED = "pinned"
    const val WIDGETS = "widgets"
    const val SHELF = "shelf"
    const val SETTINGS = "settings"
    const val KEYBOARD = "keyboard"
    const val NOTIFICATION = "notification"
    const val TILE = "tile"
    const val DESKTOP = "desktop"
    const val EXPOSE = "expose"
    const val COLLAPSE = "collapse"
    const val CLOSE = "close"
    const val MINIMIZE = "minimize"
    const val FULLSCREEN = "fullscreen"
    const val BACK = "back"
    const val DPI = "dpi"
    const val MORE = "more"
    const val ICON = "icon"
    const val TITLE = "title"
}

object BarComponentRegistry {
    private fun c(id: String, zh: String, en: String) = BarComponent(id, zh, en)
    private val components = mapOf(
        BarKind.TOP to listOf(c("brand","品牌菜单","Brand menu"), c(BarComponentId.APPS,"应用中心","Apps"), c(BarComponentId.EXPOSE,"窗口总览","Overview"), c(BarComponentId.TITLE,"当前应用","Current app"), c("slot","工作区","Workspace"), c(BarComponentId.TILE,"分屏","Tiling"), c(BarComponentId.FULLSCREEN,"全屏","Fullscreen"), c(BarComponentId.DPI,"DPI","DPI"), c(BarComponentId.SEARCH,"全局搜索","Search"), c("screen","手机屏幕","Phone screen"), c("trackpad","触控板","Trackpad"), c(BarComponentId.NOTIFICATION,"通知中心","Notifications"), c("wifi","网络状态","Network"), c("battery","电池","Battery"), c(BarComponentId.CONTROL,"控制中心","Control Center"), c("clock","日期与时间","Date & time")),
        BarKind.WINDOW to listOf(c(BarComponentId.CLOSE,"关闭","Close"), c(BarComponentId.MINIMIZE,"最小化","Minimize"), c(BarComponentId.FULLSCREEN,"全屏","Fullscreen"), c(BarComponentId.BACK,"返回","Back"), c(BarComponentId.ICON,"应用图标","App icon"), c(BarComponentId.TITLE,"应用标题","App title"), c(BarComponentId.DPI,"DPI","DPI"), c(BarComponentId.MORE,"更多操作","More actions")),
        BarKind.DOCK to listOf(c(BarComponentId.APPS,"应用中心","Apps"), c(BarComponentId.SEARCH,"全局搜索","Search"), c(BarComponentId.CONTROL,"控制中心","Control Center"), c(BarComponentId.PINNED,"固定及运行中应用","Pinned & running apps"), c(BarComponentId.WIDGETS,"Dock 小组件","Dock widgets"), c(BarComponentId.SHELF,"文件中转站","File shelf"), c(BarComponentId.SETTINGS,"DeX 设置","DeX Settings"), c(BarComponentId.KEYBOARD,"软键盘","Keyboard"), c(BarComponentId.NOTIFICATION,"通知中心","Notifications"), c(BarComponentId.TILE,"分屏","Tiling"), c(BarComponentId.DESKTOP,"显示桌面","Show desktop"), c(BarComponentId.EXPOSE,"窗口总览","Overview"), c(BarComponentId.COLLAPSE,"收起悬浮球","Collapse orb"))
    )
    fun dockAppId(key: String) = "app:$key"
    private val appKeyPattern = Regex("[A-Za-z0-9_.]+(?:#u[1-9][0-9]*)?")
    fun dockAppKey(id: String): String? = id.takeIf { it.startsWith("app:") }
        ?.removePrefix("app:")?.takeIf { it.length <= 512 && appKeyPattern.matches(it) }
    fun items(kind: BarKind): List<BarComponent> = components.getValue(kind)
    fun explicitDockApps(layout: BarLayout): Set<String> = layout.zones.values
        .flatMap { it.items }.mapNotNull { dockAppKey(it.id) }.toSet()
    fun dockAppsForItem(id: String, explicit: Set<String>, pinned: Set<String>, entries: List<String>): List<String> =
        if (id == BarComponentId.PINNED) entries.filterNot { it in explicit && it in pinned }
        else dockAppKey(id)?.takeIf { it in pinned && it in entries }?.let(::listOf).orEmpty()
    fun default(kind: BarKind, swapped: Boolean = false): BarLayout {
        val zones = when (kind) {
            BarKind.TOP -> listOf(listOf("brand",BarComponentId.APPS,BarComponentId.EXPOSE), listOf(BarComponentId.TITLE,"slot",BarComponentId.TILE,BarComponentId.FULLSCREEN,BarComponentId.DPI), listOf(BarComponentId.SEARCH,"screen","trackpad",BarComponentId.NOTIFICATION,"wifi","battery",BarComponentId.CONTROL,"clock"))
            BarKind.WINDOW -> if (swapped) listOf(listOf(BarComponentId.BACK,BarComponentId.DPI,BarComponentId.MORE), listOf(BarComponentId.ICON,BarComponentId.TITLE), listOf(BarComponentId.MINIMIZE,BarComponentId.FULLSCREEN,BarComponentId.CLOSE))
                else listOf(listOf(BarComponentId.CLOSE,BarComponentId.MINIMIZE,BarComponentId.FULLSCREEN,BarComponentId.BACK), listOf(BarComponentId.ICON,BarComponentId.TITLE), listOf(BarComponentId.DPI,BarComponentId.MORE))
            BarKind.DOCK -> listOf(listOf(BarComponentId.APPS,BarComponentId.SEARCH,BarComponentId.CONTROL), listOf(BarComponentId.PINNED,BarComponentId.WIDGETS), listOf(BarComponentId.SHELF,BarComponentId.SETTINGS,BarComponentId.KEYBOARD,BarComponentId.NOTIFICATION,BarComponentId.TILE,BarComponentId.DESKTOP,BarComponentId.EXPOSE,BarComponentId.COLLAPSE))
        }
        return BarLayout(BarRegion.entries.zip(zones.map { BarZone(items = it.map(::BarItem)) }).toMap())
    }
    /** Unknown ids are ignored; first occurrence wins. Hidden items retain their positions. */
    fun sanitize(kind: BarKind, layout: BarLayout): BarLayout {
        val allowed = items(kind).map { it.id }.toSet()
        val seen = mutableSetOf<String>()
        return BarLayout(BarRegion.entries.associateWith { region ->
            layout.zone(region).let { z -> z.copy(items = z.items.filter { (it.id in allowed || (kind == BarKind.DOCK && dockAppKey(it.id) != null)) && seen.add(it.id) }) }
        })
    }
    fun requiresRecovery(kind: BarKind, layout: BarLayout): Boolean = when (kind) {
        BarKind.TOP -> layout.visibleItems().none { it == "brand" || it == BarComponentId.CONTROL }
        BarKind.WINDOW -> BarComponentId.MORE !in layout.visibleItems() || listOf(BarComponentId.CLOSE,BarComponentId.MINIMIZE,BarComponentId.FULLSCREEN).any { it !in layout.visibleItems() }
        BarKind.DOCK -> BarComponentId.CONTROL !in layout.visibleItems() && BarComponentId.SETTINGS !in layout.visibleItems()
    }
}
