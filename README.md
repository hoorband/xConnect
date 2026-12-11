# xConnect — Personal SSH + ProxyJump Android VPN

## English Documentation

### Overview
**xConnect** is a personal, Material Design 3 Android VPN client built strictly around **SSH tunneling on Port 22**, supporting optional **SSH ProxyJump** through an intermediate relay server.

### Core Features (Implementation Status)
- **Implemented (Beta `0.3.0`):**
  - Multiple saved SSH server configurations stored locally via Room (`SshConfigEntity`) with organized editor sections (`Connection Name` -> `Account` -> `Servers`).
  - Fixed Port `22` SSH authentication (username & password) with optional ProxyJump relay toggle and shared credentials.
  - Persistent background `HopVpnService` with notification bar actions (**Connect / Reconnect**, **Stop**, **Exit**). Closing or swiping the app away keeps the service and VPN running; only **Exit** terminates the service.
  - Built-in **Ping (`google.com`)** check measuring end-to-end tunnel or direct latency in milliseconds.
  - Pure-Kotlin `VpnService` TUN packet forwarder (`TunForwarder` + `PacketUtils`) bridging TCP streams and DNS-over-TCP (`8.8.8.8:53` / `1.1.1.1:53`) through SSH `direct-tcpip` channels (`SshTunnelManager`).
  - Minimalist gray-spectrum Material Design 3 UI with Dark Theme (default), Light Theme, user-selectable **Accent Colors** (`Sage`, `Neutral`, `Slate`, `Amber`, `Coral`), and English / Persian (`فارسی`, RTL) localization using bundled offline **Vazirmatn** fonts.
  - Custom xConnect ringed-planet vector brand logo across the app header, VPN notifications, day/night adaptive launcher icon, and density PNGs.
  - Automated GitHub Actions CI/CD workflow (`.github/workflows/android-release.yml`) building per-architecture APKs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, and `universal`).
- **Planned / Optional:**
  - Re-integrating DNS over HTTPS (DoH) after diagnostic validation.
  - SSH public/private key (`ed25519` / `rsa`) authentication option.

### Build & Multi-ABI Release Packaging
- **Standard build:** `./gradlew :app:assembleDebug`
- **Multi-architecture APK build:** `./gradlew :app:assembleDebug -PenableAbiSplits=true` (or `assembleRelease`)
- **GitHub Actions CI/CD:**
  - Runs automatically on pushes/PRs to `main` or `master`, manual `workflow_dispatch`, and SemVer tags (`v*.*.*`).
  - Uploads multi-ABI APKs as workflow artifacts and automatically publishes/updates a GitHub Beta Release (`v<APP_VERSION>`) with `xConnect-<Version>-Android-<ABI>.apk` and `SHA256SUMS.txt` on every non-PR run.
  - Optional repository secrets for signed release APKs: `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, and `ANDROID_KEY_PASSWORD` (key alias `upload`). If omitted, installable debug-signed multi-ABI APKs are built automatically.

### Technology Stack & Architecture
- **Language:** Kotlin (100%)
- **UI Framework:** Jetpack Compose + Material Design 3 (bundled `Plus Jakarta Sans`, `Vazirmatn`, `JetBrains Mono`)
- **SSH Engine:** `com.github.mwiede:jsch` + BouncyCastle (`bcprov-jdk18on`)
- **Networking:** Android `VpnService`, pure-Kotlin IPv4/TCP/UDP/DNS packet engine
- **Persistence:** Room (`HopDatabase`) + Jetpack DataStore (`PreferencesRepository`)

---

## مستندات فارسی (Persian Documentation)

### معرفی پروژه
**xConnect** یک اپلیکیشن شخصی VPN اندروید (در نسخه بتا `0.x.x`) با طراحی **متریال ۳ (Material 3)** است که منحصراً بر پایه **تونل SSH روی پورت ۲۲** کار می‌کند و از **سرور رله (SSH ProxyJump)** پشتیبانی می‌نماید.

### وضعیت قابلیت‌ها
- **پیاده‌سازی‌شده (Implemented - نسخه بتا `0.3.0`):**
  - ساخت، ویرایش، انتخاب و حذف چند کانفیگ SSH به صورت محلی با چیدمان منظم (`نام` ← بخش `Account` شامل یوزرنیم و پسورد ← بخش `Servers` شامل سرور نهایی و ProxyJump).
  - سرویس پس‌زمینه پایدار با حضور آیکون در نوتیفیکیشن بار و دکمه‌های **Connect / Reconnect**، **Stop** و **Exit** (بستن برنامه اتصال را قطع نمی‌کند و سرویس فقط با زدن **Exit** از حافظه خارج می‌شود).
  - ابزار **Ping (`google.com`)** برای سنجش کیفیت و تاخیر اتصال (درون تونل SSH یا مستقیم).
  - انتقال ترافیک TCP و درخواست‌های DNS (به‌صورت DNS-over-TCP از داخل کانال SSH روی `8.8.8.8:53`).
  - رابط کاربری مینیمال دوزبانه (انگلیسی و فارسی راست‌به‌چپ با فونت داخلی **Vazirmatn**)، دو تم تیره و روشن و امکان انتخاب **رنگ تاکیدی (Accent Color)** در تنظیمات.
  - آیکون جدید سیاره حلقه‌دار xConnect در تمام بخش‌ها (لانچر اندروید تیره/روشن، نوتیفیکیشن بار و هدر برنامه).
  - ورک‌فلو خودکار GitHub Actions (`.github/workflows/android-release.yml`) برای ساخت و انتشار فایل‌های APK برای معماری‌های مختلف (`arm64-v8a`، `armeabi-v7a`، `x86`، `x86_64` و `universal`).
- **در دست بررسی / برنامه‌ریزی‌شده (Planned):**
  - بازگردانی و بهینه‌سازی ماژول DNS over HTTPS (DoH).
  - پشتیبانی از کلید خصوصی SSH.

### راهنمای ساخت و انتشار چندمعماری در گیت‌هاب
- برای ساخت فایل‌های APK مجزا به ازای هر معماری از دستور `./gradlew :app:assembleDebug -PenableAbiSplits=true` استفاده می‌شود.
- با هر بار Push روی `main`/`master`، اجرای دستی از تب **Actions** یا ارسال تگ `v*.*.*`، پنج فایل APK (معماری‌های `arm64-v8a`، `armeabi-v7a`، `x86`، `x86_64` و `universal`) به همراه فایل `SHA256SUMS.txt` هم در Artifacts آپلود شده و هم به‌صورت خودکار در بخش **GitHub Releases** (نسخه Beta / Pre-release) منتشر می‌شوند.
- در صورت تنظیم سکرت‌های `ANDROID_KEYSTORE_BASE64`، `ANDROID_STORE_PASSWORD` و `ANDROID_KEY_PASSWORD` (با `alias` برابر `upload`) نسخه Release امضاشده و در غیر این صورت نسخه Debug قابل نصب ساخته می‌شود.
