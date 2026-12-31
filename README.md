# MonoBox

MonoBox 是一款基于 **sing-box v1.14.13** 内核的纯黑白单屏 Android 代理客户端。主界面以醒目的方形 Connect 按钮为中心，并集成实时流量与用量监控、订阅套餐进度条，以及 **规则 / 全局 / 直连（Rule / Global / Direct）** 三模式快切。应用图标为原创黑白几何立方体。

MonoBox is a monochrome black-and-white single-screen Android proxy client powered by the **sing-box v1.14.13** core. The home screen centers on a prominent square Connect button, with a live data usage monitor, a subscription quota bar, and a Rule / Global / Direct 3-mode quick switch. The launcher icon is an original geometric monochrome cube.

---

## 核心特性 / Highlights

- **sing-box v1.14.13 内核 / Core**：使用官方 Android ARM64 `sing-box` 内核，配合 `hev-socks5-tunnel` 完成 TUN 转发。支持 VLESS (Reality)、VMess、Trojan、Shadowsocks、Hysteria2、SOCKS5、HTTP 以及链式代理（`detour`）。
- **单屏操作 / Single-screen UI**：无多级菜单与底部标签。状态、出口 IP、模式切换、用量、订阅导入和节点测速都在同一屏完成。
- **醒目方形 Connect 按钮 / Prominent square Connect button**：144dp × 144dp 高对比几何方形启动按钮，双层黑白边框与脉冲状态指示，点按即可连接或断开。
- **三模式快切 / Rule / Global / Direct quick switch**：主屏直接切换 **规则（Rule） / 全局（Global） / 直连（Direct）**，通过 Clash API 即时生效。
- **实时用量监控与订阅额度条 / Live usage monitor + subscription quota bar**：显示上传/下载速率、本次用量、今日用量和累计总用量，并解析订阅响应头 `Subscription-Userinfo`，展示套餐已用进度条与到期日。
- **纯黑白主题 / Monochrome theme**：严格黑白灰视觉，支持一键在纯黑与纯白之间反色。
- **原创几何立方体图标 / Original geometric monochrome cube icon**：自适应矢量图标与全分辨率 PNG，黑白互锁立方体对应 MonoBox 与 sing-box。

---

## 下载安装 / Download APK

下载最新已签名正式版安装包（ARM64 / Android 8.0+）：

**[Download MonoBox.apk](https://github.com/hajimiha177-boop/MonoBox/releases/latest/download/MonoBox.apk)**

Direct download of the latest signed release APK:

https://github.com/hajimiha177-boop/MonoBox/releases/latest/download/MonoBox.apk

---

## 构建说明 / Build From Source

环境要求 / Requirements: JDK 17+ and Android SDK 35.

本仓库只包含源码与文档，不附带 `.apk`、`.so` 或 `.aar` 二进制。从源码编译前，请自行准备：

This repository contains source code and documentation only. Large `.apk`, `.so`, and `.aar` binaries are not committed. Before building from source, provide:

- `app/src/main/jniLibs/arm64-v8a/libsingbox.so` — sing-box v1.14.13 Android ARM64 core
- `app/libs/hev-socks5-tunnel.aar` — hev-socks5-tunnel Android library
- 可选的发布签名密钥 `app/monobox-release.jks`（未包含在仓库中） / optional release keystore (not included)

```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

编译产物位于 `app/build/outputs/apk/release/app-release.apk`。  
The release APK is written to `app/build/outputs/apk/release/app-release.apk`.

---

## 技术架构 / Architecture

- **UI**: Jetpack Compose + Material 3（纯黑白自定义 `MonoPalette` / custom monochrome `MonoPalette`）
- **Core**: `sing-box v1.14.13` (`android-arm64`) + Clash RESTful API (`127.0.0.1:19090`)
- **TUN**: Android `VpnService` + `hev-socks5-tunnel` (`127.0.0.1:10808`)
- **Subscription Parser**: `sing-box 1.14+` JSON、Clash/Mihomo YAML（`snakeyaml-engine 2.8`）以及 Base64 / URI 节点列表。
