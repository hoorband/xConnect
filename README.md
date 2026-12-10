# xConnect — Personal SSH + ProxyJump Android VPN

## English Documentation

### Overview
**xConnect** is a personal, Material Design 3 Android VPN client built strictly around **SSH tunneling on Port 22**, supporting optional **SSH ProxyJump** through an intermediate relay server.

### Core Features (Implementation Status)
- **Implemented:**
  - Multiple saved SSH server configurations stored locally via Room (`SshConfigEntity`).
  - Fixed Port `22` SSH authentication (username & password) with optional ProxyJump relay toggle and shared credentials.
  - Pure-Kotlin `VpnService` TUN packet forwarder (`TunForwarder` + `PacketUtils`) bridging TCP streams and DNS-over-TCP (`8.8.8.8:53` / `1.1.1.1:53`) through SSH `direct-tcpip` channels (`SshTunnelManager`).
  - Minimalist gray-spectrum Material Design 3 UI with Dark Theme (default) & Light Theme, plus English (default) & Persian (`فارسی`, full RTL) localization.
  - Custom xConnect geometric vector brand logo across the app header, VPN notifications, adaptive launcher icon (with Android 13+ monochrome support), and density PNGs.
  - Adaptive navigation (`NavigationBar` on phones, `NavigationRail` on tablets/foldables) and live tunnel diagnostics logs.
  - Automated GitHub Actions CI/CD workflow (`.github/workflows/android-release.yml`) building per-architecture APKs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, and `universal`).
- **Planned / Optional:**
  - Re-integrating DNS over HTTPS (DoH) after diagnostic validation.
  - SSH public/private key (`ed25519` / `rsa`) authentication option.

### Build & Multi-ABI Release Packaging
- **Standard build:** `./gradlew :app:assembleDebug`
- **Multi-architecture APK build:** `./gradlew :app:assembleDebug -PenableAbiSplits=true` (or `assembleRelease`)
- **GitHub Actions CI/CD:**
  - Runs automatically on pushes/PRs to `main` or `master`, manual `workflow_dispatch`, and SemVer tags (`v*.*.*`).
  - Uploads multi-ABI APKs as workflow artifacts on every run and publishes a GitHub Release with `xConnect-<Version>-Android-<ABI>.apk` and `SHA256SUMS.txt` when a matching `v*.*.*` tag is pushed.
  - Optional repository secrets for signed release APKs: `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, and `ANDROID_KEY_PASSWORD` (key alias `upload`). If omitted, installable debug-signed multi-ABI APKs are built automatically.

### Technology Stack & Architecture
- **Language:** Kotlin (100%)
- **UI Framework:** Jetpack Compose + Material Design 3
- **SSH Engine:** `com.github.mwiede:jsch` + BouncyCastle (`bcprov-jdk18on`)
- **Networking:** Android `VpnService`, pure-Kotlin IPv4/TCP/UDP/DNS packet engine
- **Persistence:** Room (`HopDatabase`) + Jetpack DataStore (`PreferencesRepository`)

---

## مستندات فارسی (Persian Documentation)

### معرفی پروژه
**xConnect** یک اپلیکیشن شخصی VPN اندروید با طراحی **متریال ۳ (Material 3)** است که منحصراً بر پایه **تونل SSH روی پورت ۲۲** کار می‌کند و از **سرور رله (SSH ProxyJump)** پشتیبانی می‌نماید.

### وضعیت قابلیت‌ها
- **پیاده‌سازی‌شده (Implemented):**
  - ساخت، ویرایش، انتخاب و حذف چند کانفیگ SSH به صورت محلی در دیتابیس Room.
  - اتصال SSH روی پورت ثابت ۲۲ با امکان فعال‌سازی سرور رله (ProxyJump) و استفاده از یوزرنیم و پسورد یکسان.
  - انتقال ترافیک TCP و درخواست‌های DNS (به‌صورت DNS-over-TCP از داخل کانال SSH روی `8.8.8.8:53`).
  - رابط کاربری مینیمال دوزبانه (انگلیسی پیش‌فرض و فارسی راست‌به‌چپ) و دو تم تیره (پیش‌فرض) و روشن.
  - آیکون و لوگوی اختصاصی برداری xConnect برای لانچر اندروید (Adaptive + Monochrome)، هدر برنامه و اعلان سرویس VPN.
  - ورک‌فلو خودکار GitHub Actions (`.github/workflows/android-release.yml`) برای ساخت و انتشار فایل‌های APK برای معماری‌های مختلف (`arm64-v8a`، `armeabi-v7a`، `x86`، `x86_64` و `universal`).
- **در دست بررسی / برنامه‌ریزی‌شده (Planned):**
  - بازگردانی و بهینه‌سازی ماژول DNS over HTTPS (DoH).
  - پشتیبانی از کلید خصوصی SSH.

### راهنمای ساخت و انتشار چندمعماری در گیت‌هاب
- برای ساخت فایل‌های APK مجزا به ازای هر معماری از دستور `./gradlew :app:assembleDebug -PenableAbiSplits=true` استفاده می‌شود.
- با هر بار Push روی `main`/`master` یا اجرای دستی از تب **Actions**، پنج فایل APK (معماری‌های `arm64-v8a`، `armeabi-v7a`، `x86`، `x86_64` و `universal`) به همراه فایل `SHA256SUMS.txt` در بخش Artifacts آپلود می‌شوند.
- با ارسال تگ نسخه مطابق با `versionName` (مثلاً `v1.2.0`)، یک **GitHub Release** منتشر شده و همه فایل‌های APK به آن پیوست می‌شوند.
- در صورت تنظیم سکرت‌های `ANDROID_KEYSTORE_BASE64`، `ANDROID_STORE_PASSWORD` و `ANDROID_KEY_PASSWORD` (با `alias` برابر `upload`) نسخه Release امضاشده و در غیر این صورت نسخه Debug قابل نصب ساخته می‌شود.
