[English](README.md) | [Русский](README.ru.md)

# Pixelflow

Pixelflow is a VPN client for Windows and Android built around **Xray-core**. The repository contains two separate clients that share the same protocol, routing, and subscription concepts:

- **Windows:** desktop application built with **Tauri v2, Rust, TypeScript/Vite, and Material Web**, with Xray-core, `tun2socks`, and Wintun bundled as Windows x64 sidecars/resources.
- **Android:** native application built with **Kotlin, Jetpack Compose Material 3, and the bundled `libv2ray.aar` (Xray-core)**, using `hevtunnel` for TUN traffic handling.

> The application UI is currently in Russian.

## Screenshots

### Windows

![Pixelflow on Windows](docs/screenshots/windows.png)

### Android

![Pixelflow on Android](docs/screenshots/android.png)

> Screenshot files are not included in the repository yet. Place the Windows screenshot at `docs/screenshots/windows.png` and the Android screenshot at `docs/screenshots/android.png`; the images above will then render in both README files.

## Windows client

The Windows application is a desktop client for Windows 10/11 (x64) with a Material Design 3 interface.

### Features

- **Material 3 / Material You interface**
  - System, light, and dark theme modes.
  - Tonal Spot and Monochrome palette styles with HCT color generation.
  - Optional synchronization with the Windows accent color from the registry or a custom seed color.
  - Frameless window, navigation rail, SVG country flags, and live traffic chart.
- **Connection modes**
  - **System Proxy:** configures the Windows proxy with backup and restore of previous settings.
  - **TUN mode:** Xray-core + `tun2socks` + `wintun.dll`, requires Administrator privileges (the app offers a UAC relaunch), bypasses the VPN server IP, and binds outbounds to the physical network adapter.
  - System tray menu for connect/disconnect, switching connection mode, opening the window, and exiting. Closing the window hides it to the tray.
  - Optional auto-connect on launch, start minimized, and launch with Windows.
- **Routing and split tunneling**
  - Presets: **Smart RU Direct** (Russian domains/IPs and `.ru`/`.рф`/`.su` direct, ads blocked), **Global Proxy**, and **Targeted Proxy**.
  - Custom rules with `Proxy`, `Direct`, or `Block` actions. The routing engine supports domain, domain suffix, keyword, IP/CIDR, rule-set, process name, and process path matchers.
  - Windows process-based split tunneling with a running-process picker: disabled, exclude selected processes from the VPN, or proxy only selected processes.
  - Configurable SOCKS5/HTTP ports (defaults `2080`/`2081`), Allow LAN, IPv6, TUN MTU, DNS servers, and FakeIP.
  - Preview and copy the generated Xray `config.json`.
- **Import and subscriptions**
  - Import from URI list/text, Base64 subscriptions, Clash YAML, or Xray JSON.
  - Quick import from the clipboard (`Ctrl+V`), QR codes from an image file, or QR codes captured from the screen.
  - Subscription URLs with update/delete actions, traffic usage and expiration display, and configurable background auto-update (6, 12, or 24 hours, or off).
  - Subscription requests send `X-HWID` (Windows `MachineGuid` or a custom value), `X-Device-OS`, `X-Ver-OS`, and `X-Device-Model` headers, with automatic User-Agent fallback across common client presets.
- **Monitoring and reliability**
  - TCP latency tests (3-second timeout) for one server, all servers, or a subscription; servers can be sorted by ping.
  - Server filters by subscription/manual servers and per-server ping/delete actions.
  - External IP check through the local HTTP proxy when connected.
  - Live download/upload traffic chart and CPU/RAM monitor for the whole system or for Pixelflow plus the Xray core.
  - Core log viewer with level filters, search, auto-scroll, and clear.
  - Crash/shutdown cleanup: restores the Windows proxy, removes TUN routes, and uses an `active_session.lock` file to recover from an unclean exit.

### Protocols and transports

- **Active config generation:** VLESS, VMess, Trojan, Shadowsocks, WireGuard; optionally with Mux.
- **Transports:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP, QUIC.
- **Security/transport features:** TLS and REALITY (SNI, ALPN, fingerprint, insecure flag, REALITY public key/short ID).
- **Raw Xray JSON profiles:** multi-outbound configurations, `balancer`, and `observatory` sections are preserved when generating the final config.

> Hysteria2 and TUIC links are recognized by the parser, but the Windows config generator currently does not support them and returns an unsupported-protocol error. Use VLESS, VMess, Trojan, Shadowsocks, or WireGuard for active connections.

## Android client

The Android application is a native VPN client for Android 8.0+ (API 26+), compiled with Kotlin, Jetpack Compose Material 3, MaterialKolor, and Xray-core via `libv2ray.aar`.

### Features

- **Connection and background operation**
  - **VPN (TUN) mode:** `VpnService` + `hevtunnel` TProxy + Xray-core; whole-device traffic is routed through the VPN.
  - **Local proxy mode:** exposes Xray SOCKS5/HTTP ports for use by other apps.
  - Foreground service notification and a Quick Settings tile to connect/disconnect.
  - Auto-connect on boot after reboot, if VPN permission has already been granted.
  - Periodic subscription updates via WorkManager (off, 6, 12, or 24 hours).
  - Battery-friendly telemetry: traffic and memory polling pauses when the app is in the background or the screen is off.
- **Servers and subscriptions**
  - Servers grouped in collapsible subscription sections, with filters for all, manual, or individual subscriptions.
  - Subscription cards show traffic usage, expiration date, and update/delete actions.
  - Per-subscription device-spoofing override.
  - Ping a single server or all servers, sort by latency, and choose the ping method: TCP, ICMP, HTTP HEAD, or HTTP GET (with TCP fallback when needed).
  - Import from a subscription URL, clipboard, camera QR scan, or QR image from the gallery; parsers support direct URI lists, Base64, Xray JSON, and Clash YAML.
  - Subscription requests support User-Agent presets/custom values, automatic User-Agent fallback, `X-HWID`, and device headers.
- **Routing and split tunneling**
  - Same three routing presets: Smart RU Direct, Global Proxy, and Targeted Proxy.
  - Custom rules with `Proxy`/`Direct`/`Block` actions and domain, suffix, keyword, IP/CIDR, or rule-set matching.
  - Split tunneling by installed Android packages: disabled, exclude selected apps, or include only selected apps.
  - SOCKS5/HTTP ports, Allow LAN, IPv6, TUN MTU (1500/1400/1280), remote/direct DNS, and FakeIP.
  - Preview and copy the generated Xray config.
- **Interface and device spoofing**
  - Four tabs: Home, Servers, Routing, Settings.
  - Material You dynamic colors on Android 12+, Tonal Spot/Monochrome styles, custom seed colors, and system/light/dark modes.
  - Home screen with connection status, active server, session timer, traffic chart, external IP check, and app/device memory metrics.
  - Device spoofing presets: Windows 11 PC, iPhone (iOS), macOS, real Android device, or custom profile, with configurable User-Agent, `X-HWID` (Android ID, custom, or random), `X-Device-OS`, `X-Ver-OS`, and `X-Device-Model`.

### Protocols and transports

- **Active config generation:** VLESS, VMess, Trojan, Shadowsocks, WireGuard; optionally with Mux.
- **Transports:** TCP (`raw`), WebSocket (`ws`), gRPC, HTTPUpgrade, XHTTP, QUIC.
- **Security/transport features:** TLS and REALITY (SNI, ALPN, fingerprint, insecure flag, REALITY public key/short ID).
- **Raw Xray JSON profiles:** multi-outbound configurations, `balancer`, and `observatory` sections are preserved.

> Hysteria2 and TUIC links are recognized by the parser, but the Android config generator does not support them yet and reports an error. Use VLESS, VMess, Trojan, Shadowsocks, or WireGuard for active connections.

## Repository layout

- `src/`, `src-tauri/` — Windows desktop client (TypeScript frontend and Rust/Tauri backend).
- `android/` — Android client (Gradle project).
- `docs/screenshots/` — expected location for `windows.png` and `android.png` used in both READMEs.

## Building from source

### Windows (x64)

#### Requirements

- Windows 10/11 x64
- Node.js 20+ and npm
- Rust stable MSVC toolchain (`stable-x86_64-pc-windows-msvc`)
- Visual Studio Build Tools with the Desktop development with C++ workload and Windows SDK
- Microsoft Edge WebView2 Runtime (usually already installed on Windows 10/11)

The repository already contains the x64 sidecars `src-tauri/binaries/xray-x86_64-pc-windows-msvc.exe` and `tun2socks-x86_64-pc-windows-msvc.exe`, plus `wintun.dll`, `geoip.dat`, and `geosite.dat` under `src-tauri/resources/`.

#### Build and run

```powershell
npm install
$env:RUSTUP_TOOLCHAIN = "stable-x86_64-pc-windows-msvc"
npm run tauri build
```

The NSIS installer is written under `src-tauri/target/release/bundle/nsis/`.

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

- JDK 17
- Android SDK Platform 37 (`compileSdk`/`targetSdk` 37)
- Android SDK configured through `ANDROID_HOME` or `android/local.properties` (`sdk.dir=...`)
- Minimum supported Android version: 8.0 (API 26)

The Xray library `android/app/libs/libv2ray.aar` is already included in the repository. The Gradle wrapper downloads the required Gradle version automatically.

#### Build

From the `android/` directory on Windows:

```powershell
cd android
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug
```

For a release build:

```powershell
.\gradlew.bat assembleRelease
```

Outputs:

- Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`
- Release APK: `android/app/build/outputs/apk/release/app-release.apk`

> Release signing note: `android/app/build.gradle.kts` currently signs release builds with the debug signing configuration. Configure a production keystore and release `signingConfig` before distributing the release APK.

## Notes and limitations

- Hysteria2 and TUIC are parsed from links but cannot be used for connections because the built-in Xray config generators do not implement them.
- Windows TUN mode requires Administrator privileges; System Proxy mode does not require a UAC elevation.
- The Windows build targets x64 because the bundled Xray and `tun2socks` sidecars are `x86_64-pc-windows-msvc` binaries.

## License

Pixelflow is released under the MIT License. See [LICENSE](LICENSE) for details.
