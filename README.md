# xConnect — Personal SSH + ProxyJump Android VPN

## English Documentation

### Overview
**xConnect** is a personal, Material Design 3 Android VPN client built strictly around **SSH tunneling on Port 22**, supporting optional **SSH ProxyJump** through an intermediate relay server.

### Core Features (Implementation Status)
- **Implemented (Beta `0.3.1`):**
  - Multiple saved SSH server configurations stored locally via Room (`SshConfigEntity`) with organized editor sections (`Connection Name` -> `Account` -> `Servers`).
  - Fixed Port `22` SSH authentication (username & password) with optional ProxyJump relay toggle and shared credentials.
  - Persistent background `HopVpnService` with automatic SSH health watchdog, Wi-Fi/mobile failover reconnection, and notification bar actions (**Connect / Reconnect**, **Stop**, **Exit**). Closing or swiping the app away keeps the service and VPN running; only **Exit** terminates the service.
  - Built-in **Ping (`google.com`)** check that automatically tests saved SSH configs (including ProxyJump relays) when disconnected or probes the active tunnel when connected, showing per-config latency badges directly in the server list.
  - High-throughput Kotlin `VpnService` packet forwarder (`TunForwarder` + `PacketUtils`) with non-blocking TUN I/O, batch write coalescing, out-of-order TCP segment reassembly, TTL-aware DNS caching over SSH (`8.8.8.8:53` / `1.1.1.1:53`), and hardware-accelerated SSH ciphers.
  - Minimalist gray-spectrum Material Design 3 UI with Dark Theme (default), Light Theme, user-selectable **Accent Colors** (`Sage`, `Neutral`, `Slate`, `Amber`, `Coral`), and English / Persian (`فارسی`, RTL) localization using bundled offline **Vazirmatn** fonts.
  - Custom xConnect ringed-planet vector brand logo across the app header, VPN notifications, day/night adaptive launcher icon, and density PNGs.
  - Automated GitHub Actions CI/CD workflow (`.github/workflows/android-release.yml`) building clean release APKs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, and `universal`).
- **Planned / Optional:**
  - Re-integrating DNS over HTTPS (DoH) after diagnostic validation.
  - SSH public/private key (`ed25519` / `rsa`) authentication option.

### Build & Multi-ABI Release Packaging
- **Multi-architecture release APK build:** `./gradlew :app:assembleRelease -PenableAbiSplits=true`
- **GitHub Actions CI/CD:**
  - Runs automatically on pushes/PRs to `main` or `master`, manual `workflow_dispatch`, and SemVer tags (`v*.*.*`).
  - Uploads multi-ABI release APKs as workflow artifacts and automatically publishes/updates a GitHub Beta Release (`v<APP_VERSION>`) with `xConnect-<Version>-Android-<ABI>.apk` and `SHA256SUMS.txt` on every non-PR run.
  - Optional repository secrets for consistent release signing across updates: `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, and `ANDROID_KEY_PASSWORD` (key alias `upload`). When omitted, CI automatically generates a release signing keystore so clean release APKs are always built without `-debug`.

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
- **پیاده‌سازی‌شده (Implemented - نسخه بتا `0.3.1`):**
  - ساخت، ویرایش، انتخاب و حذف چند کانفیگ SSH به صورت محلی با چیدمان منظم (`نام` ← بخش `Account` شامل یوزرنیم و پسورد ← بخش `Servers` شامل سرور نهایی و ProxyJump).
  - سرویس پس‌زمینه پایدار با بررسی مداوم سلامت تونل، اتصال مجدد خودکار هنگام قطع ارتباط یا تغییر شبکه (Wi-Fi / موبایل) و دکمه‌های **Connect / Reconnect**، **Stop** و **Exit** در نوتیفیکیشن بار.
  - ابزار **Ping (`google.com`)** با اتصال خودکار به کانفیگ‌های ذخیره‌شده (از جمله ProxyJump) در حالت قطع بودن VPN، و نمایش نتیجه پینگ به تفکیک هر سرور در لیست کانفیگ‌ها.
  - موتور پرسرعت انتقال بسته (`TunForwarder` + `PacketUtils`) با صف غیرمسدودکننده TUN، ادغام بسته‌های ارسالی، مرتب‌سازی بسته‌های خارج از ترتیب TCP، کش DNS و اولویت الگوریتم‌های سریع SSH.
  - رابط کاربری مینیمال دوزبانه (انگلیسی و فارسی راست‌به‌چپ با فونت داخلی **Vazirmatn**)، دو تم تیره و روشن و امکان انتخاب **رنگ تاکیدی (Accent Color)** در تنظیمات.
  - آیکون جدید سیاره حلقه‌دار xConnect در تمام بخش‌ها (لانچر اندروید تیره/روشن، نوتیفیکیشن بار و هدر برنامه).
  - ورک‌فلو خودکار GitHub Actions (`.github/workflows/android-release.yml`) برای ساخت و انتشار فایل‌های Release APK برای معماری‌های مختلف (`arm64-v8a`، `armeabi-v7a`، `x86`، `x86_64` و `universal`) بدون پسوند `-debug`.
- **در دست بررسی / برنامه‌ریزی‌شده (Planned):**
  - بازگردانی و بهینه‌سازی ماژول DNS over HTTPS (DoH).
  - پشتیبانی از کلید خصوصی SSH.

### راهنمای ساخت و انتشار چندمعماری در گیت‌هاب
- برای ساخت فایل‌های APK مجزا به ازای هر معماری از دستور `./gradlew :app:assembleRelease -PenableAbiSplits=true` استفاده می‌شود.
- با هر بار Push روی `main`/`master`، اجرای دستی از تب **Actions** یا ارسال تگ `v*.*.*`، پنج فایل Release APK (معماری‌های `arm64-v8a`، `armeabi-v7a`، `x86`، `x86_64` و `universal`) به همراه فایل `SHA256SUMS.txt` هم در Artifacts آپلود شده و هم به‌صورت خودکار در بخش **GitHub Releases** (نسخه Beta / Pre-release) منتشر می‌شوند.
- برای امضای ثابت در آپدیت‌های بعدی می‌توانید سکرت‌های `ANDROID_KEYSTORE_BASE64`، `ANDROID_STORE_PASSWORD` و `ANDROID_KEY_PASSWORD` (با `alias` برابر `upload`) را ثبت کنید؛ در غیر این صورت CI به‌صورت خودکار کلید انتشار موقت می‌سازد تا فایل‌های نهایی همیشه بدون پسوند `debug` تولید شوند.
