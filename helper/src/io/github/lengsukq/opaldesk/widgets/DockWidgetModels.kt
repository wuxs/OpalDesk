package io.github.lengsukq.opaldesk.widgets


/**
 * Built-in 2-icon-slot Dock-dedicated widgets (2x1 horizontal / 1x2 vertical capsule).
 * Managed from the Desktop Widget Store under the dedicated "Dock 专属" category.
 */
enum class DockWidgetType(
    val id: String,
    val accentColorHex: Long,
    val titleZh: String,
    val titleEn: String,
    val subtitleZh: String,
    val subtitleEn: String,
    val badgeZh: String,
    val badgeEn: String,
) {
    PERF_POWER(
        id = "dock_perf_power",
        accentColorHex = 0xFF38BDF8,
        titleZh = "性能与功耗监视器",
        titleEn = "Perf & Power Monitor",
        subtitleZh = "实时整机功耗 (W)、电池温度与 CPU/GPU 双微柱负载",
        subtitleEn = "Live wattage (W), battery temperature & dual CPU/GPU bars",
        badgeZh = "功耗 · 负载",
        badgeEn = "Telemetry",
    ),
    TIME_STATUS_COMBO(
        id = "dock_time_status",
        accentColorHex = 0xFF6366F1,
        titleZh = "时间·状态三合一",
        titleEn = "Time & Status Pill",
        subtitleZh = "高辨识时钟 + 实时电量功耗 + CPU 负载，一栏总览核心状态",
        subtitleEn = "Crisp clock paired with battery wattage and CPU load",
        badgeZh = "推荐 · 三合一",
        badgeEn = "All-in-One",
    ),
    BATTERY_CHARGE(
        id = "dock_battery_charge",
        accentColorHex = 0xFF22C55E,
        titleZh = "电池与快充监视",
        titleEn = "Battery & Fast Charge",
        subtitleZh = "环形电量指示 + 实时充/放电功率 (W) + 机身温度",
        subtitleEn = "Mini battery ring with live charge/discharge wattage & temp",
        badgeZh = "快充监控",
        badgeEn = "Power",
    ),
    MINI_MEDIA(
        id = "dock_mini_media",
        accentColorHex = 0xFFF43F5E,
        titleZh = "迷你媒体控制",
        titleEn = "Mini Media Controls",
        subtitleZh = "同步媒体中心专辑封面，一键播放/暂停与切换下一曲",
        subtitleEn = "Synced album art with instant play/pause and next track",
        badgeZh = "媒体联动",
        badgeEn = "Media",
    ),
    TIME_WEATHER(
        id = "dock_time_weather",
        accentColorHex = 0xFF0EA5E9,
        titleZh = "时空天气胶囊",
        titleEn = "Time & Weather Pill",
        subtitleZh = "时钟日期与实时天气温度同屏呈现，轻点直达控制中心",
        subtitleEn = "Clock, date and live local weather in a compact glass pill",
        badgeZh = "天气联动",
        badgeEn = "Weather",
    ),
    NET_FPS(
        id = "dock_net_fps",
        accentColorHex = 0xFFA855F7,
        titleZh = "实时网速与刷新率",
        titleEn = "Net Speed & Refresh",
        subtitleZh = "实时下行/上行吞吐速率 + 当前桌面刷新率 (Hz)",
        subtitleEn = "Live download/upload throughput alongside display Hz",
        badgeZh = "网络 · 刷新率",
        badgeEn = "Net & Hz",
    ),
    TALLY(
        id = "dock_tally",
        accentColorHex = 0xFF419989,
        titleZh = "随手计数",
        titleEn = "Tally Counter",
        subtitleZh = "盘点、练习时随手加减，离开桌面后保留计数",
        subtitleEn = "Count items or practice reps without leaving the Dock. Your tally is saved locally.",
        badgeZh = "免打扰",
        badgeEn = "Offline",
    );

    val hasOwnTapActions: Boolean get() = this == MINI_MEDIA || this == TALLY
    val needsTelemetry: Boolean get() = !hasOwnTapActions

    fun title(isZh: Boolean): String = if (isZh) titleZh else titleEn
    fun subtitle(isZh: Boolean): String = if (isZh) subtitleZh else subtitleEn
    fun badge(isZh: Boolean): String = if (isZh) badgeZh else badgeEn

    companion object {
        fun fromId(rawId: String): DockWidgetType? =
            entries.firstOrNull { it.id == rawId.trim() }

        fun resolveActive(ids: List<String>): List<DockWidgetType> =
            ids.asSequence()
                .mapNotNull { fromId(it) }
                .distinct()
                .toList()
    }
}
