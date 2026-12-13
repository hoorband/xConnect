# Changelog

## [0.3.1] - 2026-12-13
- **Product Name:** xConnect
- **New Version:** `0.3.1` (Beta, `versionCode = 12`)
- **Previous Version:** `0.3.0`
- **Release Category:** PATCH (Tunnel Stability, Speed Engine, Auto-Connect Ping & Clean Release Builds)

### Performance & Stability Improvements
- **Eliminated 1–2 Minute Tunnel Stalls:** Replaced `Dispatchers.IO` (64-thread cap) inside `TunForwarder` with a dedicated unbounded cached I/O thread pool so 60+ concurrent app sockets no longer starve DNS or new TCP handshakes.
- **Non-Blocking TUN Loop & Write Batching:** Moved TUN packet writing onto a dedicated channel-backed writer coroutine (`tunWriteChannel`), introduced per-flow asynchronous outbound queues with greedy batch coalescing (up to 32 KB per flush), enabled `TCP_NODELAY`, `SO_KEEPALIVE`, `256 KB` socket buffers, and prioritized fast SSH ciphers (`aes128-gcm@openssh.com`, `chacha20-poly1305@openssh.com`, `aes128-ctr`).
- **TCP Out-of-Order Reassembly & TTL-Aware DNS Cache:** Added modular 32-bit sequence ordering, out-of-order segment buffering (`TreeMap`), 1500-byte MTU / 1460-byte TCP MSS, and an in-memory TTL-aware DNS cache to avoid redundant SSH round trips on every lookup.
- **Auto-Reconnect Health Watchdog & Network Failover:** Added 3-second SSH liveness monitoring with exponential backoff (`1.5s`–`8s`) and `ConnectivityManager` callbacks for seamless Wi-Fi/mobile network switching without manual Reconnect.

### Feature & CI Updates
- **Auto-Connect Config Ping (`google.com`):** Tapping **Ping** while disconnected now automatically connects through each saved SSH config (including ProxyJump relays), measures `www.google.com:443` latency per config, displays per-config latency badges directly in the server list, and disconnects cleanly.
- **Clean Release APKs (No `-debug`):** Updated `.github/workflows/android-release.yml` to always build signed `release` multi-ABI APKs (`xConnect-<version>-Android-<abi>.apk`) with no `-debug` suffix or debug APK fallback.

---

## [0.3.0] - 2026-12-11
- **Product Name:** xConnect
- **New Version:** `0.3.0` (Beta, `versionCode = 11`)
- **Previous Version:** `1.2.3` (switched major version from `1` to `0` to reflect Beta status)
- **Release Category:** MINOR (Beta Features, Persistent Service, Fonts & CI Release Fix)

### New Features
- **Ringed-Planet Icon Everywhere:** Replaced launcher icons (`ic_launcher_foreground.xml` day/night + mipmap PNGs), Android notification bar icon, and in-app brand icon with the new ringed-planet SVG adapted strictly to the neutral light/dark gray spectrum (`#DCDCDC` / `#282828`).
- **Persistent Background Service & Notification Controls:** `HopVpnService` now starts in persistent foreground standby mode and keeps running even if the user closes or swipes the app UI away. Added quick notification bar actions: **Connect / Reconnect**, **Stop** (disconnects tunnel while keeping standby service alive), and **Exit** (the only action that terminates the service and removes it from memory).
- **Google Latency Ping Check:** Added a **Ping (`www.google.com`)** quality check card on the home screen measuring TCP connect latency directly or through the active SSH/ProxyJump tunnel.
- **Selectable Accent Colors:** Added an **Accent Color** picker in Settings (`Sage`, `Neutral`, `Slate`, `Amber`, `Coral`) calibrated for both dark charcoal and light stone themes.
- **Bundled Full-Glyph Persian Vazirmatn Font:** Embedded static `Vazirmatn` Regular, Medium, SemiBold, and Bold `.ttf` font files directly inside `res/font/` and wired all 15 Material 3 typography slots so Persian UI renders offline without relying on system fonts.
- **Reorganized Config Editor Sheet:** Reordered fields into **Connection Name** → **Account** (`Username`, `Password`) → **Servers** (`Final Server`, `ProxyJump Relay`) with clear section headers and spacing.

### Bug Fixes & CI/CD Improvements
- Fixed empty GitHub **Releases** page by publishing multi-ABI APKs as a GitHub Pre-release automatically on `main`/`master` pushes and `workflow_dispatch` runs (in addition to `v*.*.*` tag pushes).
- Changed `versionName` to `0.3.0` while preserving monotonic `versionCode = 11` for smooth Android APK upgrades.

---

## [1.2.3] - 2026-12-11
- **Product Name:** xConnect
- **New Version:** `1.2.3`
- **Previous Version:** `1.2.2`
- **Release Category:** PATCH (CI/CD JDK Fix)

### Bug Fixes
- Updated `.github/workflows/android-release.yml` from JDK 17 to **JDK 21** (`Temurin 21`), resolving `UnsupportedOperationException` in Robolectric `DefaultSdkProvider` for Android SDK 36 unit tests.

---

## [1.2.2] - 2026-12-11
- **Product Name:** xConnect
- **New Version:** `1.2.2`
- **Previous Version:** `1.2.1`
- **Release Category:** PATCH (CI/CD Bug Fix)

### Bug Fixes
- Replaced `android-actions/setup-android@v3` in `.github/workflows/android-release.yml` (which failed with `Warning: Failed to find package 'tools'`) with direct license acceptance via the runner's preinstalled `cmdline-tools` `sdkmanager`.

---

## [1.2.1] - 2026-12-11
- **Product Name:** xConnect
- **New Version:** `1.2.1`
- **Previous Version:** `1.2.0`
- **Release Category:** PATCH (Visual / Icon Color Alignment)

### Improvements
- Aligned all launcher and in-app xConnect icons strictly with the neutral light/dark gray-spectrum theme (`#DCDCDC` on `#464646`–`#2E2E2E` in dark mode, `#282828` on `#DFDFDF`–`#CFCFCF` in light mode) and removed saturated color accents from the icon strokes.
- Added day/night adaptive icon resources (`drawable/` for light gray and `drawable-night/` for dark charcoal gray) alongside updated neutral charcoal PNG fallbacks across all mipmap densities.

---

## [1.2.0] - 2026-12-10
- **Product Name:** xConnect
- **New Version:** `1.2.0`
- **Previous Version:** `1.1.1`
- **Release Category:** MINOR (Rebranding & Custom Icon)

### Improvements
- Renamed the application to **xConnect** across launcher metadata, Gradle project name, top app bar, VPN foreground notifications, and GitHub Actions release artifact naming.
- Replaced the launcher and in-app brand icons with the user-provided minimalist geometric SVG mark (`ic_xconnect_logo.xml`, adaptive `ic_launcher_foreground.xml`, monochrome Android 13+ layer, and raster PNGs across `mdpi`–`xxxhdpi`).
- Removed unused legacy hero/icon JPEG assets to reduce APK size.

---

## [1.1.1] - 2026-12-10
- **Product Name:** HopTunnel
- **New Version:** `1.1.1`
- **Previous Version:** `1.1.0`
- **Release Category:** PATCH (CI/CD & Multi-Architecture Packaging)

### Improvements
- Added conditional ABI splits in `app/build.gradle.kts` (`-PenableAbiSplits=true`) generating per-architecture APKs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) alongside a `universal` APK without changing the default build output path.
- Updated `.github/workflows/android-release.yml` to automatically run tests, build all five architecture APKs (signed release when secrets are configured, or installable debug-signed APKs otherwise), generate `SHA256SUMS.txt`, upload GitHub Actions artifacts, and attach all APKs to GitHub Releases on `v*.*.*` tag pushes.

---

## [1.1.0] - 2026-12-10
- **Product Name:** HopTunnel
- **New Version:** `1.1.0`
- **Previous Version:** `1.0.3`
- **Release Category:** MINOR (UI/UX Redesign)

### Improvements
- Redesigned the entire interface around a **Less is More** minimalist philosophy: removed hero artwork, glowing orbs, elevation shadows, indicator pill highlights, and multi-card clutter.
- Replaced heavy cards with flat surfaces separated by crisp `1.dp` hairline borders and dividers.
- Introduced a calibrated gray-spectrum color system avoiding pure black (`#000000`) and pure white (`#FFFFFF`) by 12%–20%: charcoal gray (`#2E2E2E`–`#505050`) for Dark Theme (default) and stone gray (`#D6D6D6`–`#DFDFDF`) for Light Theme, paired with a restrained sage-teal accent.

---

## [1.0.3] - 2026-12-10
- **Product Name:** HopTunnel
- **New Version:** `1.0.3`
- **Previous Version:** `1.0.2`
- **Release Category:** PATCH (Diagnostic / Simplification)

### Changes
- Removed the DoH module and routed UDP port 53 DNS queries directly over standard DNS-over-TCP (`8.8.8.8:53`) inside the SSH `direct-tcpip` tunnel.

---

## [1.0.2] - 2026-12-10
- Replaced `ChannelSocketAdapter` with a local RFC 1928 SOCKS5 loopback bridge inside `SshTunnelManager`.

## [1.0.1] - 2026-12-10
- Fixed `VpnService.protect() failed for ssh socket` by establishing TUN before socket protection and binding sockets prior to `protect()`.

## [1.0.0] - 2026-12-10
- Initial release of HopTunnel.
