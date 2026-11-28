# ProxyVpn

**中文** | [English](./README_EN.md)

一款专为 **Android 开发调试抓包** 设计的轻量级本地 VPN 代理开关工具（配套 Proxyman / Charles / Whistle / Fiddler / mitmproxy 等桌面抓包软件使用）。

> [!WARNING]
> **项目定位说明**：本项目**不是**翻墙或网络加速软件，不提供任何远程代理节点或联网服务。所有的转发行为均只在你本地设备与你的开发机之间发生。

---

## 界面预览

| 首页（代理已开启） | 首页（未启动 · TUN 接管） | 新增 / 编辑配置 | 按 App 分流 |
| :---: | :---: | :---: | :---: |
| <img src="./screenshot/home_connected.png" alt="首页-代理已开启" width="210" /> | <img src="./screenshot/home_disconnected.png" alt="首页-未启动" width="210" /> | <img src="./screenshot/profile_editor.png" alt="新增编辑配置" width="210" /> | <img src="./screenshot/app_filter.png" alt="按App分流" width="210" /> |

---

## 为什么做这个工具？

在日常移动开发调试抓包时，传统方式往往非常繁琐：

1. **手动改 Wi-Fi 代理太折腾**：每次抓包都要进系统 Wi-Fi 详情页把代理切换成手动、填 IP 和端口；抓完还要手动切回「无」，多台电脑（如公司机、Mac mini、MacBook）之间切换更是麻烦。
2. **公司网络隔离导致 Wi-Fi 代理不可用**：不少公司出于网络安全策略隔离了手机与电脑所在的 Wi-Fi 网段，无法通过局域网 IP 直连电脑抓包。此时通常需要用 USB 线配合 `adb reverse tcp:9090 tcp:9090` 做反向端口转发，但依然逃不掉去 Wi-Fi 设置里手动配置 `127.0.0.1:9090` 代理的步骤。

**ProxyVpn** 就是为了解决这两个痛点而生。

### 相比传统方案的两大优势

| 对比方案 | 痛点 | ProxyVpn 的优势 |
| :--- | :--- | :--- |
| **手动修改 Wi-Fi 代理** | 路径深、每次都要输入 IP/端口，多环境切换繁琐，容易忘记关掉 | **一键启停、多配置预设**：预存多台电脑和 `127.0.0.1`（`adb reverse`）配置，首页或下拉控制中心磁贴一键开关与切换 |
| **`adb shell settings put global http_proxy`** | 修改系统全局设置，拔掉数据线或忘记执行 `:0` 清除后手机会持续断网，且无法按 App 隔离 | **更安全、隔离性好**：仅通过 Android `VpnService` 临时接管流量，断开 VPN 或通知栏点「断开代理」即刻无痕恢复原网络；支持按 App 精准分流 |

---

## 核心功能

- **多配置管理与一键测速**
  - 内置 `adb-reverse-9090`（`127.0.0.1:9090`）与局域网 HTTP 代理模板，支持自由新增、编辑、复制多套主机/端口/绕过列表（`bypassHosts`）。
  - 支持连接前**连通性检测与延迟测速**，快速确认桌面抓包软件是否已监听且网络可达。
- **双转发引擎模式（首页快捷切换）**
  - **系统代理（轻量模式）**：基于 Android 10+ `VpnService.Builder.setHttpProxy` 下发系统代理，几乎零额外性能损耗；选择 SOCKS5 配置时会自动启用本地 HTTP → SOCKS5 桥接。
  - **TUN 接管（全流量模式）**：接入原生 `hev-socks5-tunnel` + `mapdns` 引擎，强制接管 L3 TCP 流量，可捕获 **Flutter**、显式指定 **`Proxy.NO_PROXY`** 的客户端以及忽略系统代理的原生网络库请求；上游为 HTTP 抓包工具时自动启用本地 SOCKS5 → HTTP CONNECT 桥接。
- **按 App 分流**
  - 支持 **全部应用**、**选中应用**（仅抓指定调试 App）、**反选应用**（跳过不关心的系统/第三方应用），避免抓包工具被无关日志刷屏。
- **快捷交互**
  - **控制中心快捷磁贴**：下拉通知栏添加「抓包代理」磁贴，无需打开 App 即可一键开关。
  - **通知栏常驻操作**：运行期间在通知栏实时展示当前配置并支持直接点击「断开代理」。

---

## 快速上手

### 场景一：通过 USB + `adb reverse` 抓包（推荐，不受公司 Wi-Fi 隔离限制）

1. 电脑端启动抓包工具（例如 Proxyman 默认监听 `9090`，Charles 默认 `8888`）。
2. 手机开启 USB 调试并连接电脑，在终端执行反向端口转发：
   ```bash
   adb reverse tcp:9090 tcp:9090
   ```
3. 打开 **ProxyVpn**，选中内置的 **`adb-reverse-9090`**（`127.0.0.1:9090 · HTTP`），可先点「测速」确认隧道已打通。
4. 点击顶部主开关（或下拉控制中心「抓包代理」磁贴）开启即可开始抓包。

> [!NOTE]
> **什么是 `adb reverse`？**
> - **作用与链路**：ADB 的反向端口转发能力，通过 USB 隧道把手机本地端口映射到电脑抓包端口，**不依赖同一局域网、无需查电脑 IP**（手机走蜂窝网络也能抓）：
>   `手机 App → ProxyVpn → 手机 127.0.0.1:9090 ──(USB / ADB 隧道)──▶ 电脑 127.0.0.1:9090 → 目标服务器`
> - **参数含义**：`adb reverse tcp:<手机端端口> tcp:<电脑端端口>`，前者对应 ProxyVpn 配置端口，后者对应电脑抓包软件监听端口（两者可不同，例如映射 Charles：`adb reverse tcp:9090 tcp:8888`）。

> [!TIP]
> **常用管理命令**
> - 查看当前规则：`adb reverse --list`
> - 多设备指定目标：`adb -s <设备序列号> reverse tcp:9090 tcp:9090`
> - 清理转发规则：`adb reverse --remove tcp:9090` 或 `adb reverse --remove-all`

> [!WARNING]
> 拔掉 USB 数据线或重启手机后，`adb reverse` 转发规则会自动失效，下次插线抓包时重新执行一次命令即可。

### 场景二：通过同一局域网 Wi-Fi 抓包

1. 确保手机和电脑处于可互通的局域网，并在电脑抓包工具中允许局域网接入。
2. 在 **ProxyVpn** 中新增或编辑配置，填入电脑局域网 IP 与端口。
3. 如发现目标 App（如 Flutter 应用或配置了 `Proxy.NO_PROXY` 的 OkHttp 客户端）抓不到包，可在首页将引擎从 **「系统代理」** 切换为 **「TUN 接管」**。

> [!TIP]
> **HTTPS 抓包提示**：ProxyVpn 仅负责将流量转发至桌面抓包工具。如需解密 HTTPS 明文，仍需在测试设备（或调试包 `network_security_config`）中信任对应抓包工具的根证书（CA）。

---

## 技术栈与结构

- **UI 与架构**：Kotlin + Jetpack Compose（Material 3）+ MVI 单向数据流（`ProxyContract` / `ProxyViewModel`）
- **核心模块**：
  - `vpn/ProxyVpnService.kt`：前台 VPN 服务与状态/通知生命周期管理
  - `vpn/ProxyEngine.kt`：`SystemHttpProxyEngine` 与 `TunForwardEngine` 引擎调度
  - `vpn/HevSocks5TunBackend.kt`：基于 `com.wgtunnel:hevtunnel`（`libhev-socks5-tunnel.so`）的 TUN 原生引擎封装
  - `vpn/LocalHttpToSocks5Bridge.kt` / `vpn/LocalSocks5ToHttpBridge.kt`：HTTP ↔ SOCKS5 协议双向本地桥接
  - `vpn/ProxyConnectivityChecker.kt`：代理端口连通性与握手探测
  - `tile/ProxyTileService.kt`：Android Quick Settings 快捷磁贴
  - `data/ProxyConfigRepository.kt`：多配置、引擎模式与分流规则持久化

---

## 构建要求

- **Min SDK**：28（Android 9.0）
- **Target / Compile SDK**：37
- 构建 Debug 包：
  ```bash
  ./gradlew :app:assembleDebug :app:testDebugUnitTest
  ```
