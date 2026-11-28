# ProxyVpn

[中文](./README.MD) | **English**

A lightweight local VPN proxy toggle designed for **Android development and network traffic debugging** (built to work with desktop capture tools such as Proxyman, Charles, Whistle, Fiddler, and mitmproxy).

> [!WARNING]
> **Project Scope**: This project is **NOT** a circumvention or network acceleration VPN and does not provide any remote proxy servers or online services. All traffic forwarding happens strictly between your local Android device and your development machine.

---

## Screenshots

| Home (Connected) | Home (Idle · TUN Mode) | Add / Edit Profile | Per-App Split Tunneling |
| :---: | :---: | :---: | :---: |
| <img src="./screenshot/home_connected.png" alt="Home Connected" width="210" /> | <img src="./screenshot/home_disconnected.png" alt="Home Disconnected" width="210" /> | <img src="./screenshot/profile_editor.png" alt="Profile Editor" width="210" /> | <img src="./screenshot/app_filter.png" alt="App Filter" width="210" /> |

---

## Why This Tool?

Traditional ways of routing Android debug traffic to a desktop capture proxy are cumbersome:

1. **Manually changing Wi-Fi proxy settings is tedious**: Every debugging session requires navigating deep into Wi-Fi settings, switching proxy to Manual, and typing an IP and port—then repeating the process to turn it off, or re-entering everything when switching between workstations (e.g., office PC, Mac mini, MacBook).
2. **Corporate Wi-Fi isolation blocks LAN proxy access**: Many corporate networks isolate wireless clients from developer workstations due to security policies, making LAN IP connections impossible. Even when using USB with `adb reverse tcp:9090 tcp:9090`, you still have to manually configure `127.0.0.1:9090` in system Wi-Fi settings.

**ProxyVpn** was built specifically to solve these two pain points.

### Two Key Advantages Over Traditional Approaches

| Approach | Pain Points | ProxyVpn Advantage |
| :--- | :--- | :--- |
| **Manual Wi-Fi Proxy Settings** | Buried in settings, requires retyping IP/port every time, painful to switch machines, easy to forget to disable | **One-tap toggle & presets**: Store multiple workstation profiles plus `127.0.0.1` (`adb reverse`), and toggle or switch from the home screen or Quick Settings tile |
| **`adb shell settings put global http_proxy`** | Mutates global system settings; unplugging USB or forgetting `:0` cleanup leaves the device offline, and lacks per-app isolation | **Safer & isolated**: Temporarily routes traffic via Android `VpnService`; stopping the VPN or tapping "断开代理" in the notification immediately restores normal networking, with per-app split tunneling |

---

## Features

- **Multi-Profile Management & Reachability Check**
  - Ships with `adb-reverse-9090` (`127.0.0.1:9090`) and LAN HTTP proxy templates; supports adding, editing, and managing multiple host/port/protocol/bypass (`bypassHosts`) presets.
  - Built-in **connectivity & latency check** before connecting to verify the desktop proxy is listening and reachable.
- **Dual Forwarding Engines (Quick Toggle on Home Screen)**
  - **System Proxy (`系统代理`)**: Uses Android 10+ `VpnService.Builder.setHttpProxy` with virtually zero forwarding overhead; automatically starts a local HTTP-to-SOCKS5 bridge for SOCKS5 profiles.
  - **TUN Capture (`TUN 接管`)**: Powered by the native `hev-socks5-tunnel` + `mapdns` engine to capture L3 TCP traffic—including **Flutter** apps, clients explicitly using **`Proxy.NO_PROXY`**, and libraries that ignore system proxy settings; automatically spins up a local SOCKS5-to-HTTP `CONNECT` bridge for HTTP capture proxies.
- **Per-App Split Tunneling**
  - Supports **All Apps (`全部应用`)**, **Allowlist (`选中应用`)** (proxy only selected target apps), and **Disallowlist (`反选应用`)** (exclude noisy system/third-party apps).
- **Quick Controls**
  - **Quick Settings Tile**: Add the **抓包代理** tile to your system Quick Settings panel to toggle proxying without opening the app.
  - **Persistent Notification Action**: Displays the active profile in the notification shade with a one-tap disconnect button.

---

## Quick Start

### Option 1: USB + `adb reverse` (Recommended, works even under corporate Wi-Fi isolation)

1. Start your desktop capture tool (e.g., Proxyman listens on `9090` by default; Charles on `8888`).
2. Enable USB debugging, connect your phone to your computer, and run reverse port forwarding:
   ```bash
   adb reverse tcp:9090 tcp:9090
   ```
3. Open **ProxyVpn**, select the built-in **`adb-reverse-9090`** profile (`127.0.0.1:9090 · HTTP`), and optionally tap **测速** (Test) to verify the tunnel is reachable.
4. Tap the main power button (or the **抓包代理** Quick Settings tile) to start capturing traffic.

> [!NOTE]
> **What is `adb reverse`?**
> - **How it works**: ADB reverse port forwarding opens a loopback port on your phone (`127.0.0.1`) and tunnels traffic over USB directly to a local port on your computer—**no shared Wi-Fi or computer IP lookup required** (works even when the phone is on cellular data):
>   `Phone App → ProxyVpn → Phone 127.0.0.1:9090 ──(USB / ADB Tunnel)──▶ PC 127.0.0.1:9090 → Target Server`
> - **Arguments**: `adb reverse tcp:<device_port> tcp:<host_port>`, where `<device_port>` is what ProxyVpn connects to and `<host_port>` is where your desktop proxy listens. They can differ—for example, forwarding to Charles on port `8888`: `adb reverse tcp:9090 tcp:8888`.

> [!TIP]
> **Useful Management Commands**
> - List active rules: `adb reverse --list`
> - Target a specific device when multiple are connected: `adb -s <serial> reverse tcp:9090 tcp:9090`
> - Remove rules: `adb reverse --remove tcp:9090` or `adb reverse --remove-all`

> [!WARNING]
> `adb reverse` rules are automatically cleared when you unplug the USB cable or reboot the device; re-run the command next time you connect.

### Option 2: Same-LAN Wi-Fi Capture

1. Ensure your phone and computer are on the same reachable network and your capture tool allows LAN connections.
2. Add or edit a profile in **ProxyVpn** with your computer's LAN IP and proxy port.
3. If a target app (such as a Flutter app or an OkHttp client configured with `Proxy.NO_PROXY`) bypasses the proxy, switch the engine mode on the home screen from **系统代理** to **TUN 接管**.

> [!TIP]
> **HTTPS Decryption**: ProxyVpn only forwards traffic to your desktop capture tool. To inspect decrypted HTTPS payloads, your test device (or debug build `network_security_config`) still needs to trust the capture tool's root CA certificate.

---

## Tech Stack & Architecture

- **UI & Architecture**: Kotlin + Jetpack Compose (Material 3) + MVI unidirectional data flow (`ProxyContract` / `ProxyViewModel`)
- **Core Modules**:
  - `vpn/ProxyVpnService.kt`: Foreground VPN service, lifecycle, and notification management
  - `vpn/ProxyEngine.kt`: Engine orchestration for `SystemHttpProxyEngine` and `TunForwardEngine`
  - `vpn/HevSocks5TunBackend.kt`: Native TUN backend wrapper using `com.wgtunnel:hevtunnel` (`libhev-socks5-tunnel.so`)
  - `vpn/LocalHttpToSocks5Bridge.kt` / `vpn/LocalSocks5ToHttpBridge.kt`: Bidirectional local HTTP ↔ SOCKS5 bridges
  - `vpn/ProxyConnectivityChecker.kt`: Proxy endpoint reachability and handshake probe
  - `tile/ProxyTileService.kt`: Android Quick Settings tile integration
  - `data/ProxyConfigRepository.kt`: Persistence for profiles, engine mode, and per-app split-tunnel rules

---

## Build Requirements

- **Min SDK**: 28 (Android 9.0)
- **Target / Compile SDK**: 37
- Build debug APK & run unit tests:
  ```bash
  ./gradlew :app:assembleDebug :app:testDebugUnitTest
  ```
