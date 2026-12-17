[English](README.md) | [Русский](README.ru.md)

# <p align="center"><img src="docs/screenshots/logo.png" width="96" height="96" alt="Pixelflow Logo"><br>Pixelflow</p>

<p align="center">
  <b>A modern VPN client for Windows and Android built around Xray-core with Google Material Design 3.</b>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT">
  <img src="https://img.shields.io/badge/Core-Xray--core-purple.svg" alt="Core: Xray-core">
  <img src="https://img.shields.io/badge/Platform-Windows%20%7C%20Android-informational.svg" alt="Platforms">
  <img src="https://img.shields.io/badge/Style-Material%203-brightgreen.svg" alt="Style: Material 3">
</p>

---

## 📦 Downloads

All ready-to-use builds are available in the **[Releases](https://github.com/anglezz-awp/Pixelflow/releases)** section:

* **Windows** — Installer (`.exe`)
* **Android** — Application package (`.apk`)

> Source code contains two clients sharing the same protocol, routing, and subscription concepts:
>
> * **Windows:** desktop client built with **Tauri v2, Rust, TypeScript/Vite, and Material Web**, bundling Xray-core, `tun2socks`, and Wintun as x64 sidecars/resources.
> * **Android:** native app built with **Kotlin, Jetpack Compose Material 3, and `libv2ray.aar` (Xray-core)**, using `hevtunnel` for TUN traffic handling.
>
> *Note: The application UI is currently localized in Russian.*

## 📸 Screenshots

### Windows

![Pixelflow on Windows](docs/screenshots/windows-v0.2.5.png)

### Android

![Pixelflow on Android](docs/screenshots/android-v0.2.5.png)

## 🖥️ Windows Client

Desktop client for Windows 10/11 (x64) with a Material Design 3 interface.

### ✨ Features

* **Interface & Theme**
  * System, light, and dark theme modes.
  * Tonal Spot and Monochrome palette styles with HCT color generation.
  * Optional sync with the Windows accent color from the registry or a custom seed color.
  * Frameless window, navigation rail, SVG country flags, and live traffic chart.
* **Connection Modes**
  * **System Proxy:** configures Windows proxy settings with backup and restore of previous values.
  * **TUN Mode:** Xray-core + `tun2socks` + `wintun.dll`, requires Administrator privileges (with a UAC relaunch prompt), bypasses the VPN server IP, and binds outbounds to the physical network adapter.
  * System tray controls for connect/disconnect, connection mode switching, window visibility, and exit; closing the window minimizes to tray.
  * Optional auto-connect on launch, start minimized, and start with Windows.
* **Routing & Split Tunneling**
  * Presets: **Smart RU Direct** (Russian domains/IPs and `.ru`/`.рф`/`.su` direct, ads blocked), **Global Proxy**, and **Targeted Proxy**.
  * Custom rules with `Proxy`, `Direct`, or `Block` actions supporting domain, domain suffix, keyword, IP/CIDR, rule-set, process name, and process path matchers.
  * Process-based split tunneling with a running-process picker: disabled, exclude selected processes, or proxy only selected processes.
  * Configurable SOCKS5/HTTP ports (default `2080`/`2081`), Allow LAN, IPv6, TUN MTU, DNS servers, and FakeIP.
  * Preview and copy generated Xray `config.json`.
* **Import & Subscriptions**
  * Import from URI list/text, Base64 subscriptions, Clash YAML, or Xray JSON.
  * Quick import from clipboard (`Ctrl+V`), QR image files, or screen capture.
  * Subscription management with update/delete actions, traffic and expiration info, and background auto-update (off, 6, 12, or 24 hours).
  * Subscription requests include `X-HWID` (Windows `MachineGuid` or custom value), `X-Device-OS`, `X-Ver-OS`, and `X-Device-Model` headers, plus automatic User-Agent fallback across client presets.
* **Monitoring & Reliability**
  * TCP latency tests (3s timeout) per server, per subscription, or across all servers, with sorting by latency.
  * Server filters (all, manual, or by subscription) and per-server ping/delete actions.
  * External IP check through the local HTTP proxy while connected.
  * Live download/upload chart and system or Pixelflow + Xray CPU/RAM monitor.
  * Core log viewer with level filters, search, auto-scroll, and clear.
  * Crash/shutdown recovery: restores Windows proxy, cleans up TUN routes, and tracks unclean exits via `active_session.lock`.

### 🌐 Protocols & Transports

* **Active Config Generation:** VLESS, VMess, Trojan, Shadowsocks, and WireGuard (with optional Mux).
* **Transports:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP, and QUIC.
* **Security & Transport Options:** TLS and REALITY (SNI, ALPN, fingerprint, insecure flag, REALITY public key/short ID).
* **Raw Xray JSON Profiles:** preserves multi-outbound setups, `balancer`, and `observatory` sections.

## 📱 Android Client

Native client for Android 8.0+ (API 26+) built with Kotlin, Jetpack Compose Material 3, MaterialKolor, and Xray-core via `libv2ray.aar`.

### ✨ Features

* **Connection & Background Work**
  * **VPN (TUN) Mode:** `VpnService` + `hevtunnel` TProxy + Xray-core routing full device traffic.
  * **Local Proxy Mode:** exposes Xray SOCKS5/HTTP ports for other applications.
  * Foreground service notification and Quick Settings tile for quick connect/disconnect.
  * Auto-connect after device reboot when VPN permission is already granted.
  * Scheduled subscription updates via WorkManager (off, 6, 12, or 24 hours).
  * Battery-aware telemetry: traffic and memory polling pauses when backgrounded or when the screen is off.
* **Servers & Subscriptions**
  * Collapsible subscription groups with filters for all servers, manual servers, or specific subscriptions.
  * Subscription cards with traffic usage, expiration date, and update/delete actions.
  * Per-subscription device-spoofing override.
  * Single or bulk ping, latency sorting, and selectable ping method: TCP, ICMP, HTTP HEAD, or HTTP GET (with TCP fallback when needed).
  * Import via subscription URL, clipboard, camera QR scan, or gallery image (URI list, Base64, Xray JSON, Clash YAML).
  * Subscription requests support User-Agent presets/custom values, automatic User-Agent fallback, `X-HWID`, and device headers.
* **Routing & Split Tunneling**
  * Presets: **Smart RU Direct**, **Global Proxy**, and **Targeted Proxy**.
  * Custom rules with `Proxy`, `Direct`, or `Block` actions using domain, suffix, keyword, IP/CIDR, or rule-set matchers.
  * Per-app split tunneling by installed package: disabled, exclude selected apps, or include only selected apps.
  * SOCKS5/HTTP ports, Allow LAN, IPv6, TUN MTU (1500/1400/1280), remote/direct DNS, and FakeIP.
  * Preview and copy generated Xray configuration.
* **UI & Device Spoofing**
  * Main sections: Home, Servers, Routing, and Settings.
  * Material You dynamic colors on Android 12+, Tonal Spot/Monochrome styles, custom seed colors, and system/light/dark modes.
  * Home screen with connection status, active server, session timer, traffic chart, external IP check, and app/device memory stats.
  * Device spoofing presets (Windows 11 PC, iPhone / iOS, macOS, real Android device, or custom profile) with configurable User-Agent, `X-HWID` (Android ID, custom, or random), `X-Device-OS`, `X-Ver-OS`, and `X-Device-Model`.

### 🌐 Protocols & Transports

* **Active Config Generation:** VLESS, VMess, Trojan, Shadowsocks, and WireGuard (with optional Mux).
* **Transports:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP, and QUIC.
* **Security & Transport Options:** TLS and REALITY (SNI, ALPN, fingerprint, insecure flag, REALITY public key/short ID).
* **Raw Xray JSON Profiles:** preserves multi-outbound setups, `balancer`, and `observatory` sections.

## 📂 Repository Structure

* `src/`, `src-tauri/` — Windows desktop client (TypeScript frontend and Rust/Tauri backend).
* `android/` — Android client (Gradle project).
* `docs/screenshots/` — repository screenshots (`windows-v0.2.5.png`, `android-v0.2.5.png`, and `logo.png`).

## 🛠️ Building from Source

### Windows (x64)

#### Requirements

* Windows 10/11 x64
* Node.js 20+ and npm
* Rust stable MSVC toolchain (`stable-x86_64-pc-windows-msvc`)
* Visual Studio Build Tools with *Desktop development with C++* workload and Windows SDK
* Microsoft Edge WebView2 Runtime

Bundled x64 binaries and resources are already present in `src-tauri/binaries/` (`xray-x86_64-pc-windows-msvc.exe`, `tun2socks-x86_64-pc-windows-msvc.exe`) and `src-tauri/resources/` (`wintun.dll`, `geoip.dat`, `geosite.dat`).

#### Build & Test

```powershell
npm install
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri build
```

The NSIS installer is output under `src-tauri/target/release/bundle/nsis/`.

Development mode:

```powershell
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri dev
```

Rust backend unit tests:

```powershell
cargo +stable-x86_64-pc-windows-msvc test --manifest-path src-tauri/Cargo.toml --lib
```

### Android

#### Requirements

* JDK 17
* Android SDK Platform 37 (`compileSdk` / `targetSdk` 37)
* Android SDK configured via `ANDROID_HOME` or `android/local.properties` (`sdk.dir=...`)
* Minimum supported Android version: 8.0 (API 26)

`android/app/libs/libv2ray.aar` is included in the repository, and the Gradle wrapper downloads Gradle automatically.

#### Build

From `android/` on Windows:

```powershell
cd android
$env:JAVA_HOME = "<path-to-jdk-17>"
$env:ANDROID_HOME = "<path-to-android-sdk>"
.\gradlew.bat assembleDebug
```

Release build:

```powershell
.\gradlew.bat assembleRelease
```

Artifacts:

* Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`
* Release APK: `android/app/build/outputs/apk/release/app-release.apk`

> Note: `android/app/build.gradle.kts` currently signs release builds with the debug signing config. Configure a release keystore and `signingConfig` before distributing release builds.

## ⚠️ Notes & Limitations

* Hysteria2 and TUIC links are recognized by the parser, but active connection config generation for them is not yet implemented on Windows or Android.
* Windows TUN mode requires Administrator privileges; System Proxy mode runs without UAC elevation.
* Windows builds target x64 to match the bundled Xray and `tun2socks` sidecars.

## 👥 Authors & Contributors

* **[anglezz](https://github.com/anglezz-awp)** — Creator & Lead Maintainer of Pixelflow.
* **[pivozavr892-eng (Dima)](https://github.com/pivozavr892-eng)** — Android Port Maintainer & Collaborator.

---

## 💖 Support the Project

If you love PixelGram and want to support its ongoing development, improvements, and new features, donations are warmly appreciated:

| Currency | Network | Address |
| :--- | :--- | :--- |
| **USDT** | **TRC-20 (Tron)** | `TRj1my5R7ge4rcHU7JneYR6nTS3om6hZSg` |

---

## 📄 License

Pixelflow is licensed under the **MIT License**. See [LICENSE](LICENSE) for details.
