# OpalCast Windows 控制端

Windows 客户端面向 Windows 10/11 x64，基于 Tauri v2 与 WebView2。它复用 `site/cast/` 的 Web 接收界面，并通过 Rust 原生层增加局域网发现、证书信任、USB ADB 转发、文件与剪贴板等桌面集成。

当前源码版本为 **1.0.33**。已发布安装包请查看 [GitHub Releases](https://github.com/lengsukq/OpalDesk/releases/latest)；发布构建版本可能暂时落后于仓库源码。

## 功能

- 通过 mDNS 发现局域网内的 OpalDesk 主机，也可以手动连接。
- 用户确认首次连接后固定主机 TLS 证书指纹。
- 在 WebView2 与主机 TLS/WebSocket 会话间建立本地桥接，无需用户绕过浏览器证书提示。
- 从常见 SDK 路径或用户配置的位置查找 ADB，并支持通过 USB forwarding 连接主机守护进程。
- 复用 Web 接收界面处理视频、音频、输入、剪贴板、文件及可选远端媒体功能。
- 在独立原生 Windows 窗口中打开远端单应用会话。

HEVC 解码、摄像头/麦克风、剪贴板和全屏行为会受 Windows 版本、WebView2、设备硬件与主机设置影响。v1.0.31 已知 Windows 全屏冻结问题仍在排查，详见 [v1.0.31 更新说明](../scripts/v1.0.31-notes.md)。

## 开发环境

- Windows 10/11 x64
- Node.js 20 或更高版本
- Rust stable，目标 `x86_64-pc-windows-msvc`
- Visual Studio C++ Build Tools
- Microsoft Edge WebView2 Runtime
- 可选：Android Platform Tools（`adb.exe`），用于 USB 连接

## 构建与开发

在 Windows 终端中执行：

    cd windows

    # 同步共享 Web 接收端资源与项目版本
    npm run sync-frontend

    # 开发模式
    npm run dev

    # 构建 NSIS 与 MSI 安装包
    npm run build

`npm run build` 会先同步 `site/cast/` 前端资源，再调用 Tauri 打包器。Windows 安装包需要在 Windows 环境构建；macOS 或 Linux 不会产出 Windows 安装包。修改客户端逻辑后，可分别运行 `npm test` 与 `cargo test --manifest-path src-tauri/Cargo.toml`。
