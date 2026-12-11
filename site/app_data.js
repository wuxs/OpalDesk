/* ==========================================================================
   OpalDesk 2D Interactive Showcase Static Catalog, Architecture & i18n Data
   ========================================================================== */

/* Real-Device Screenshot Catalog (All 9 Verified Hardware Captures) */
export const SHOTS = [
  {
    id: 'dex-light',
    cat: 'dex',
    portrait: false,
    src: './assets/screenshots/dex-workstation-light.jpg',
    device: 'Xiaomi Pad 8 Pro · 3040×1904 · Android 17',
    zhTitle: '液态毛玻璃多窗工作站（晴空浅色）',
    enTitle: 'Liquid Glass Multi-Window Desk (Light Frost)',
    zhDesc: '世界时钟与科学计算器 50/50 左右分屏运行在各自独立 VirtualDisplay 中，单 RenderNode 合成红黄绿 macOS 顶栏与外扩散阴影。',
    enDesc: 'World Clock & Scientific Calculator split 50/50 inside dedicated VirtualDisplays with unified single-RenderNode macOS glass chrome.'
  },
  {
    id: 'dex-ctrl-dark',
    cat: 'dex',
    portrait: false,
    src: './assets/screenshots/dex-control-dark.jpg',
    device: 'Xiaomi Pad 8 Pro · 曜石暗色主题',
    zhTitle: '曜石深色主题 + 桌面控制中心',
    enTitle: 'Obsidian Dark Theme & Desktop Control Center',
    zhDesc: '可选择设备提供的显示刷新模式、调整应用界面缩放、切换浅色/跟随/深色主题，并使用分屏模板与自定义壁纸。实拍界面可能与当前版本不同。',
    enDesc: 'Choose an available display refresh mode, adjust app interface scaling, switch themes, and use split layouts or custom wallpapers. Captured UI may differ from the current interface.'
  },
  {
    id: 'dex-dark',
    cat: 'dex',
    portrait: false,
    src: './assets/screenshots/dex-workstation-dark.jpg',
    device: 'Xiaomi Pad 8 Pro · 曜石暗色主题',
    zhTitle: '曜石深色液态毛玻璃双窗分屏',
    enTitle: 'Obsidian Dark Dual-Window Split Workstation',
    zhDesc: '深色毛玻璃顶栏、浮动程序坞与桌面壁纸组合展示；窗口移动主要更新客户端几何。',
    enDesc: 'Deep obsidian frosted window headers & floating glass dock over dark wallpaper with zero-IPC GPU-matrix dragging.'
  },
  {
    id: 'cast-desktop',
    cat: 'cast',
    portrait: false,
    src: './assets/screenshots/cast-desktop-phone-to-tablet.jpg',
    device: 'Xiaomi 14 Pro → Xiaomi Pad 8 Pro · 2560×1600',
    zhTitle: '手机 → 平板无线 Wi-Fi TLS 投屏桌面',
    enTitle: 'Phone → Tablet Wireless Wi-Fi TLS Desktop Cast',
    zhDesc: '授权后通过 TLS 连接发送桌面画面；实拍展示手机应用在平板窗口中的运行效果。分辨率与刷新率由设备和连接决定。',
    enDesc: 'After approval, a TLS session streams the desktop. The capture shows a phone app in a tablet window; resolution and refresh rate depend on the devices and connection.'
  },
  {
    id: 'cast-floating',
    cat: 'cast',
    portrait: false,
    src: './assets/screenshots/cast-floating-app.jpg',
    device: 'Xiaomi 14 Pro → Xiaomi Pad 8 Pro · 独立悬浮小窗',
    zhTitle: '跨设备单应用全局悬浮小窗（1:1 宿主 DPI）',
    enTitle: 'Cross-Device Standalone Floating App Window',
    zhDesc: '无需切桌面，将手机端应用直接以 macOS 液态毛玻璃小窗悬浮在平板任意界面之上，支持对角缩放、远端输入法自动转发与零阴影闪烁。',
    enDesc: 'Float any phone app directly over tablet apps with macOS Liquid Glass chrome, corner resize, remote IME forwarding, and zero flicker.'
  },
  {
    id: 'phone-trackpad',
    cat: 'cast',
    portrait: true,
    src: './assets/screenshots/phone-trackpad.jpg',
    device: 'Xiaomi 14 Pro · 1440×3200 · 投屏触控板',
    zhTitle: '手机端新版液态毛玻璃精密触控板 + 一键息屏',
    enTitle: 'Redesigned Phone Liquid Glass Trackpad & Screen-Off',
    zhDesc: '投屏期间可使用触控板控制远端，并切换实体鼠标目标；底部提供拖拽锁定、显示桌面和息屏操作。',
    enDesc: 'Trackpad controls during casting, physical mouse target switching, and Drag Lock / Desktop / Screen-Off actions.'
  },
  {
    id: 'phone-casting',
    cat: 'console',
    portrait: true,
    src: './assets/screenshots/phone-casting-console.jpg',
    device: 'Xiaomi 14 Pro · 投屏态主控台',
    zhTitle: '手机端投屏态主控台与永久信任设备管理',
    enTitle: 'Phone Active-Cast Console & Trust Management',
    zhDesc: '投屏期间自动锁定本机 DeX 避免双端冲突，支持一键打开触控板、物理息屏省电、TLS 短指纹核验与随时撤销永久信任设备。',
    enDesc: 'Automatically locks local DeX during cast, exposes one-tap Trackpad & physical Screen-Off, plus TLS fingerprint & trust revocation.'
  },
  {
    id: 'tablet-console',
    cat: 'console',
    portrait: false,
    src: './assets/screenshots/tablet-console.jpg',
    device: 'Xiaomi Pad 8 Pro · Apple HIG 主控台',
    zhTitle: '平板端极简 Apple HIG 三卡片主控台',
    enTitle: 'Clean Apple HIG Three-Card Tablet Console',
    zhDesc: '收敛为工作站 Hero、局域网 mDNS 自动发现互联卡片（一键投屏桌面 / 应用小窗）与 USB-C/HDMI 外接显示器开关，零噪点。',
    enDesc: 'Focused three-card layout: Workstation Hero, mDNS Peer Discovery (Desktop / Floating App), and USB-C / HDMI Auto-Workstation.'
  },
  {
    id: 'tablet-settings',
    cat: 'console',
    portrait: false,
    src: './assets/screenshots/tablet-settings.jpg',
    device: 'Xiaomi Pad 8 Pro · 设置与安全更新',
    zhTitle: '设置页：常用排序、应用内安全更新与虚拟屏池配额',
    enTitle: 'Settings: Usage Sort, GitHub OTA & VirtualDisplay Pool',
    zhDesc: '支持启动器按打开次数排序、GitHub Releases SHA-256 更新校验、输入路由选择与虚拟屏池参数设置。',
    enDesc: 'Usage-frequency launcher sorting, SHA-256 verified GitHub Releases in-app updater, input routing options, and VirtualDisplay pool settings.'
  }
];

/* Featured Tablet / Phone Quick Switch Maps */
export const TABLET_VIEWS = {
  light: { src: './assets/screenshots/dex-workstation-light.jpg', shotIdx: 0, zh: SHOTS[0].zhDesc, en: SHOTS[0].enDesc },
  dark: { src: './assets/screenshots/dex-workstation-dark.jpg', shotIdx: 2, zh: SHOTS[2].zhDesc, en: SHOTS[2].enDesc },
  ctrl: { src: './assets/screenshots/dex-control-dark.jpg', shotIdx: 1, zh: SHOTS[1].zhDesc, en: SHOTS[1].enDesc },
  cast: { src: './assets/screenshots/cast-desktop-phone-to-tablet.jpg', shotIdx: 3, zh: SHOTS[3].zhDesc, en: SHOTS[3].enDesc },
  float: { src: './assets/screenshots/cast-floating-app.jpg', shotIdx: 4, zh: SHOTS[4].zhDesc, en: SHOTS[4].enDesc }
};

export const PHONE_VIEWS = {
  trackpad: { src: './assets/screenshots/phone-trackpad.jpg', shotIdx: 5, zh: SHOTS[5].zhDesc, en: SHOTS[5].enDesc },
  casting: { src: './assets/screenshots/phone-casting-console.jpg', shotIdx: 6, zh: SHOTS[6].zhDesc, en: SHOTS[6].enDesc }
};

/* Architecture Blueprint Inspector Details */
export const ARCH_DETAILS = {
  daemon: {
    path: 'bridge/src/io/github/lengsukq/opaldesk/daemon/OpalDeskDaemon.java',
    zhTitle: 'OpalDeskDaemon · 免 Root 降权守护进程',
    enTitle: 'OpalDeskDaemon · Rootless uid=2000 Shell Daemon',
    zhDesc: 'Java 11 daemon 打包在主机 APK 的 assets/opaldesk.jar 中。若通过 Root 启动，会在打开控制 Socket 或注册 Binder 前尝试 fail-closed 降权至 uid=2000 (u:r:shell:s0)。',
    enDesc: 'The Java 11 daemon is packaged in the host APK as assets/opaldesk.jar. When launched through Root, it attempts a fail-closed drop to uid=2000 (u:r:shell:s0) before opening its control socket or registering Binder.',
    zhBullets: ['抽象命名空间单实例控制 Socket 防多开冲突', 'Binder 服务端严格校验调用方 UID 与 APK 签名证书 SHA-256', '可选 --root-enhance 仅在降权前写入标准 AOSP 多窗开关'],
    enBullets: ['Single-instance abstract control socket prevents orphan daemons', 'Fail-closed Binder caller UID + APK signing SHA-256 verification', 'Optional --root-enhance sets standard AOSP resizable flags before drop']
  },
  pool: {
    path: 'bridge/src/io/github/lengsukq/opaldesk/daemon/compositor/VirtualDisplayPool.java',
    zhTitle: 'VirtualDisplayPool · LRU 虚拟屏池与快照休眠',
    enTitle: 'VirtualDisplayPool · LRU Lease Pool & Snapshot Hibernation',
    zhDesc: '使用实时 VirtualDisplay 租约和后台快照管理窗口；可用槽位受 Android 版本、ROM 与设备资源影响。',
    enDesc: 'Manages windows with live VirtualDisplay leases and background snapshots. Available slots depend on Android version, ROM, and device resources.',
    zhBullets: ['活动窗口使用实时 VirtualDisplay', '后台窗口可保存 TaskSnapshot 并释放显示屏槽位', '恢复时重新取得显示屏并继续运行，耗时因设备和应用而异'],
    enBullets: ['Active windows use live VirtualDisplays', 'Background windows can keep TaskSnapshots and release display slots', 'Restore reacquires a display; timing varies by device and app']
  },
  input: {
    path: 'bridge/src/io/github/lengsukq/opaldesk/daemon/input/PerDisplayInputRouter.java',
    zhTitle: 'PerDisplayInputRouter · 双通道跨屏键鼠路由',
    enTitle: 'PerDisplayInputRouter · Dual-Channel Input & /dev/uhid',
    zhDesc: '负责按 displayId 路由触摸、手写笔、鼠标滚轮与物理键盘；设备条件允许时可使用 /dev/uhid 回退。',
    enDesc: 'Routes supported touch, stylus, scroll, and keyboard events per displayId. A Linux /dev/uhid fallback is available where device access permits.',
    zhBullets: ['主通道使用 IInputManager.injectInputEvent 按 displayId 路由事件', '设备权限允许时可使用 Linux /dev/uhid 虚拟输入设备回退', 'ExternalMouseRouter 支持蓝牙/USB 鼠标一键切本机或投屏端'],
    enBullets: ['Primary IInputManager injection targeted per displayId', 'Linux /dev/uhid fallback is available where device access permits', 'ExternalMouseRouter switches physical mouse between local & cast displays']
  },
  compositor: {
    path: 'helper/src/io/github/lengsukq/opaldesk/compositor/OpalCompositorWorkspace.kt',
    zhTitle: 'OpalCompositorWorkspace · Compose GPU 工作区',
    enTitle: 'OpalCompositorWorkspace · Compose GPU Workspace',
    zhDesc: '将窗口内容、标题栏、阴影、缩放控件与桌面工具绘制在同一 Compose 工作区。',
    enDesc: 'Composes window content, chrome, shadows, resize controls, and desktop tools in the Compose workspace.',
    zhBullets: ['窗口移动主要更新客户端几何；提交尺寸后调整 VirtualDisplay', '工作区包含窗口布局、任务视图和 Dock', '设备刷新率与实际渲染表现取决于系统和负载'],
    enBullets: ['Window movement updates client geometry; display resize follows commit', 'The workspace includes window layouts, task views, and the Dock', 'Refresh rate and rendering performance depend on the system and workload']
  },
  cast: {
    path: 'helper/src/io/github/lengsukq/opaldesk/cast/PeerFloatingAppService.kt',
    zhTitle: 'OpalCast · 无线互投、独立小窗与远端输入法',
    enTitle: 'OpalCast · Wireless Desktop, Floating App & Remote IME',
    zhDesc: '基于 mDNS 自动发现、免 PIN 弹窗授权与 TLS 1.3 加密构建跨设备桌面投屏与单应用全局悬浮小窗。',
    enDesc: 'mDNS peer discovery, PIN-free consent modal, and TLS 1.3 streaming powering Desktop Cast and Standalone Floating App windows.',
    zhBullets: ['OpalPeerCastMutex 引用计数单向防环锁，杜绝双端互投递归死循环', 'TYPE_IME_REQUEST = 0x16 实现发送端输入框聚焦后接收端自动弹键盘', '宿主 DPI 超采样算法保证微信、拼多多等应用小窗 1:1 清晰排版'],
    enBullets: ['Reference-counted OpalPeerCastMutex prevents A↔B recursive cast loops', 'TYPE_IME_REQUEST = 0x16 automatically pops local IME on the receiver', 'Host-DPI supersampling keeps floating apps crisp at 1:1 native density']
  },
  updater: {
    path: 'helper/src/io/github/lengsukq/opaldesk/update/AppUpdateManager.kt',
    zhTitle: 'AppUpdateManager · GitHub Releases 安全应用内更新',
    enTitle: 'AppUpdateManager · Verified GitHub Releases In-App OTA',
    zhDesc: '内置安全更新模块，支持启动静默检查（每 6 小时节流）与手动检查，全程 fail-closed 校验。',
    enDesc: 'Built-in in-app updater supporting 6-hour throttled silent checks and manual checks directly against official GitHub Releases.',
    zhBullets: ['严格限制官方 github.com / *.githubusercontent.com HTTPS 域名白名单', '流式下载实时进度与取消，完成后自动核验 SHA-256 摘要与 APK 包名', '兼容 GitHub API 403 限流自动回退网页重定向与浏览器直达'],
    enBullets: ['Strict HTTPS allowlist restricted to official GitHub release hosts', 'Streaming download with cancel, SHA-256 digest verification & package check', 'Graceful 403 rate-limit fallback via /releases/latest redirect']
  },
  macos: {
    path: 'macos/OpalDeskMac/',
    zhTitle: 'OpalCast macOS · 原生 Swift 6 控制端',
    enTitle: 'OpalCast macOS · Native Swift 6 Controller',
    zhDesc: '面向 Apple Silicon / macOS 14+ 的原生 Swift 6 接收端，不依赖 Electron。',
    enDesc: 'Native Swift 6 companion app for Apple Silicon / macOS 14+ without Electron.',
    zhBullets: ['支持 USB ADB 端口转发与局域网 Wi-Fi TLS + TOFU 指纹校验', '硬件加速 HEVC / H.264 视频解码 + AAC 低延迟音频串流', '双向剪贴板图文同步、文件互传与 macOS Command→Ctrl 快捷键映射'],
    enBullets: ['Supports USB ADB forwarding and LAN Wi-Fi TLS + TOFU verification', 'Hardware-accelerated HEVC/H.264 decode with low-latency AAC audio', 'Two-way clipboard sync, file transfer, and Command→Ctrl key mapping']
  },
  web: {
    path: 'site/cast/ · bridge/.../WebSocketHttpHandler.java · helper/.../WebActivationService.kt',
    zhTitle: 'OpalCast Web · 免安装浏览器控制端 & 局域网激活中心',
    enTitle: 'OpalCast Web · Zero-Install Browser Controller & LAN Activation Hub',
    zhDesc: '直接托管在 GitHub Pages，纯 ES Modules + WebCodecs 零构建产物；守护进程 :19878 同端口首字节嗅探无缝复用原生 TLS 与 WSS，兼容 Windows / Linux / macOS / 平板浏览器。',
    enDesc: 'Hosted directly on GitHub Pages with zero-build ES Modules & WebCodecs. Daemon port :19878 sniffs OPD1 vs HTTP/WSS on the same TLS socket for instant cross-platform browser casting.',
    zhBullets: ['WebCodecs VideoDecoder (H.264/HEVC) + AudioDecoder (AAC-LC AudioWorklet) 低延迟直解', '支持键鼠、10 指触控、中文 IME 桥、文本/图片粘贴、拖拽传文件与独立应用小窗', '支持 :19879 临时前台服务扫码 + 6 位会话码局域网免线激活，激活后自动切入投屏'],
    enBullets: ['WebCodecs VideoDecoder (H.264/HEVC) + AAC-LC AudioWorklet playback', 'Mouse, touch, CJK IME bridge, clipboard, and file transfer', 'Opt-in LAN Activation can hand off to a Web Cast session']
  },
  receiver: {
    path: 'receiver/src/io/github/lengsukq/opalcast/',
    zhTitle: 'OpalCast · 独立 Android 接收端',
    enTitle: 'OpalCast · Standalone Android Receiver',
    zhDesc: '独立 Android 接收应用，支持 Android 5.0 及以上设备；接收端无需启动 OpalDesk daemon。',
    enDesc: 'Standalone Android receiver for Android 5.0 and later. The receiving device does not need the OpalDesk daemon.',
    zhBullets: ['通过 mDNS 或手动方式发现发送端', '支持全屏接收和单应用浮动窗口', '悬浮窗、麦克风和摄像头等能力按需请求权限'],
    enBullets: ['Discover senders with mDNS or manual connection', 'Supports fullscreen receiving and standalone app windows', 'Overlay, microphone, and camera capabilities request permission when needed']
  },
  windows: {
    path: 'windows/src-tauri/',
    zhTitle: 'OpalCast Windows · Tauri 桌面控制端',
    enTitle: 'OpalCast Windows · Tauri Desktop Controller',
    zhDesc: 'Windows 10/11 x64 客户端复用 Web Cast 前端，并通过原生层提供发现、证书信任与 USB ADB 支持。',
    enDesc: 'Windows 10/11 x64 client reuses the Web Cast frontend and adds native discovery, certificate trust, and USB ADB support.',
    zhBullets: ['使用 WebView2 播放并处理输入', '首次连接后固定用户确认的 TLS 证书指纹', 'Windows 全屏冻结仍在排查'],
    enBullets: ['Uses WebView2 for playback and input', 'Pins the TLS fingerprint after the first approved connection', 'Fullscreen freeze is under investigation']
  }
};

/* Multi-Channel Activation & Build Code Studio Snippets */
export const CODE_SNIPPETS = {
  wireless: {
    zh: `# ① 本机内置无线调试（无需电脑、免 Root）
1. 在手机/平板安装最新版 OpalDesk APK 并打开 App
2. 进入「系统设置 → 开发者选项 → 开启无线调试 → 使用配对码配对设备」
3. 无需切出设置：在顶部通知栏直接输入 6 位配对码即可完成本机自激活
4. APK 内置 libadb.so 自动提取 assets/opaldesk.jar 并以 uid=2000 拉起守护进程`,
    en: `# 1. Built-in Wireless Debugging (No PC, Rootless)
1. Install and launch the latest OpalDesk APK on Android 11–17
2. Open Developer Options -> Wireless Debugging -> Pair device with pairing code
3. Enter the 6-digit pairing code directly in OpalDesk's notification prompt
4. Built-in libadb.so extracts assets/opaldesk.jar and starts uid=2000 daemon`
  },
  webact: {
    zh: `# ② Web 局域网免线激活（免数据线 · 免电脑装 ADB · 免切分屏）
1. 手机打开 OpalDesk → 激活 →「Web激活」→ 开启局域网激活服务（5 分钟自动关闭）
2. 用电脑 / 平板 Chrome 或 Edge 扫描二维码打开 https://lengsukq.github.io/OpalDesk/cast/
3. 手机停留在系统「无线调试 → 使用配对码配对设备」弹窗，浏览器自动发现配对端口
4. 在电脑端输入 6 位配对码一键激活，完成后自动开启无线共享并切入 Web 投屏画布`,
    en: `# 2. Web LAN Activation (No Cable, No PC ADB CLI, No Split-Screen)
1. Open OpalDesk on phone -> Activate -> "Web Activate" -> Start LAN Activation Service (5m timeout)
2. Scan the QR code with Chrome/Edge on PC or tablet (https://lengsukq.github.io/OpalDesk/cast/)
3. Leave phone on Android "Wireless Debugging -> Pair with pairing code"; browser auto-discovers ports
4. Type the 6-digit pairing code on PC to activate and seamlessly transition into live Web Cast`
  },
  shizuku: {
    zh: `# ③ Shizuku / Sui 一键激活（免电脑）
1. 确保设备已启动 Shizuku（无线调试模式或 Sui）
2. 打开 OpalDesk → 点击激活引导卡片中的「Shizuku 一键激活」
3. 授予 Shizuku 授权后自动校验签名并启动 OpalDeskDaemon（uid=2000）`,
    en: `# 3. Shizuku / Sui One-Tap Activation (No PC)
1. Ensure Shizuku (Wireless ADB or Sui) is running on the device
2. Open OpalDesk -> tap "Activate via Shizuku" in the activation modal
3. Grant Shizuku permission to verify signature and start OpalDeskDaemon (uid=2000)`
  },
  adb: {
    zh: `# ④ 电脑单行 ADB 激活命令（或搭配 USB 本地转发免证书 Web 投屏）
adb shell "(test ! -L /data/local/tmp/opaldesk && (mkdir -m 700 /data/local/tmp/opaldesk 2>/dev/null || test -d /data/local/tmp/opaldesk) && test -d /data/local/tmp/opaldesk && test -O /data/local/tmp/opaldesk && chmod 700 /data/local/tmp/opaldesk && test ! -L /data/local/tmp/opaldesk/bin && (mkdir -m 700 /data/local/tmp/opaldesk/bin 2>/dev/null || test -d /data/local/tmp/opaldesk/bin) && test -d /data/local/tmp/opaldesk/bin && test -O /data/local/tmp/opaldesk/bin && chmod 700 /data/local/tmp/opaldesk/bin && test ! -L /data/local/tmp/opaldesk/config && (mkdir -m 700 /data/local/tmp/opaldesk/config 2>/dev/null || test -d /data/local/tmp/opaldesk/config) && test -d /data/local/tmp/opaldesk/config && test -O /data/local/tmp/opaldesk/config && chmod 700 /data/local/tmp/opaldesk/config && test ! -L /data/local/tmp/opaldesk/logs && (mkdir -m 700 /data/local/tmp/opaldesk/logs 2>/dev/null || test -d /data/local/tmp/opaldesk/logs) && test -d /data/local/tmp/opaldesk/logs && test -O /data/local/tmp/opaldesk/logs && chmod 700 /data/local/tmp/opaldesk/logs && test ! -L /data/local/tmp/opaldesk/cache && (mkdir -m 700 /data/local/tmp/opaldesk/cache 2>/dev/null || test -d /data/local/tmp/opaldesk/cache) && test -d /data/local/tmp/opaldesk/cache && test -O /data/local/tmp/opaldesk/cache && chmod 700 /data/local/tmp/opaldesk/cache && test ! -L /data/local/tmp/opaldesk/backup && (mkdir -m 700 /data/local/tmp/opaldesk/backup 2>/dev/null || test -d /data/local/tmp/opaldesk/backup) && test -d /data/local/tmp/opaldesk/backup && test -O /data/local/tmp/opaldesk/backup && chmod 700 /data/local/tmp/opaldesk/backup) && rm -f /data/local/tmp/opaldesk/cache/opd_src.apk /data/local/tmp/opaldesk/bin/opaldesk.jar.new && pm path io.github.lengsukq.opaldesk | grep '^package:' | cut -d: -f2 | head -n1 | xargs cat > /data/local/tmp/opaldesk/cache/opd_src.apk && unzip -p /data/local/tmp/opaldesk/cache/opd_src.apk assets/opaldesk.jar > /data/local/tmp/opaldesk/bin/opaldesk.jar.new && rm -f /data/local/tmp/opaldesk/cache/opd_src.apk && chmod 444 /data/local/tmp/opaldesk/bin/opaldesk.jar.new && mv -f /data/local/tmp/opaldesk/bin/opaldesk.jar.new /data/local/tmp/opaldesk/bin/opaldesk.jar && (CLASSPATH=/data/local/tmp/opaldesk/bin/opaldesk.jar nohup app_process /data/local/tmp io.github.lengsukq.opaldesk.daemon.OpalDeskDaemon >>/data/local/tmp/opaldesk/logs/opaldesk.log 2>&1 </dev/null &)"

# 可选：USB 有线免证书直连 GitHub Pages Web 投屏端 (ws://127.0.0.1:19878/ws)
adb forward tcp:19878 localabstract:opaldesk_stream`,
    en: `# 4. One-Line PC ADB Activation (plus optional zero-cert USB Web Cast forward)
adb shell "(test ! -L /data/local/tmp/opaldesk && (mkdir -m 700 /data/local/tmp/opaldesk 2>/dev/null || test -d /data/local/tmp/opaldesk) && test -d /data/local/tmp/opaldesk && test -O /data/local/tmp/opaldesk && chmod 700 /data/local/tmp/opaldesk && test ! -L /data/local/tmp/opaldesk/bin && (mkdir -m 700 /data/local/tmp/opaldesk/bin 2>/dev/null || test -d /data/local/tmp/opaldesk/bin) && test -d /data/local/tmp/opaldesk/bin && test -O /data/local/tmp/opaldesk/bin && chmod 700 /data/local/tmp/opaldesk/bin && test ! -L /data/local/tmp/opaldesk/config && (mkdir -m 700 /data/local/tmp/opaldesk/config 2>/dev/null || test -d /data/local/tmp/opaldesk/config) && test -d /data/local/tmp/opaldesk/config && test -O /data/local/tmp/opaldesk/config && chmod 700 /data/local/tmp/opaldesk/config && test ! -L /data/local/tmp/opaldesk/logs && (mkdir -m 700 /data/local/tmp/opaldesk/logs 2>/dev/null || test -d /data/local/tmp/opaldesk/logs) && test -d /data/local/tmp/opaldesk/logs && test -O /data/local/tmp/opaldesk/logs && chmod 700 /data/local/tmp/opaldesk/logs && test ! -L /data/local/tmp/opaldesk/cache && (mkdir -m 700 /data/local/tmp/opaldesk/cache 2>/dev/null || test -d /data/local/tmp/opaldesk/cache) && test -d /data/local/tmp/opaldesk/cache && test -O /data/local/tmp/opaldesk/cache && chmod 700 /data/local/tmp/opaldesk/cache && test ! -L /data/local/tmp/opaldesk/backup && (mkdir -m 700 /data/local/tmp/opaldesk/backup 2>/dev/null || test -d /data/local/tmp/opaldesk/backup) && test -d /data/local/tmp/opaldesk/backup && test -O /data/local/tmp/opaldesk/backup && chmod 700 /data/local/tmp/opaldesk/backup) && rm -f /data/local/tmp/opaldesk/cache/opd_src.apk /data/local/tmp/opaldesk/bin/opaldesk.jar.new && pm path io.github.lengsukq.opaldesk | grep '^package:' | cut -d: -f2 | head -n1 | xargs cat > /data/local/tmp/opaldesk/cache/opd_src.apk && unzip -p /data/local/tmp/opaldesk/cache/opd_src.apk assets/opaldesk.jar > /data/local/tmp/opaldesk/bin/opaldesk.jar.new && rm -f /data/local/tmp/opaldesk/cache/opd_src.apk && chmod 444 /data/local/tmp/opaldesk/bin/opaldesk.jar.new && mv -f /data/local/tmp/opaldesk/bin/opaldesk.jar.new /data/local/tmp/opaldesk/bin/opaldesk.jar && (CLASSPATH=/data/local/tmp/opaldesk/bin/opaldesk.jar nohup app_process /data/local/tmp io.github.lengsukq.opaldesk.daemon.OpalDeskDaemon >>/data/local/tmp/opaldesk/logs/opaldesk.log 2>&1 </dev/null &)"

# Optional: Zero-cert wired USB loopback for GitHub Pages Web Cast (ws://127.0.0.1:19878/ws)
adb forward tcp:19878 localabstract:opaldesk_stream`
  },
  build: {
    zh: `# ⑤ 本地从源码编译、运行全量单元测试与部署
./scripts/init-signing.sh                         # 首次生成本地 PKCS12 签名证书
./gradlew :bridge:test :helper:testDebugUnitTest  # 全量纯 JVM 单元测试
node --test site/cast/test/*.test.mjs             # Web 被投屏端协议 & Annex-B 单测
./gradlew :helper:assembleRelease                 # 自动打包 assets/opaldesk.jar 并签名
./scripts/dev-deploy.sh --logs                    # 一键安装并拉起守护进程

# 编译原生 Swift 6 macOS 伴侣端
cd macos/OpalDeskMac && swift test && swift build -c release && ../../scripts/build-macos-app.sh --skip-build`,
    en: `# 5. Build, Test & Deploy from Source
./scripts/init-signing.sh                         # Initialize local PKCS12 key once
./gradlew :bridge:test :helper:testDebugUnitTest  # Run full JVM unit test suite
node --test site/cast/test/*.test.mjs             # Run Web Cast protocol & Annex-B tests
./gradlew :helper:assembleRelease                 # Auto-embeds assets/opaldesk.jar
./scripts/dev-deploy.sh --logs                    # Install APK & launch daemon

# Build native Swift 6 macOS Companion
cd macos/OpalDeskMac && swift test && swift build -c release && ../../scripts/build-macos-app.sh --skip-build`
  }
};

/* Bilingual Dictionary */
export const I18N = {
  zh: {
    nav_sim: '布局示意', nav_gallery: '真机实拍', nav_compare: '架构取舍', nav_features: '核心能力', nav_arch: '架构模块', nav_dl: '下载客户端',
    nav_3d: '3D 舞台', nav_web: 'Web 投屏端', theme_light: '晴霜浅色', theme_dark: '曜石暗色', nav_get: '查看下载',
    hero_badge: '双工作模式 · ANDROID 11–17 · 免 ROOT 优先 · Web Cast',
    hero_t1: '一窗一独立虚拟屏，', hero_t2: 'Android 桌面工作站。',
    hero_sub: '使用独立 VirtualDisplay 与客户端工作区管理 Android 窗口。可使用后台快照、外接显示器和跨设备接收端；具体显示、刷新率、编解码与输入能力取决于设备。',
    cta_dl: '查看所有客户端与下载', cta_web: '打开 Web 投屏端 / 局域网激活', cta_gallery: '浏览双机真机实拍', cta_3d: '前往 3D 交互舞台 →',
    sim_label: '交互式桌面布局示意（不连接 Android 设备）：', sim_canvas_label: '布局示意 · 非设备画面', sim_demo_status: '示意状态 · 未连接真实设备', lay_split2: '左右二分', lay_master: '主副 2:1', lay_cols3: '三列分屏', lay_grid4: '四宫格', lay_cascade: '阶梯自由层叠', lay_hib: '切换示意快照状态', sim_reset: '重置排布',
    release_tag: 'WORKSPACE · 双工作模式', release_title: '自由桌面，专注调度', release_desc: '普通桌面提供图标、小组件和自由窗口；台前调度（预览）提供独立任务组、智能分屏、布局记忆和自动隐藏 Dock。主题中心、设置搜索和控制中心让工作区更易掌控。台前调度仍需进一步真机验证。', release_link: '查看完整更新日志',
    gal_eyebrow: 'REAL HARDWARE CAPTURES · ZERO MOCKUPS', gal_title: '双机真机实拍，所见即所得',
    gal_desc: '以下 9 组真机截图来自 <strong>Xiaomi Pad 8 Pro（Android 17）</strong> 与 <strong>Xiaomi 14 Pro（Android 16）</strong>。点击截图可查看原始画面细节；设备版本与运行表现仅代表这组实拍。',
    hw_tab_title: '本机液态毛玻璃多窗工作站', hw_tab_light: '晴空浅色', hw_tab_dark: '曜石深色', hw_tab_ctrl: '控制中心', hw_tab_cast: '无线投屏', hw_tab_float: '独立小窗',
    hw_ph_title: '手机端精密触控板 & 投屏中枢', hw_ph_tp: '精密触控板', hw_ph_cast: '投屏态主控',
    flt_all: '全部实拍 (9)', flt_dex: '本机多窗桌面 (3)', flt_cast: '跨设备互投 & 小窗 (3)', flt_console: '主控台 & 设置 (3)',
    cmp_eyebrow: 'ARCHITECTURE TRADE-OFFS · 架构取舍', cmp_title: 'OpalDesk 如何管理窗口与显示资源？',
    cmp_desc: '以下对比说明 OpalDesk 的架构取舍；其他方案和设备的具体行为会因厂商与系统版本而异。',
    cmp_h_dim: '对比维度', cmp_h_opal: 'OpalDesk', cmp_h_old: '常见 Freeform + Overlay 方案', cmp_h_oem: '厂商桌面模式',
    cmp_r1_d: '窗口运行模式', cmp_r1_o: '<strong>标准 AOSP FULLSCREEN (1)</strong>，每个受管窗口使用独立 VirtualDisplay', cmp_r1_old: '窗口模式与权限要求取决于具体实现', cmp_r1_oem: '系统桌面功能由厂商提供',
    cmp_r2_d: '画面与标题栏合成', cmp_r2_o: '<strong>客户端工作区合成</strong>：窗口移动主要更新客户端几何，尺寸在提交后更新', cmp_r2_old: '内容与窗口装饰的协调方式依具体实现而异', cmp_r2_oem: '集成于系统桌面，布局与外观由厂商定义',
    cmp_r3_d: '多窗资源管理', cmp_r3_o: '<strong>VirtualDisplayPool 快照休眠</strong>：后台窗口可释放虚拟屏槽位；恢复速度与可用槽位因设备而异', cmp_r3_old: '窗口并发与资源策略取决于系统与应用', cmp_r3_oem: '窗口上限和恢复策略由厂商实现',
    cmp_r4_d: '跨设备互联', cmp_r4_o: '<strong>OpalCast Android、macOS、Windows 与 Web 控制端</strong>；各端能力不完全相同', cmp_r4_old: '常见方案通过各自协议或第三方应用连接', cmp_r4_oem: '功能依厂商生态开放情况而异',
    cmp_r5_d: '外接屏与物理键鼠', cmp_r5_o: '<strong>支持外接桌面与跨屏输入策略</strong>；分辨率、刷新率和回退能力取决于设备', cmp_r5_old: '外接屏和输入行为因 ROM 而异', cmp_r5_oem: '显示器与外设支持范围各不相同',
    cmp_r6_d: '权限与安全模型', cmp_r6_o: '<strong>免 Root 优先</strong>，shell 守护进程校验调用方 APK 签名', cmp_r6_old: '权限要求取决于具体实现', cmp_r6_oem: '由设备厂商提供系统级实现',
    feat_eyebrow: 'UNIVERSAL COMPOSITOR ARCHITECTURE', feat_title: '桌面、窗口与跨设备能力',
    feat_desc: '产品页面展示主要功能；受设备、Android 版本、ROM、网络和接收端影响的部分以实际连接结果为准。',
    f1_t: '自适应窗口与独立应用缩放', f1_d: '无需选择手机或平板模式。自由调整窗口大小，以百分比独立缩放应用界面并记忆设置。支持响应式布局的应用可利用大屏空间；部分应用需要重新加载才能切换布局。',
    f2_t: 'VirtualDisplayPool 快照休眠', f2_d: '活动窗口使用实时显示屏；非活动窗口可保存 TaskSnapshot 并释放槽位。Android 版本、ROM、内存和任务状态会影响可用槽位与恢复时间。',
    f3_t: 'Android、桌面端与 Web 接收', f3_d: '通过授权和加密连接共享桌面或单个应用。可选 Android、macOS、Windows 或 <a href="./cast/" style="color:var(--accent-text);text-decoration:underline">Web 接收端</a>；编解码、剪贴板和输入能力因接收端而异。',
    f4_t: '触控板、键鼠路由与屏幕控制', f4_d: '投屏时可将主机用作触控板，并切换实体鼠标的输入目标。可用动作和刷新率由设备与会话模式决定。',
    f5_t: '跨屏输入与兼容回退', f5_d: '支持触摸、键盘、鼠标、滚轮和手写笔路由。ROM 限制跨屏注入时，设备条件允许的情况下可尝试 <code>/dev/uhid</code> 回退。',
    f6_t: '免 Root 优先激活与安全更新', f6_d: '支持本机 Wireless Debugging、<strong>Web 局域网激活</strong>、Shizuku/Sui 和电脑 ADB；daemon 校验主机 APK 签名，应用内更新校验 SHA-256 和包名。',
    arch_eyebrow: 'CLEAN MODULAR ARCHITECTURE', arch_title: '架构模块（点击查看职责）',
    arch_desc: '图示展示主要运行模块与接收端。平台适配和能力差异由各端代码处理。',
    arch_bus_ipc: '↕ 签名 SHA-256 双向鉴权 Binder IPC · GL_TEXTURE_EXTERNAL_OES 零拷贝 ↕',
    arch_bus_stream: '↕ HEVC/H.264 + AAC · Wi-Fi TLS 1.3 / WSS WebSocket / USB ADB 端口转发 ↕',
    dl_eyebrow: 'MIT OPEN SOURCE', dl_title: '被控设备选 OpalDesk，控制设备选 OpalCast',
    dl_desc: '主机端支持 Android 11–17；另有 Android 接收端、macOS 与 Windows 客户端，以及 Web 接收端。请查看各客户端的系统要求。',
    dl_android_t: 'OpalDesk Android 主机端 (APK)',
    dl_android_d: '已内嵌同签名守护进程 <code>opaldesk.jar</code>，支持本机多窗、外接显示器、跨设备互投、Web 局域网激活服务与应用内自动校验更新。',
    dl_cast_t: 'OpalCast Android 控制端 (APK)', dl_cast_d: '独立 Android 接收应用，Android 5.0 及以上；接收设备无需激活 OpalDesk daemon。',
    dl_mac_t: 'OpalCast macOS 控制端 (ZIP)',
    dl_mac_d: '纯原生 Swift 6 macOS 接收伴侣端，支持 USB / Wi-Fi TLS 低延迟 HEVC 视频与 AAC 音频串流、双向剪贴板与快捷映射。',
    dl_windows_t: 'OpalCast Windows 控制端', dl_windows_d: 'Windows 10/11 x64 桌面客户端，使用 Tauri v2 与 WebView2。',
    dl_web_t: 'OpalCast Web 控制端 & 局域网激活',
    dl_web_d: 'Windows / Linux / macOS / 平板浏览器打开即用：支持 H.264/HEVC WebCodecs 硬解、AAC 音频、键鼠触控中文输入与免数据线扫码远程激活引擎。',
    dl_android_btn: '前往 Releases 下载最新 APK', dl_cast_btn: '前往 Releases 查看 OpalCast', dl_mac_btn: '前往 Releases 查看 macOS 伴侣端', dl_windows_btn: '前往 Releases 查看 Windows 客户端', dl_web_btn: '立即打开 Web 投屏端 →',
    tab_wireless: '① 本机无线调试', tab_webact: '② Web 局域网激活', tab_shizuku: '③ Shizuku / Sui', tab_adb: '④ 电脑单行 ADB', tab_build: '⑤ 源码编译测试',
    btn_copy: '复制命令', ft_web: 'Web 被投屏端', ft_3d: '3D 舞台主页'
  },
  en: {
    nav_sim: 'Layout Demo', nav_gallery: 'Device Photos', nav_compare: 'Architecture', nav_features: 'Features', nav_arch: 'Modules', nav_dl: 'Downloads',
    nav_3d: '3D Stage', nav_web: 'Web Cast', theme_light: 'Light Frost', theme_dark: 'Obsidian', nav_get: 'View Downloads',
    hero_badge: 'DUAL WORK MODES · ANDROID 11–17 · ROOTLESS-FIRST · WEB CAST',
    hero_t1: 'One VirtualDisplay per window.', hero_t2: 'Universal Android desktop workstation.',
    hero_sub: 'Manage Android windows with separate VirtualDisplays and a client workspace. Background snapshots, external displays, and cross-device receivers are available; display, refresh rate, codecs, and input depend on the device.',
    cta_dl: 'View all clients & downloads', cta_web: 'Open Web Cast & LAN Activation', cta_gallery: 'Browse Real Hardware Captures', cta_3d: 'Enter 3D WebGL Stage →',
    sim_label: 'Interactive layout illustration (no Android device connection):', sim_canvas_label: 'Layout demo · not a device display', sim_demo_status: 'Illustrative state · no device connected', lay_split2: '50/50 Split', lay_master: 'Master 2:1', lay_cols3: '3 Columns', lay_grid4: '2×2 Grid', lay_cascade: 'Free Cascade', lay_hib: 'Toggle snapshot illustration', sim_reset: 'Reset',
    release_tag: 'WORKSPACE · TWO MODES', release_title: 'A free desktop. A focused stage.', release_desc: 'Desktop mode offers icons, widgets and free windows. Stage Manager (preview) adds dedicated task groups, assisted split view, layout memory and an auto-hide Dock. Personalize your workspace with the theme center, searchable settings and Control Center. Stage Manager still requires further device validation.', release_link: 'Read the full changelog',
    gal_eyebrow: 'REAL HARDWARE CAPTURES · ZERO MOCKUPS', gal_title: 'Captured live on real devices.',
    gal_desc: 'All 9 screenshots were captured directly from <strong>Xiaomi Pad 8 Pro (Android 17)</strong> and <strong>Xiaomi 14 Pro (Android 16)</strong> running OpalDesk. Click any image to inspect full-resolution Liquid Glass details.',
    hw_tab_title: 'Local Liquid Glass Multi-Window Workstation', hw_tab_light: 'Light Frost', hw_tab_dark: 'Obsidian Dark', hw_tab_ctrl: 'Control Center', hw_tab_cast: 'Desktop Cast', hw_tab_float: 'Floating App',
    hw_ph_title: 'Phone Precision Trackpad & Cast Hub', hw_ph_tp: 'Trackpad', hw_ph_cast: 'Casting State',
    flt_all: 'All Captures (9)', flt_dex: 'Multi-Window Desk (3)', flt_cast: 'Cross-Device & Float (3)', flt_console: 'Console & Settings (3)',
    cmp_eyebrow: 'ARCHITECTURE TRADE-OFFS', cmp_title: 'How does OpalDesk manage windows and displays?',
    cmp_desc: 'This comparison describes OpalDesk design choices. Other implementations and device behavior vary by vendor and system version.',
    cmp_h_dim: 'Dimension', cmp_h_opal: 'OpalDesk', cmp_h_old: 'Common Freeform + Overlay Designs', cmp_h_oem: 'Vendor Desktop Modes',
    cmp_r1_d: 'Windowing Mode', cmp_r1_o: '<strong>Standard AOSP FULLSCREEN (1)</strong>, one dedicated VirtualDisplay per managed window', cmp_r1_old: 'Window mode and permission requirements depend on the implementation', cmp_r1_oem: 'System desktop features are provided by the vendor',
    cmp_r2_d: 'Chrome Composition', cmp_r2_o: '<strong>Client workspace composition</strong>: movement updates client geometry; size applies after commit', cmp_r2_old: 'Coordination between app content and chrome depends on the implementation', cmp_r2_oem: 'Integrated with the system desktop; layout and chrome are vendor-defined',
    cmp_r3_d: 'Display Resource Management', cmp_r3_o: '<strong>VirtualDisplayPool snapshots</strong>: background windows can release slots; capacity and restore time vary by device', cmp_r3_old: 'Window concurrency and resource policy depend on system and app', cmp_r3_oem: 'Window limits and restore policy are vendor-defined',
    cmp_r4_d: 'Cross-Device Cast', cmp_r4_o: '<strong>OpalCast controllers for Android, macOS, Windows, and Web</strong>; capabilities vary by client', cmp_r4_old: 'Common solutions use their own protocols or third-party apps', cmp_r4_oem: 'Features depend on the vendor ecosystem',
    cmp_r5_d: 'External & Mouse', cmp_r5_o: '<strong>External workstation and cross-display input policies</strong>; modes depend on the device', cmp_r5_old: 'External display and input behavior vary by ROM', cmp_r5_oem: 'Monitor and peripheral support varies',
    cmp_r6_d: 'Security & Perms', cmp_r6_o: '<strong>Rootless-first</strong>; the shell daemon verifies the host APK signature', cmp_r6_old: 'Permission requirements depend on the implementation', cmp_r6_oem: 'System implementation is provided by the device vendor',
    feat_eyebrow: 'UNIVERSAL COMPOSITOR ARCHITECTURE', feat_title: 'Desktop, window, and cross-device features',
    feat_desc: 'These are the main product capabilities. Actual support depends on the device, Android version, ROM, network, and receiver.',
    f1_t: 'Adaptive Windows and Per-App Scaling', f1_d: 'Resize windows freely without choosing phone or tablet presets. Adjust and remember each app’s interface scale as a percentage. Responsive apps can use more space; some need to reload to switch layouts.',
    f2_t: 'VirtualDisplayPool Snapshot Hibernation', f2_d: 'Active windows use live displays; inactive windows can keep TaskSnapshots and release slots. Android version, ROM, memory, and task state affect capacity and restore time.',
    f3_t: 'Android, Desktop, and Web Receivers', f3_d: 'Share a desktop or app through an approved encrypted session. Choose Android, macOS, Windows, or the <a href="./cast/" style="color:var(--accent-text);text-decoration:underline">Web receiver</a>; codec, clipboard, and input support varies by client.',
    f4_t: 'Trackpad, Mouse Routing, and Display Controls', f4_d: 'Use the host as a trackpad during casting and switch the target for a physical mouse. Available actions and refresh rate depend on the device and session.',
    f5_t: 'Cross-Display Input and Compatibility Fallback', f5_d: 'Routes touch, keyboard, mouse, scroll, and stylus input. Where device access permits, <code>/dev/uhid</code> can be used when a ROM blocks cross-display injection.',
    f6_t: 'Rootless-First Activation and Verified Updates', f6_d: 'Supports on-device Wireless Debugging, <strong>Web LAN activation</strong>, Shizuku/Sui, and computer ADB. The daemon verifies the host APK signature; in-app updates check SHA-256 and package name.',
    arch_eyebrow: 'CLEAN MODULAR ARCHITECTURE', arch_title: 'Architecture modules (select one to inspect)',
    arch_desc: 'The diagram shows the main runtime modules and receivers. Platform adapters handle device-specific capabilities.',
    arch_bus_ipc: '↕ SHA-256 Verified Binder IPC · Zero-Copy GL_TEXTURE_EXTERNAL_OES ↕',
    arch_bus_stream: '↕ HEVC/H.264 + AAC · Wi-Fi TLS 1.3 / WSS WebSocket / USB ADB Forwarding ↕',
    dl_eyebrow: 'MIT OPEN SOURCE', dl_title: 'OpalDesk for the host, OpalCast for controllers',
    dl_desc: 'The host supports Android 11–17, with separate Android, macOS, and Windows receivers plus a Web receiver. Check each client’s system requirements.',
    dl_android_t: 'OpalDesk Android Host (APK)',
    dl_android_d: 'Embeds matching signed <code>opaldesk.jar</code> daemon. Supports local multi-window workstation, external monitors, cross-device casting, Web LAN activation & verified GitHub OTA.',
    dl_cast_t: 'OpalCast Android Controller (APK)', dl_cast_d: 'Standalone Android receiver for Android 5.0 and later. The receiving device does not need the OpalDesk daemon.',
    dl_mac_t: 'OpalCast macOS Controller (ZIP)',
    dl_mac_d: 'Pure native Swift 6 macOS companion app featuring USB & Wi-Fi TLS low-latency HEVC video, AAC audio, clipboard sync, and Command→Ctrl mapping.',
    dl_windows_t: 'OpalCast Windows Controller', dl_windows_d: 'Windows 10/11 x64 desktop client built with Tauri v2 and WebView2.',
    dl_web_t: 'OpalCast Web Controller & LAN Activation',
    dl_web_d: 'Open directly in Chrome/Edge on Windows, Linux, macOS, or tablets: WebCodecs H.264/HEVC + AAC audio, mouse/touch/CJK IME, file drop, and cable-free QR LAN engine activation.',
    dl_android_btn: 'Download Latest APK on Releases', dl_cast_btn: 'View OpalCast Releases', dl_mac_btn: 'View macOS Releases', dl_windows_btn: 'View Windows Releases', dl_web_btn: 'Launch Web Cast Receiver →',
    tab_wireless: '① On-Device Wireless ADB', tab_webact: '② Web LAN Activation', tab_shizuku: '③ Shizuku / Sui', tab_adb: '④ One-Line PC ADB', tab_build: '⑤ Build from Source',
    btn_copy: 'Copy', ft_web: 'Web Cast Receiver', ft_3d: '3D Interactive Stage'
  }
};
