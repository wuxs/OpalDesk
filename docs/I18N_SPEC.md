# OpalDesk 跨端国际化规范

适用于当前源码版本 **1.0.31**。本文维护 OpalDesk Android 核心主机、OpalCast Android、macOS、Windows 和 Web 控制客户端的语言策略；3D/2D 产品展示页使用自己的双语文案数据。

## 1. 支持语言与默认策略

- 支持简体中文与 English。
- 默认设置为跟随系统/浏览器语言。
- 中文语言标签（例如 zh-CN、zh-Hans、zh-TW、zh-HK、zh-SG、zh_CN）统一显示简体中文。
- 其他语言标签回退到 English。
- 客户端设置允许用户手动选择跟随系统、简体中文或 English；手动选择需保存在各客户端自己的设置中。

解析顺序：

1. 读取客户端明确保存的语言选择。
2. 若为中文标签，解析为简体中文；若为英文标签，解析为 English。
3. 否则读取系统或浏览器语言。任何以 zh 开头的标签解析为简体中文，其他语言解析为 English。

## 2. 客户端边界

- Android 主机端的语言策略位于 helper 的本地化与偏好代码。
- Android OpalCast 接收端独立管理其偏好。
- macOS 使用 SwiftPM bundle localization。
- Web Cast 与 Windows 共享 site/cast/js/i18n.js；Windows 打包前将 Web 前端同步到 windows/dist/。
- 3D/2D 展示页的词条分别维护在 site/experience/scene_data.js 与 site/app_data.js。不要将产品展示页的静态用词误认为客户端运行时的单一真相来源。

新增或调整界面文案时，检查所有目标客户端、窄屏布局、按钮长度、快捷键标签和辅助功能名称。关键术语应在各端保持一致；各端可以依平台习惯调整句式。

## 3. 术语表

| 简体中文 | English |
| --- | --- |
| 跟随系统 | Follow System |
| 简体中文 | Simplified Chinese |
| 控制台 | Console |
| 桌面工作站 | Desktop Workstation |
| 激活引擎 | Activate Engine |
| 无线投屏 | Wireless Cast |
| 独立小窗 | Standalone Window |
| 物理息屏 | Host Screen Off |
| 通知中心 | Notification Center |
| 媒体控制 | Media Controls |
| 蓝牙附近发现 | BLE Nearby Discovery |
| 诊断日志 | Diagnostics Log |
| 问题反馈 | Report Issue |

以下名称保持原样：OpalDesk、OpalCast、DeX、Wayland、WebCodecs、VirtualDisplay、ADB、Shizuku、mDNS、H.264、HEVC、AAC、APK、USB-C 和 HDMI。
