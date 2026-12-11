package io.github.lengsukq.opaldesk.settings

import java.util.Locale

/** Bilingual index of settings that are always reachable in the detail pane. */
internal data class DexSettingResult(val category: DexSettingsCategory, val titleZh: String, val titleEn: String) {
    fun title(isZh: Boolean) = if (isZh) titleZh else titleEn
}

internal object DexSettingsSearchIndex {
    private val entries = listOf(
        DexSettingResult(DexSettingsCategory.APPEARANCE, "桌面配置插槽 (1–5)", "Profile Slots (1–5)"),
        DexSettingResult(DexSettingsCategory.APPEARANCE, "自动恢复桌面布局", "Auto-restore Desktop Layout"),
        DexSettingResult(DexSettingsCategory.APPEARANCE, "按显示设备自动匹配插槽", "Auto-match slot by display"),
        DexSettingResult(DexSettingsCategory.APPEARANCE, "桌面小组件", "Desktop Widgets"),
        DexSettingResult(DexSettingsCategory.APPEARANCE, "组件商店", "Widget Store"),
        DexSettingResult(DexSettingsCategory.APPEARANCE, "编辑桌面", "Edit Desktop"),
        DexSettingResult(DexSettingsCategory.APPEARANCE, "应用语言", "Language"),
        DexSettingResult(DexSettingsCategory.DOCK, "Dock 位置", "Dock Position"),
        DexSettingResult(DexSettingsCategory.DOCK, "布局与工具栏", "Layout & toolbars"),
        DexSettingResult(DexSettingsCategory.DOCK, "菜单栏外观 电池 时间 标题", "Menu bar appearance battery time title"),
        DexSettingResult(DexSettingsCategory.DOCK, "显示 Dock 栏", "Show Dock"),
        DexSettingResult(DexSettingsCategory.DOCK, "显示顶部菜单栏", "Show Top Menu Bar"),
        DexSettingResult(DexSettingsCategory.DOCK, "停靠边缘", "Dock Edge"),
        DexSettingResult(DexSettingsCategory.DOCK, "小白点模式", "Floating Orb"),
        DexSettingResult(DexSettingsCategory.DOCK, "启用小白点模式", "Enable Floating Orb"),
        DexSettingResult(DexSettingsCategory.DOCK, "小白点透明度", "Orb Opacity"),
        DexSettingResult(DexSettingsCategory.DOCK, "靠边自动吸附", "Auto-snap to edge"),
        DexSettingResult(DexSettingsCategory.DOCK, "鼠标悬浮自动展开", "Expand on pointer hover"),
        DexSettingResult(DexSettingsCategory.DOCK, "闲置半透明", "Dim when idle"),
        DexSettingResult(DexSettingsCategory.DOCK, "尺寸与外观", "Size & Style"),
        DexSettingResult(DexSettingsCategory.DOCK, "底栏尺寸", "Dock Size"),
        DexSettingResult(DexSettingsCategory.DOCK, "玻璃质感", "Glass Finish"),
        DexSettingResult(DexSettingsCategory.DOCK, "悬浮胶囊样式", "Floating Pill Style"),
        DexSettingResult(DexSettingsCategory.DOCK, "自动隐藏底栏", "Auto-hide Dock"),
        DexSettingResult(DexSettingsCategory.DOCK, "底栏元素", "Dock Elements"),
        DexSettingResult(DexSettingsCategory.DOCK, "显示搜索图标", "Show Search Button"),
        DexSettingResult(DexSettingsCategory.DOCK, "显示设置图标", "Show Settings Button"),
        DexSettingResult(DexSettingsCategory.DOCK, "显示运行中应用", "Show Running Apps"),
        DexSettingResult(DexSettingsCategory.DOCK, "显示运行指示点", "Show Running Dots"),
        DexSettingResult(DexSettingsCategory.DOCK, "恢复默认 Dock", "Reset Default Dock"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "分辨率、DPI 与帧率", "Display & DPI"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "目标帧率 (FPS)", "Target FPS"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "窗口内容 DPI 缩放", "Window DPI Scale"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "全局自定义 DPI", "Global Custom DPI"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "窗口渲染清晰度", "Window Clarity"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "外接桌面界面缩放", "External UI Scale"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "桌面界面缩放", "Desktop UI scale"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "本机桌面界面缩放", "Local UI Scale"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "外接屏原生 1:1 输出", "External Native 1:1"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "自动应用自定义分辨率", "Auto-apply Custom Resolution"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "无线投屏与联动", "Wireless Cast"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "无线投屏服务 (Wi-Fi TLS)", "Wireless Cast (Wi-Fi TLS)"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "默认投屏码率", "Default Cast Bitrate"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "外接/投屏时自动息屏", "Auto screen-off on cast"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "外接时自动打开触控板", "Auto-open Trackpad"),
        DexSettingResult(DexSettingsCategory.DISPLAY_CAST, "打开应用自动进入 DeX 模式", "Auto-Enter DeX on Launch"),
        DexSettingResult(DexSettingsCategory.AUDIO, "音频输出与投屏", "Audio Output"),
        DexSettingResult(DexSettingsCategory.AUDIO, "投屏音频分流模式", "Cast Audio Routing Mode"),
        DexSettingResult(DexSettingsCategory.AUDIO, "接收端麦克风回传", "Remote Microphone"),
        DexSettingResult(DexSettingsCategory.AUDIO, "虚拟摄像头回传", "Remote Camera"),
        DexSettingResult(DexSettingsCategory.AUDIO, "通知与媒体权限", "Notification Access"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "输入法", "Input Method"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "输入法显示位置", "Keyboard Display Location"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "外接设备与快捷键", "External Input & Shortcuts"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "键鼠映射", "Key & Mouse Bindings"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "触控板与指针灵敏度", "Trackpad & Pointer Speed"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "外接鼠标默认目标屏", "Default Mouse Target"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "原生外设路由（Beta）", "Native Peripheral Routing (Beta)"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "外接设备诊断", "Peripheral Diagnostics"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "外接屏导航手势（Beta）", "External Navigation Gestures (Beta)"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "全局快捷键", "Global Shortcuts"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "桌面触控手势", "Desktop touch gestures"),
        DexSettingResult(DexSettingsCategory.INPUT_IME, "启用多指手势", "Enable multi-touch gestures"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "窗口与多任务", "Windows & Multitasking"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "默认应用窗口尺寸", "Default App Window Size"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "跟随应用方向请求", "Follow App Orientation"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "窗口记忆", "Remember App Window"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "台前调度", "Stage Manager"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "互换窗口左右按钮", "Swap Window Header Buttons"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "退出时记住窗口布局", "Keep Layout on Exit"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "并发活跃窗口配额 (VirtualDisplay)", "Active Window Pool Quota"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "窗口输入注入后端", "Window Input Backend"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "鼠标兼容模式", "Mouse Compatibility"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "桌面与维护", "Desktop & Maintenance"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "按常用频率排序应用", "Sort Apps by Usage"),
        DexSettingResult(DexSettingsCategory.WINDOWS, "显示桌面使用指南图标", "Show Guide Icon"),
        DexSettingResult(DexSettingsCategory.SYSTEM_DIAG, "引擎与激活", "Engine & Activation"),
        DexSettingResult(DexSettingsCategory.SYSTEM_DIAG, "启动时自动通过 Shizuku 激活", "Auto-activate via Shizuku"),
        DexSettingResult(DexSettingsCategory.SYSTEM_DIAG, "启动时自动尝试 Root 激活", "Auto-activate via Root"),
        DexSettingResult(DexSettingsCategory.SYSTEM_DIAG, "诊断与帮助", "Diagnostics & Help"),
        DexSettingResult(DexSettingsCategory.SYSTEM_DIAG, "上传诊断日志", "Upload Logs"),
        DexSettingResult(DexSettingsCategory.SYSTEM_DIAG, "常见问题 FAQ", "FAQ"),
        DexSettingResult(DexSettingsCategory.SYSTEM_DIAG, "协议版本", "Protocol version"),
        DexSettingResult(DexSettingsCategory.ABOUT, "应用版本", "Version"),
        DexSettingResult(DexSettingsCategory.ABOUT, "构建号", "Build number"),
        DexSettingResult(DexSettingsCategory.ABOUT, "GitHub 仓库", "GitHub repository"),
        DexSettingResult(DexSettingsCategory.PLUGINS, "插件中心", "Plugin Center"),
        DexSettingResult(DexSettingsCategory.PLUGINS, "Moonlight 串流", "Moonlight streaming"),
        DexSettingResult(DexSettingsCategory.PLUGINS, "IPv6 公网远程控制", "IPv6 public remote access"),
        DexSettingResult(DexSettingsCategory.PLUGINS, "DDNS 动态域名", "DDNS Dynamic DNS"),
        DexSettingResult(DexSettingsCategory.THEME, "主题强调色", "Accent color"),
        DexSettingResult(DexSettingsCategory.THEME, "恢复默认强调色", "Reset accent"),
        DexSettingResult(DexSettingsCategory.APPEARANCE, "主题与壁纸", "Theme & Wallpaper"),
        DexSettingResult(DexSettingsCategory.THEME, "主题与壁纸", "Theme & Wallpaper"),
        DexSettingResult(DexSettingsCategory.THEME, "应用图标风格", "App icon style"),
        DexSettingResult(DexSettingsCategory.THEME, "主题方案", "Theme schemes"),
        DexSettingResult(DexSettingsCategory.THEME, "自定义壁纸", "Custom wallpaper"),
        DexSettingResult(DexSettingsCategory.THEME, "动态视频壁纸", "Video wallpaper"),
    )

    fun search(query: String): List<DexSettingResult> {
        val terms = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return emptyList()
        return entries.filter { result ->
            val combined = "${result.titleZh} ${result.titleEn}".lowercase(Locale.ROOT)
            terms.all { it in combined }
        }.sortedBy { result ->
            val normalized = query.trim().lowercase(Locale.ROOT)
            when {
                result.titleZh.lowercase(Locale.ROOT) == normalized || result.titleEn.lowercase(Locale.ROOT) == normalized -> 0
                result.titleZh.lowercase(Locale.ROOT).startsWith(normalized) || result.titleEn.lowercase(Locale.ROOT).startsWith(normalized) -> 1
                else -> 2
            }
        }
    }
}
