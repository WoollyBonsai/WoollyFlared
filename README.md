# WoollyFlared

A built-in `cloudflared` TCP tunnel wrapper mod for **Minecraft 26.3 (Fabric)** that lets you seamlessly connect to Minecraft servers hosted behind Cloudflare Tunnels — without running external scripts, terminal windows, or extra packages — while keeping ping and throughput near native performance.

---

## Screenshots

### Add Server / Direct Connection Tunnel Dropdown
| Selecting Tunnel Mode (`None` / `Cloudflared`) | Cloudflared Tunnel Enabled |
| :---: | :---: |
| ![Add Server Tunnel Dropdown](screenshots/Screenshot_20261212_091556.png) | ![Add Server Cloudflared Selected](screenshots/Screenshot_20261212_091623.png) |

### Options → Tunnels... Configuration Screen
![WoollyFlared Tunnels Settings](screenshots/Screenshot_20261212_091510.png)

---

## Features

- **In-Game Tunnel Selector Dropdown**
  - Compact dropdown in the top-right corner of **Add Server / Edit Server** (`ManageServerScreen`) and **Direct Connection** (`DirectJoinServerScreen`).
  - Defaults to **None** and includes **Cloudflared**.
  - Per-server tunnel choices are saved directly with your server list (`servers.dat` + `config/woollyflared.json`).
- **Automatic Cross-OS `cloudflared` Management (Local Minecraft Folder)**
  - Supports **Windows** (`amd64`, `x86`), **macOS** (`arm64` Apple Silicon & `amd64` Intel, including `.tgz` extraction), **Linux** (`amd64`, `arm64`, `armhf`, `x86`), and **Android launchers** such as **MojoLauncher / PojavLauncher** (`arm64`, `armhf`, `amd64`, `x86`).
  - Automatically checks a custom override path, `<minecraft>/woollyflared/bin/cloudflared[.exe]`, and system `PATH` / standard directories.
  - When missing, automatically downloads the official `cloudflared` release binary directly into **`<minecraft>/woollyflared/bin/`** (never modifying system directories or requiring root/admin permissions).
  - **Error-Proof Manual Fallback Prompt**: If automatic download fails (offline, firewall, or restricted network), WoollyFlared displays an interactive prompt showing the exact official download link (with **Open Download Link** / **Copy Download URL**), the target `<minecraft>/woollyflared/bin/` folder (with **Open Target Folder** / **Copy Folder Path**), and a **Verify / Retry** button.
- **Ping-Centric, Near-Native Performance**
  - Automatically establishes `cloudflared access tcp --hostname <host> --url 127.0.0.1:<port>` on an explicit IPv4 loopback socket (`127.0.0.1`) to avoid DNS/IPv6 resolution stalls.
  - Minecraft's Netty pipeline connects straight to `cloudflared` with `TCP_NODELAY` and zero extra Java proxy hops.
  - **Warm tunnel reuse & pre-warming**: active tunnels stay warm across Multiplayer server-list pings and joining, eliminating repeated TLS/WebSocket handshakes and process-spawn latency.
- **Customizable Launch Commands (`Options -> Tunnels...`)**
  - Dedicated **Tunnels...** screen inside Minecraft's **Options** menu to edit the full launch command template, append extra `cloudflared` CLI flags (e.g. `--protocol quic`, `--edge-ip-version 4`, `--header ...`, service token flags), override the binary path, tune keep-alive/idle timeouts, verify/download `cloudflared`, or restart active tunnels.
- **Cloudflare Access Browser Auth Support**
  - Automatically detects Cloudflare Access authentication URLs from `cloudflared` output, opens your system browser if needed, and displays an **Open Auth in Browser** button directly on the Connecting screen when login is required.

---

## Requirements & Dependencies

### Runtime Dependencies
| Dependency | Version / Details | Required | License |
| --- | --- | --- | --- |
| **Minecraft** | `26.3` | Yes | Proprietary (Mojang) |
| **Java** | `25` or newer | Yes | GPL-2.0 w/ Classpath Exception |
| **Fabric Loader** | `>= 0.20.1` | Yes | Apache-2.0 |
| **Fabric API** | `0.169.0+26.3` (or compatible `26.3` build) | Yes | Apache-2.0 |
| **MixinExtras** | `0.5.5` (bundled inside Fabric Loader `0.20.1+`) | Bundled | MIT |
| **cloudflared** | Official Cloudflare CLI binary (auto-downloaded into `<minecraft>/woollyflared/bin/`, or pre-installed on system `PATH`) | Auto-managed | Apache-2.0 |

*(Minecraft also bundles Gson and SLF4J at runtime; WoollyFlared ships zero extra third-party runtime JARs.)*

### Build & Test Dependencies
- **Fabric Loom**: `1.19.7` (non-remapping Loom for unobfuscated Minecraft `26.3`)
- **Gradle**: `9.8.2` (included via `./gradlew`)
- **JUnit Jupiter** (`5.12.2`): unit & integration tests only (not packaged in the release JAR)

---

## How to Use

### 1. Install the Mod
1. Install **Fabric Loader** (`0.20.1+`) for **Minecraft 26.3**.
2. Place **Fabric API** (`26.3`) and `WoollyFlared_v1_0.jar` into your `.minecraft/mods/` folder.
3. Launch Minecraft. On first Cloudflared connection (or via **Options → Tunnels... → Verify / Download Binary**), WoollyFlared locates an existing `cloudflared` binary or downloads it into `<minecraft>/woollyflared/bin/`.

### 2. Connect to a Server via Cloudflared
- **Saved Server**: Open **Multiplayer → Add Server** (or **Edit** an existing server), change the top-right dropdown from `Tunnel: None ▼` to `Tunnel: Cloudflared ▼`, enter your tunnel hostname (e.g. `mc.example.com`) in **Server Address**, and click **Done**.
- **Direct Connection**: Open **Multiplayer → Direct Connection**, switch the top-right dropdown to `Tunnel: Cloudflared ▼`, enter the hostname, and click **Join Server**.

### 3. Manual Binary Fallback (If Auto-Download Fails)
If your network blocks GitHub downloads, WoollyFlared opens a **cloudflared Binary Required** prompt:
1. Click **Open Download Link** (or **Copy Download URL**) to fetch the binary for your OS.
2. On macOS, extract `cloudflared` from the downloaded `.tgz`. On Windows/Linux/Android, ensure the file is named `cloudflared.exe` (Windows) or `cloudflared` (macOS/Linux/Android).
3. Click **Open Target Folder** to open `<minecraft>/woollyflared/bin/`, paste the binary inside, and click **Verify / Retry**.

### 4. Customize Tunnel Commands (`Options → Tunnels...`)
Go to **Options → Tunnels...** to configure:
- **Launch Command Template**: Default is:
  ```text
  {binary} access tcp --hostname {hostname} --url {url} {extra_args}
  ```
  Supported placeholders:
  - `{binary}` — resolved path to `cloudflared`
  - `{hostname}` — extracted server hostname
  - `{url}` — local loopback endpoint (`127.0.0.1:<port>`)
  - `{host}` — local bind host (`127.0.0.1`)
  - `{port}` — allocated local TCP port
  - `{extra_args}` — tokenized contents of **Extra Launch Arguments**
- **Extra Launch Arguments**: Append flags without rewriting the full template, e.g.:
  ```text
  --protocol quic --edge-ip-version 4
  ```
- **Custom Binary Path**: Override auto-detection with a specific `cloudflared` executable path.
- **Auto-Download cloudflared / Open Browser on Auth / Keep Tunnels Warm / Pre-warm on Server List / Idle Timeout**: Fine-tune behavior and latency caching.

### Android (MojoLauncher / PojavLauncher) Notes
- WoollyFlared detects Android launchers (`ANDROID_ROOT` / `MOJO_DIR` / `POJAV_*`) and downloads the static `cloudflared-linux-arm64` (or matching arch) binary into `<gameDir>/woollyflared/bin/`.
- Because Android shared storage (`/storage/emulated/0/...`) is typically mounted `noexec`, WoollyFlared automatically stages an executable copy into the launcher's internal app directory before launching `cloudflared`.
- **DNS caveat on unrooted Android**: Official static `cloudflared` binaries use Go's pure DNS resolver, which expects `/etc/resolv.conf`. On unrooted Android devices without `/etc/resolv.conf` (e.g., outside a Termux/proot environment), Go DNS lookups may fail unless a `resolv.conf` environment is provided by the device/launcher.

### Configuration File
Settings are stored at `<minecraft>/config/woollyflared.json`:
```json
{
  "customBinaryPath": "",
  "launchCommandTemplate": "{binary} access tcp --hostname {hostname} --url {url} {extra_args}",
  "extraArgs": "",
  "autoDownloadBinary": true,
  "openBrowserOnAuth": true,
  "keepTunnelAlive": true,
  "prewarmOnMultiplayerScreen": true,
  "idleTimeoutSeconds": 300,
  "readyTimeoutSeconds": 15,
  "serverTunnels": {}
}
```

---

## Development & Building from Source

### Prerequisites
- **JDK 25** (including `javac`; e.g. `java-25-openjdk-devel` on Fedora)
- Internet access on first build to fetch Minecraft 26.3, Fabric API, and Gradle dependencies

### Clone & Setup
```bash
git clone https://github.com/WoollyBonsai/WoollyFlared.git
cd WoollyFlared
```

> **Linux / IPv6 Tip**: If Gradle times out connecting to `services.gradle.org` over IPv6, prefix commands with `JAVA_OPTS="-Djava.net.preferIPv4Stack=true"`.

### Common Gradle Tasks
```bash
# Generate decompiled Minecraft 26.3 sources for IDE inspection
./gradlew genSources

# Run unit & integration tests
./gradlew test

# Build the mod JAR (output: build/libs/woollyflared-<version>.jar)
./gradlew build

# Launch a development Minecraft 26.3 client with WoollyFlared loaded
./gradlew runClient
```

### Project Structure
```text
src/
├── main/
│   ├── java/com/woollybonsai/woollyflared/core/
│   │   ├── BrowserLauncher.java            # Cross-OS browser & folder opener (incl. Android)
│   │   ├── CloudflaredBinaryException.java # Actionable failure info for manual binary setup
│   │   ├── CloudflaredBinaryManager.java   # OS/arch detection, <gameDir> install, & Android staging
│   │   ├── CommandLineParser.java          # Safe quote-aware command template parser (no shell)
│   │   ├── OsPlatform.java                 # Windows / macOS / Linux / Android + CPU arch resolver
│   │   ├── TunnelManager.java              # Persistent 127.0.0.1 tunnel pool, auth watcher, & reaper
│   │   ├── TunnelMode.java                 # None / Cloudflared enum
│   │   └── WoollyFlaredConfig.java         # JSON config persistence (config/woollyflared.json)
│   └── resources/fabric.mod.json
├── client/
│   ├── java/com/woollybonsai/woollyflared/
│   │   ├── WoollyFlaredClient.java         # Client entrypoint & lifecycle shutdown hooks
│   │   ├── TunnelServerDataAccess.java     # Duck interface on ServerData
│   │   ├── gui/
│   │   │   ├── BinaryInstallPromptScreen.java # Error-proof manual download/folder prompt UI
│   │   │   ├── TunnelDropdownWidget.java      # Top-right dropdown widget
│   │   │   └── TunnelsConfigScreen.java       # Options -> Tunnels... configuration UI
│   │   └── mixin/
│   │       ├── ConnectScreenMixin.java            # Establishes tunnel & auth/prompt UI before connecting
│   │       ├── DirectJoinServerScreenMixin.java   # Adds top-right dropdown to Direct Connection
│   │       ├── JoinMultiplayerScreenMixin.java    # Pre-warms tunnels & syncs edited server modes
│   │       ├── ManageServerScreenMixin.java       # Adds top-right dropdown to Add/Edit Server
│   │       ├── OptionsScreenMixin.java            # Adds "Tunnels..." button to Options
│   │       ├── ServerDataMixin.java               # Persists tunnel mode in servers.dat NBT
│   │       └── ServerStatusPingerMixin.java       # Routes multiplayer list pings through warm tunnels
│   └── resources/
│       ├── woollyflared.client.mixins.json
│       └── assets/woollyflared/
└── test/
    └── java/com/woollybonsai/woollyflared/core/
        └── WoollyFlaredCoreTest.java       # JUnit 5 test suite
```

### Notes for Contributors
- Minecraft `26.1+` is unobfuscated; this project uses `net.fabricmc.fabric-loom` (non-remap) and official Mojang class names (`GuiGraphicsExtractor`, `ManageServerScreen`, `DirectJoinServerScreen`, etc.).
- Keep `src/main/.../core/` independent of Minecraft client classes so core tunnel/CLI/platform logic stays testable under standard JUnit 5 without requiring a game runtime.
- Avoid introducing intermediate Java socket proxies in front of `cloudflared` so latency and packet pacing stay as close to native as possible.

---

## License

WoollyFlared is licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE) for full terms.

All runtime dependencies (**Fabric Loader**, **Fabric API**, and **cloudflared**) are licensed under the **Apache License 2.0**, and **MixinExtras** is licensed under the **MIT License**, both of which are compatible with GPL-3.0.
