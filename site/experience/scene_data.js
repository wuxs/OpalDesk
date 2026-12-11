/* ==========================================================================
   OpalDesk 3D Stage Static Data, Bilingual Dictionary & Three.js Loader
   ========================================================================== */

export const THEME_KEY = 'opaldesk-showcase-theme-v1';
export const LANG_KEY = 'opaldesk-showcase-lang-v1';

const ESM_CANDIDATES = [
  'https://registry.npmmirror.com/three/0.170.0/files/build/three.module.js',
  'https://cdn.jsdelivr.net/npm/three@0.170.0/build/three.module.js'
];
const UMD_CANDIDATES = [
  'https://registry.npmmirror.com/three/0.158.0/files/build/three.min.js',
  'https://cdn.bootcdn.net/ajax/libs/three.js/0.158.0/three.min.js',
  'https://cdnjs.cloudflare.com/ajax/libs/three.js/0.158.0/three.min.js'
];

/* Stage 02: Illustrative VirtualDisplayPool states using generated workspace interfaces. */
export const POOL_SLOTS = [
  { id: 'win-1', zh: '浅色桌面 · 示例', en: 'Light Desk · Example', titleZh: '晴空浅色工作站', titleEn: 'Light Workstation', sub: 'VirtualDisplay · Demo', live: true, accent: '#0071E3', shot: 'dexLight' },
  { id: 'win-2', zh: '深色桌面 · 示例', en: 'Dark Desk · Example', titleZh: '曜石深色工作站', titleEn: 'Dark Workstation', sub: 'VirtualDisplay · Demo', live: true, accent: '#22B8CF', shot: 'dexDark' },
  { id: 'win-3', zh: '控制中心 · 示例', en: 'Control · Example', titleZh: '桌面控制中心', titleEn: 'Control Center', sub: 'DPI 配置示例', live: true, accent: '#5E7CE2', shot: 'dexCtrlDark' },
  { id: 'win-4', zh: '无线投屏 · 示例', en: 'Wireless Cast · Example', titleZh: '手机→平板无线桌面', titleEn: 'Wireless Desktop Cast', sub: '无线会话示例', live: true, accent: '#2997FF', shot: 'castDesktop' },
  { id: 'win-5', zh: '主控台 · 快照', en: 'Console · Snap', titleZh: '工作站主控台', titleEn: 'Console', sub: 'TaskSnapshot · 状态示例', live: false, accent: '#30D158', shot: 'console' },
  { id: 'win-6', zh: '设置中心 · 快照', en: 'Settings · Snap', titleZh: '输入与配额设置', titleEn: 'Settings', sub: 'TaskSnapshot · 状态示例', live: false, accent: '#34D399', shot: 'settings' }
];

export const TOPO_PRESETS = {
  cast: {
    zhQuote: '“手机与平板可通过局域网共享桌面；发送端也可提供触控板操作，能力取决于设备和连接。”',
    enQuote: '"A phone and tablet can share a desktop over LAN, with trackpad controls available on the sender. Support depends on the devices and connection."',
    zhMeta: 'Wi-Fi TLS 1.3 · TOFU 指纹 · OpalPeerCastMutex 单向防环锁',
    enMeta: 'Wi-Fi TLS 1.3 · TOFU Fingerprint · OpalPeerCastMutex Anti-Loop Lock'
  },
  float: {
    zhQuote: '“无需切换桌面，手机端应用直接以 macOS 液态毛玻璃小窗飞跃悬浮于平板之上，1:1 宿主 DPI 超采样清晰锐利。”',
    enQuote: '"Any phone app lifts into a macOS Liquid Glass floating window hovering directly over your tablet at razor-sharp 1:1 host DPI."',
    zhMeta: 'PeerFloatingAppService · TYPE_IME_REQUEST 跨端输入法自动转发',
    enMeta: 'PeerFloatingAppService · TYPE_IME_REQUEST Remote IME Forwarding'
  },
  mac: {
    zhQuote: '“USB-C / HDMI 视频输出取决于设备、扩展坞与显示器；也可通过 Swift 6 Mac 伴侣端或 Web 浏览器接收桌面与声音。”',
    enQuote: '"USB-C / HDMI output depends on the device, dock, and monitor. The Swift 6 Mac companion or Web receiver can also receive desktop video and audio."',
    zhMeta: 'ExternalMonitor · OpalCast macOS Swift 6 · GitHub Pages WebCodecs 接收端',
    enMeta: 'ExternalMonitor · OpalCast macOS Swift 6 · GitHub Pages WebCodecs Receiver'
  }
};

export const WAFER_SPECS = [
  {
    id: 'wafer-mac',
    y: 1.56,
    z: 0.30,
    accent: '#D99B43',
    zh: 'LAYER 04 · OpalCast macOS (Swift 6) / Web 浏览器端 & 2K/4K 外接屏',
    en: 'LAYER 04 · OpalCast macOS (Swift 6) / Web Receiver & 2K/4K Monitor',
    tag: '04 · OUTPUT',
    title: 'Mac · Web 接收端 · 2K/4K 外接屏',
    sub: 'Swift 6 原生端 · GitHub Pages WebCodecs + WSS · 双向剪贴板',
    pill: 'HEVC · WSS'
  },
  {
    id: 'wafer-helper',
    y: 0.52,
    z: 0.10,
    accent: '#2997FF',
    zh: 'LAYER 03 · :helper 客户端 Compose GPU 合成工作区',
    en: 'LAYER 03 · :helper Compose GPU Workspace',
    tag: '03 · CLIENT',
    title: 'OpalCompositorWorkspace',
    sub: '窗口内容与客户端 chrome 同场景绘制 · 提交后调整尺寸',
    pill: 'GPU Composition'
  },
  {
    id: 'wafer-pool',
    y: -0.52,
    z: -0.10,
    accent: '#30D158',
    zh: 'LAYER 02 · VirtualDisplayPool LRU 休眠池 + InputManager / uhid',
    en: 'LAYER 02 · VirtualDisplayPool LRU + InputManager & /dev/uhid',
    tag: '02 · ENGINE',
    title: 'VirtualDisplayPool & InputRouter',
    sub: '标准 FULLSCREEN (1) · 快照休眠 · /dev/uhid 条件回退',
    pill: 'LRU · /dev/uhid'
  },
  {
    id: 'wafer-daemon',
    y: -1.56,
    z: -0.30,
    accent: '#5E7CE2',
    zh: 'LAYER 01 · :bridge Shell 守护进程（强制降权 uid=2000 · SHA-256 鉴权）',
    en: 'LAYER 01 · :bridge Shell Daemon (uid=2000 · SHA-256 Verified)',
    tag: '01 · DAEMON',
    title: 'OpalDeskDaemon · uid=2000',
    sub: 'Java 11 · shell 降权 · APK 签名校验',
    pill: 'SHA-256 IPC'
  }
];

export const STAGE_TAGS = {
  zh: [
    '00 · 交互式 3D 工作站',
    '01 · 双工作模式与窗口引擎',
    '02 · LRU 快照休眠窗口廊',
    '03 · 手机↔平板↔Mac 空间互联',
    '04 · 四层立式免 Root 架构',
    '05 · 下载最新版与开源共建'
  ],
  en: [
    '00 · INTERACTIVE 3D WORKSTATION',
    '01 · TWO WORK MODES',
    '02 · LRU SNAPSHOT CAROUSEL',
    '03 · PHONE ↔ TABLET ↔ MAC CAST',
    '04 · 4-TIER ROOTLESS ARCHITECTURE',
    '05 · DOWNLOAD LATEST & OPEN SOURCE'
  ]
};

export const I18N = {
  zh: {
    ch_0: '序章 · 交互式 3D 工作站',
    ch_1: '自由桌面 · 台前调度 · 窗口引擎',
    ch_2: 'VirtualDisplayPool LRU 快照窗口廊',
    ch_3: '跨设备无线投屏 · 独立小窗与触控板',
    ch_4: '四层立式架构 · 免 Root 降权守护',
    ch_5: '获取最新 APK / Mac 伴侣端',
    nav_overview: '2D 详解',
    nav_web: 'Web 投屏端',
    theme_light: '晴霜浅色',
    theme_dark: '曜石暗色',
    sound_on: '音效',
    sound_off: '静音',
    btn_play: '自动导览',
    btn_pause: '暂停导览',
    nav_get: '下载 APK',
    rail_0: '00 · 交互式工作站',
    rail_1: '01 · 双工作模式',
    rail_2: '02 · 虚拟屏池窗口廊',
    rail_3: '03 · 跨设备空间互投',
    rail_4: '04 · 四层架构晶圆',
    rail_5: '05 · 下载与开源',
    s0_eyebrow: '双工作模式 · ANDROID 11–17 · 免 ROOT 优先 · MIT 开源',
    s0_title: '<span class="title-clause">自由桌面，专注调度。</span><span class="title-clause">重塑安卓桌面工作站。</span>',
    s0_desc: '<span class="prose-clause">以独立 VirtualDisplay 和客户端工作区管理 Android 窗口。</span><span class="prose-clause">可连接 Android、macOS、Windows 与 Web 接收端；具体显示与输入能力取决于设备。</span>',
    s0_trigger: '切换 3D 分层爆炸视图',
    s0_web_cta: '打开 Web 投屏端 / 局域网激活',
    s0_overview_cta: '查看 2D 真机画廊与布局示意',
    s0_scroll: '向下滚动或拖动背景旋转机身 · 支持 ↑ / ↓ 与 1–6 快捷键',
    s1_eyebrow: '01 / 05 · WORKSPACE',
    s1_title: '一种引擎，<br/>两种工作方式。',
    s1_desc: '从自由桌面到专注的台前调度。任务组、窗口吸附与智能分屏共享一套独立虚拟屏引擎；自由调整窗口，独立设置应用界面大小，无需选择手机或平板显示模式。',
    mode_desktop: '自由桌面', mode_stage: '台前调度', mode_split: '智能分屏', mode_engine: '窗口引擎',
    mode_caption: '直接点击屏幕上的应用、任务组或 Dock，拖动分屏中线。网页模拟，不连接真实设备。',
    s1_m1: '窗口移动主要更新客户端位置',
    s1_m2: '自动布局 · 独立百分比缩放',
    s1_m3: '支持浅色与深色主题',
    s1_link: '查看 2D 页面交互式布局示意',
    s2_eyebrow: '02 / 05 · VIRTUALDISPLAYPOOL LRU',
    s2_title: '管理虚拟屏资源，<br/>为非活动窗口保存快照。',
    s2_desc: '左侧 3D 弧形窗口廊示意 VirtualDisplayPool：卡片在活动与快照状态间切换。真实设备的可用槽位和恢复耗时取决于 Android 版本、ROM 与应用。',
    s2_link: '浏览小米平板 8 Pro & 小米 14 Pro 全套真机实拍',
    s3_eyebrow: '03 / 05 · OPALCAST · MAC · WEB',
    s3_title: '手机、平板与多端接收器，<br/>通过网络连接与协同。',
    s3_desc: '手机与平板可共享桌面或单个应用，并可连接 macOS、Windows 与 Web 接收端。实际显示、编解码和输入能力取决于设备与客户端：',
    t_cast: '手机 → 平板无线桌面 + 手机精密触控板',
    t_float: '跨设备单应用悬浮小窗从手机飞跃至平板',
    t_mac: 'USB-C 2K/4K 外接满屏 + Mac 原生端 & Web 浏览器端',
    s3_web_link: '立即打开 Web 被投屏端（免安装浏览器直连）',
    s3_link: '查看真机投屏、独立小窗与触控板实拍画廊',
    s4_eyebrow: '04 / 05 · FOUR-WAFER ROOTLESS STACK',
    s4_title: '分层架构，<br/>免 Root 优先运行。',
    s4_desc: '从 shell 守护进程、VirtualDisplayPool 与输入路由，到 Android 客户端工作区和 Android、macOS、Windows、Web 接收端，悬停左侧任意晶圆层可查看职责。',
    s4_m1: '守护进程以 shell 身份运行',
    s4_m2: '设备条件允许时使用 /dev/uhid 回退',
    s4_m3: 'APK SHA-256 鉴权 + GitHub OTA',
    s4_link: '查阅四端模块源码与架构检视台',
    s5_eyebrow: 'OPALDESK · ANDROID 11–17 · MACOS · WINDOWS · WEB · MIT',
    s5_title: '<span class="title-clause">Android 桌面工作站，</span><span class="title-clause">连接多种接收端。</span>',
    s5_desc: 'MIT 永久开源免费，内置无线调试与 Web 局域网扫码免线激活，应用内直连 GitHub Releases 自动校验升级。',
    s5_cta_apk: '查看所有客户端与下载',
    s5_cta_web: '打开 Web 投屏端 & 局域网激活 →',
    s5_cta_home: '进入 2D 实拍画廊与布局示意 →',
    p_web: 'Web 被投屏端 & 局域网激活',
    p_sim: '交互式布局示意',
    p_gallery: '双机真机实拍画廊',
    p_compare: '架构路线对比',
    p_features: '核心特性总览',
    p_arch: '四端架构蓝图',
    p_dl: '多通道激活指南'
  },
  en: {
    ch_0: 'Prologue · Interactive 3D Workstation',
    ch_1: 'Desktop · Stage Manager · Window Engine',
    ch_2: 'VirtualDisplayPool LRU Snapshot Carousel',
    ch_3: 'Spatial Phone ↔ Tablet ↔ Mac ↔ Web Casting',
    ch_4: '4-Tier Rootless uid=2000 Architecture',
    ch_5: 'Download Latest APK, Mac App & Web Cast',
    nav_overview: '2D View',
    nav_web: 'Web Cast',
    theme_light: 'Light Frost',
    theme_dark: 'Obsidian',
    sound_on: 'Sound',
    sound_off: 'Muted',
    btn_play: 'Auto Tour',
    btn_pause: 'Pause Tour',
    nav_get: 'Get APK',
    rail_0: '00 · Interactive Workstation',
    rail_1: '01 · Work Modes',
    rail_2: '02 · LRU Carousel',
    rail_3: '03 · Spatial Cast',
    rail_4: '04 · 4-Wafer Arch',
    rail_5: '05 · Download',
    s0_eyebrow: 'DUAL WORK MODES · ANDROID 11–17 · ROOTLESS-FIRST · MIT OPEN SOURCE',
    s0_title: '<span class="title-clause">A free desktop. A focused stage.</span><span class="title-clause">Android desktop, reborn.</span>',
    s0_desc: '<span class="prose-clause">Android windows run on separate VirtualDisplays and are arranged in the client workspace.</span><span class="prose-clause">Connect Android, macOS, Windows, or Web receivers; display and input support varies by device.</span>',
    s0_trigger: 'Toggle 3D Exploded Layer View',
    s0_web_cta: 'Open Web Cast & LAN Activation',
    s0_overview_cta: 'Open 2D Gallery & Layout Illustration',
    s0_scroll: 'Scroll or drag stage to inspect hardware · Keys ↑ / ↓ & 1–6',
    s1_eyebrow: '01 / 05 · WORKSPACE',
    s1_title: 'One engine.<br/>Two ways to work.',
    s1_desc: 'Move from a free desktop to a focused stage. Task groups, snapping and assisted split view share one virtual-display engine. Resize windows and scale each app independently without phone or tablet display presets.',
    mode_desktop: 'Desktop', mode_stage: 'Stage', mode_split: 'Split view', mode_engine: 'Engine',
    mode_caption: 'Click apps, task groups or the Dock on the screen. Drag the split divider. Browser simulation, not a device connection.',
    s1_m1: 'Window movement updates client geometry',
    s1_m2: 'Adaptive layout · Per-app scale',
    s1_m3: 'Light / dark display examples',
    s1_link: 'View the interactive 2D layout illustration',
    s2_eyebrow: '02 / 05 · VIRTUALDISPLAYPOOL LRU',
    s2_title: 'Manage display resources.<br/>Keep snapshots for inactive windows.',
    s2_desc: 'The 3D window arc illustrates VirtualDisplayPool states. Available slots and restore time vary with Android version, ROM, and app behavior.',
    s2_link: 'Browse all 9 real Xiaomi Pad 8 Pro & Xiaomi 14 Pro captures',
    s3_eyebrow: '03 / 05 · OPALCAST · MAC · WEB',
    s3_title: 'Phone, tablet, and receiver clients.<br/>Connected across devices.',
    s3_desc: 'Share a desktop or single app between Android devices, or connect macOS, Windows, and Web receivers. Display, codec, and input support depend on the device and client:',
    t_cast: 'Phone → Tablet Wireless Desktop + Precision Trackpad',
    t_float: 'Standalone Floating App Lifting from Phone to Tablet',
    t_mac: 'USB-C 2K/4K Monitor + Native Mac App & Web Browser Cast',
    s3_web_link: 'Launch Web Cast Receiver (Zero-Install Browser)',
    s3_link: 'Inspect live casting, floating app & trackpad captures',
    s4_eyebrow: '04 / 05 · FOUR-WAFER ROOTLESS STACK',
    s4_title: 'Layered architecture.<br/>Rootless-first operation.',
    s4_desc: 'Explore the shell daemon, VirtualDisplay pool, input router, Android workspace, and Android, macOS, Windows, and Web receivers by hovering over a layer.',
    s4_m1: 'Daemon runs as Android shell',
    s4_m2: 'Conditional /dev/uhid fallback',
    s4_m3: 'SHA-256 Binder auth + GitHub OTA',
    s4_link: 'Open Multi-Tier Module Inspector on 2D Page',
    s5_eyebrow: 'OPALDESK · ANDROID 11–17 · MACOS · WINDOWS · WEB · MIT',
    s5_title: '<span class="title-clause">An Android desktop workstation.</span><span class="title-clause">Connect compatible receiver clients.</span>',
    s5_desc: 'Free MIT open source. Activate with built-in Wireless Debugging or QR-guided Web LAN Activation, with SHA-256 verified GitHub Releases OTA.',
    s5_cta_apk: 'View all clients & downloads',
    s5_cta_web: 'Open Web Cast & LAN Activation →',
    s5_cta_home: 'Open the 2D gallery & layout illustration →',
    p_web: 'Web Cast & LAN Activation',
    p_sim: 'Interactive Layout Demo',
    p_gallery: 'Real Device Gallery',
    p_compare: 'Architecture Compare',
    p_features: 'Core Capabilities',
    p_arch: 'System Blueprint',
    p_dl: 'Activation Guide'
  }
};

function loadScript(src, timeoutMs = 1500) {
  return new Promise((resolve, reject) => {
    if (window.THREE && window.THREE.WebGLRenderer) return resolve(window.THREE);
    const s = document.createElement('script');
    const timer = setTimeout(() => { s.remove(); reject(new Error('timeout')); }, timeoutMs);
    s.src = src;
    s.async = true;
    s.onload = () => {
      clearTimeout(timer);
      if (window.THREE && window.THREE.WebGLRenderer) resolve(window.THREE);
      else reject(new Error('no THREE'));
    };
    s.onerror = () => { clearTimeout(timer); s.remove(); reject(new Error('err')); };
    document.head.appendChild(s);
  });
}

export async function loadThree() {
  if (window.THREE && window.THREE.WebGLRenderer) return window.THREE;
  for (const url of ESM_CANDIDATES) {
    try {
      const mod = await Promise.race([
        import(url),
        new Promise((_, rej) => setTimeout(() => rej(new Error('timeout')), 1600))
      ]);
      if (mod && mod.WebGLRenderer) return mod;
    } catch (_) {}
  }
  for (const url of UMD_CANDIDATES) {
    try {
      const t = await loadScript(url, 1700);
      if (t && t.WebGLRenderer) return t;
    } catch (_) {}
  }
  return null;
}
