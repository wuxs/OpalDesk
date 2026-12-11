# OpalCast 应用内更新

适用范围：Android 接收端（:receiver）、macOS、Windows；Web 不提供安装器更新入口，OpalDesk 主端现有更新行为保持不变。

## 发布契约

沿用 lengsukq/OpalDesk GitHub Releases。现有流水线允许部分平台发布，因此不能单独依赖 `/releases/latest` 或仓库最新 tag。按稳定版本倒序选择包含本平台实际产物的 Release，跳过 draft、prerelease、无对应资产、debug、unsigned。仅接受严格数字版本（vX.Y.Z），比较版本数字而非字符串，禁止降级。

| 平台 | 现有资产 |
| --- | --- |
| Android | `OpalCast_vX.Y.Z.apk`，独立包名 `io.github.lengsukq.opalcast` |
| macOS | `OpalCast_vX.Y.Z-macos.zip`，内含 OpalCast.app |
| Windows x64 | `OpalCast_vX.Y.Z-windows-x64-setup.exe` 或 `OpalCast_vX.Y.Z-windows-x64.msi` |

发布 tag 与实际内嵌版本应一致；单端发布脚本允许指定 tag，不能据此绕过下载后版本验证。后续发布建议生成独立的各平台版本、架构、SHA-256、大小和安装器类型清单。

## P0 — 更新功能

以下为目标规范；已实现行为与尚待完成的验收见下方「当前开发版实现」。

- 设置/关于展示当前版本，支持手动检查，提供稳定版本更新说明、大小及下载入口；后台检查失败不打断投屏。
- 复用 OpalDesk 更新体验：启动时非阻塞检查、可关闭提醒、重复检查合并、网络超时、重试及明确状态。启动检查只提示，不自动安装。
- 下载只允许官方 GitHub Release 及其受信任 HTTPS 跳转；严格匹配 repo、产品、平台、版本、架构、文件名。支持可取消下载、进度、临时文件、大小与 SHA-256 校验；代理必须在有可信摘要时才启用。
- Android：兼容 API 21+；验证包名、签名及 versionCode；通过系统安装器和用户确认完成覆盖安装。
- macOS：验证 ZIP 摘要后安全解压，校验 bundle identifier、内嵌版本和签名；先提供用户确认后的安装交接，未建立可信 Developer ID 签名链前不静默替换应用。
- Windows：优先匹配现有安装器类型，验证下载摘要及可用的签名，用户确认后交接安装器，不允许 Web 或远程投屏页面直接执行任意下载文件。
- Windows 共用 Web 前端但只在 Tauri 本地构建中注入更新入口；Web 部署产物不包含更新入口或原生安装调用。

## 当前开发版实现

当前本地候选版本提供手动检查更新，不应将规划中的启动自动检查、提醒延期或自动安装描述为已实现。客户端从 GitHub Release 列表选择包含精确资产名称、有效 SHA-256 摘要与合法大小的较新稳定版本，跳过插件 Release、预发布及不适用资产。

| 平台 | 实际更新行为 |
| --- | --- |
| Android | APK 上限 256 MiB；Release JSON 上限 8 MiB；下载时检查实际字节数和 SHA-256，校验包名、签名集合和更高 versionCode；由系统安装器确认。取消或主页面销毁时尝试断开活跃 HTTP 连接，清理未完成文件；已校验 APK 可从关于页面继续安装。 |
| macOS | ZIP 上限 512 MiB；Release JSON 上限 8 MiB；按预计大小限制流式下载，分块计算 SHA-256、显示进度，取消或离开设置时取消任务并回收私有临时目录。校验通过后保存到 Downloads，由用户在 Finder 中查看、解压并退出应用后替换。尚未实现自动解压、bundle 标识/内嵌版本与 Developer ID 校验。 |
| Windows | 原生 Tauri 命令重新读取官方 Release，匹配 x64 setup.exe（当前自动选择不含 MSI），限制大小并校验摘要；使用临时文件，支持进度与取消标记。原生安装器签名、取消即时性和实际 Windows 安装仍需验证。 |
| Web | 不注入原生更新入口，不调用 Tauri 安装器命令。 |

Android 和 macOS 只允许受信任 GitHub HTTPS 地址及跳转域名；取消后不应继续触发安装交接。网络异常可能需要等底层连接超时或退出后才能重新操作。

实现位置：`receiver/src/.../ui/CastUpdate.kt`、`macos/OpalDeskMac/Sources/OpalDeskMac/UI/CastUpdateView.swift`、`windows/src-tauri/src/update.rs` 与 `windows/scripts/cast-update.js`。

## P1 — 验收

- 覆盖多端资产混合、仅主端发布、旧稳定版本、预发布、错误资产、版本降级、摘要错误、断网、下载取消、签名不匹配与重复点击。
- 检查活跃投屏及文件传输期间不重启、不安装；用户确认后才能退出并交接安装。
- Android JVM 测试及 APK 构建；macOS Swift 测试及 app 构建；Windows Rust、前端测试及真实 Windows 安装验证。
- 中英双语，延续现有各端设置风格。不得为此修改投屏协议或其他并行重构，不自动提交、推送或发布。

本轮 Android、macOS 构建已通过，Web/Windows 共享前端同步与测试通过。实际联网更新、异常取消/重试和 Windows 原生安装未完成真机验收，不作为正式发布保证。
