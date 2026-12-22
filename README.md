<div align="center">

<img src="app/src/main/res/drawable/ic_pms_tag.xml" width="64" alt="Tory Deals Logo" />

# Tory Deals (`com.tory.pms`)

**Privacy-first, 100% offline Android SMS discount & promo finder with a 136 KB on-device INT8 Persian AI model.**

No backend. No raw SMS uploads. Encrypted on-device vault. Auditable open-source core.

[![Download APK](https://img.shields.io/badge/Download-tory.ir%2Fdeals-0F766E?style=for-the-badge&logo=android&logoColor=white)](https://tory.ir/deals)
[![Release](https://img.shields.io/github/v/release/kordeviant/pms?style=for-the-badge&color=0D9488)](https://github.com/kordeviant/pms/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/kordeviant/pms/ci.yml?style=for-the-badge&label=CI)](https://github.com/kordeviant/pms/actions)
[![Privacy](https://img.shields.io/badge/SMS%20Uploads-0%20bytes-10B981?style=for-the-badge)](https://tory.ir/deals)

[Website & Direct APK](https://tory.ir/deals) · [Releases](https://github.com/kordeviant/pms/releases) · [Architecture](#-architecture) · [Why It's Safe](#-why-its-safe) · [iOS Shortcut Bridge](#-ios--web-support-zero-server) · [Build](#-build--test)

</div>

---

## Screenshots

<div align="center">
  <table>
    <tr>
      <td align="center"><img src="docs/screenshots/fa-1-feed.png" width="210" alt="Persian feed with unified status tabs and 3-up hero carousel" /><br/><sub><b>Persian RTL Feed</b> · Unified tabs &amp; value colors</sub></td>
      <td align="center"><img src="docs/screenshots/en-1-feed.png" width="210" alt="Auto English feed with dynamic chips and 3-up carousel" /><br/><sub><b>Auto English Feed</b> · Dynamic chips &amp; clean sort</sub></td>
      <td align="center"><img src="docs/screenshots/en-2-sheet.png" width="210" alt="Detail BottomSheet with masked code and redacted SMS" /><br/><sub><b>Detail Sheet</b> · Masked code &amp; on-demand SMS</sub></td>
      <td align="center"><img src="docs/screenshots/en-3-privacy.png" width="210" alt="Smart background alerts, security matrix, and iOS Shortcut flow" /><br/><sub><b>Privacy &amp; iOS Bridge</b> · <code>#sms=</code> local flow</sub></td>
    </tr>
  </table>
  <sub><i>All screenshots use synthetic demo data — zero personal SMS or real user coupon codes.</i></sub>
</div>

---

## Goals & Why This Exists

Every month, real discount codes worth millions of Toman get buried under noisy promotional SMS messages — expired before you remember to use them when opening Digikala, Snapp, Snappfood, Okala, Tapsi, or Technolife.

**Closed-source SMS readers ask for too much trust.** Our goals:

1. **Zero-cloud privacy:** Parse promotional SMS completely on-device so raw message bodies never leave your phone.
2. **Real value ranking:** Separate **monetary value** (e.g., `1.5M Toman`) from **time urgency** so huge deals always stand out.
3. **Smart auto-language & theming:** Automatically detects **Persian (`fa` RTL)** vs **English (`en` LTR)** (checking OS locales → enabled Persian IME → `Asia/Tehran` timezone) with full **Dark / Light Material 3 parity** and a manual switcher in Settings.
4. **Honest, auditable monetization:** All ad adapters live in isolated modules behind `:ad-api`; public source compiles with zero secrets using `:ad-noop`.
5. **Global multi-flavor foundation:** One clean codebase serving both direct APK (`irDirect`) and Play-compliant (`globalStore`) releases.

---

## Why It's Safe

| Guarantee | Tory Deals (`com.tory.pms`) | Typical closed-source SMS apps |
|---|---|---|
| Raw SMS sent to servers | **Never (0 bytes)** | Often uploaded for "cloud parsing" |
| `:core-parser` & `:core-ai` `INTERNET` permission | **None (pure Kotlin JVM)** | Bundled with analytics/network SDKs |
| Stored raw SMS bodies | **None** (read on-demand only in viewer) | Plaintext local DB or cloud backup |
| Local promo vault encryption | **Android Keystore AES-256-GCM envelope** | Unencrypted SQLite |
| Self-updater integrity (`irDirect`) | **HTTPS-only + strict `SHA-256` gate** | Unverified APK downloads |
| Google Play flavor (`globalStore`) | **Zero `READ_SMS` / `RECEIVE_SMS` / `REQUEST_INSTALL_PACKAGES`** | Single bloated permission set |
| Source code & CI | **Open-source + reproducible R8 builds** | Black box |

> **Never hidden VPNs or fake geo-routing.** Official releases inject only signing keys and ad unit IDs via GitHub Actions Secrets (`.github/workflows/release.yml`).

---

## Key Features

- **Zero-click delta sync:** Automatically analyzes your SMS inbox in fast batched passes (~3,030 encrypted promos / 15s via `env1:` envelope encryption) and reacts to new promos instantly.
- **136 KB INT8 on-device Persian AI (`:core-ai`):** Pure-Kotlin hashed-ngram model (`is_promo` 99.3% val, `expiry_intent` 95.4% unseen slang FP32=INT8, `category` 83.7%) paired with exact `JalaliCalendar` date resolution.
- **Value vs Expiry UI:** Segmented sort bar (**Highest Value** / **Expiring Soon**), **strict Value-only 3-dot color key** (`500K+` / `150K+` / `50K+`), **3-up horizontal hero carousel**, scannable vertical rows, and a Material 3 detail BottomSheet with an explicit **Not used / Used** checkbox.
- **Battery-safe smart alerts:** Detects foreground merchant apps (`com.digikala.firebolt`, `cab.snapp.passenger`, `com.okala`, etc.) using screen-on-only polling (`PromoWatcherService`) and triggers localized heads-up notifications (plus an **opt-in** floating overlay bubble).
- **Remote-weighted A/B ad waterfall (`:ad-ir-waterfall`):** Single APK supporting `Adivery 4.10.0 ⇄ Tapsell Plus 2.3.3 → House-Ad Sponsor Dialog` with timeout fallback so failed/no-fill ads never block your code.
- **Evergreen one-click self-updater (`irDirect`):** Reads `https://tory.ir/releases/pms/apps.json`, verifies `SHA-256`, and launches the Android system `PackageInstaller` via `FileProvider`.

---

## iOS & Web Support (Zero Server)

Apple blocks all third-party apps, PWAs, and MCP servers from reading the iOS SMS inbox directly. Instead, **[`tory.ir/deals`](https://tory.ir/deals)** ships a **100% browser-local analyzer + Apple Shortcuts bridge**:

1. Set up an iOS **Shortcuts Automation → Message** matching `تخفیف` or `کد`.
2. URL-encode `Shortcut Input` and append it to **`https://tory.ir/deals#sms=`**.
3. Because everything after **`#`** is a **URL fragment**, browsers **never send it to nginx or server logs** — parsing happens completely locally inside Safari, the raw SMS is discarded, and only the structured promo is saved on-device.

---

## Architecture

```mermaid
flowchart LR
    SMS["Device SMS / Notifications"] --> P[":core-parser<br/>(Pure Kotlin, NO INTERNET)"]
    SMS --> AI[":core-ai<br/>(136 KB INT8 Persian ML)"]
    P --> S[":core-storage<br/>(Keystore AES-256-GCM)"]
    AI --> S
    S --> UI[":app<br/>(Material 3 RTL/LTR)"]
    S --> BG[":core-bg<br/>(Smart Alerts / Opt-in Overlay)"]
    UI --> AD[":ad-api<br/>(noop | ir-waterfall | admob)"]
```

| Module | Purpose |
|---|---|
| `:app` | Android app (`com.tory.pms`), flavors `irDirect` & `globalStore`, auto-language Material 3 UI, Evergreen updater |
| `:core-parser` | Pure Kotlin JVM normalizer, Jalali/relative date engine, body-first merchant catalog, scorer (zero network) |
| `:core-ai` | Pure Kotlin 136 KB INT8 quantized Persian SMS classifier (`ml/train_promo_ml.py` training pipeline) |
| `:core-storage` | Android Keystore AES-256-GCM envelope-encrypted SQLite store (zero raw SMS bodies stored) |
| `:core-bg` | Screen-on-only `PromoWatcherService`, cooldown/mute store, notification trigger & listener, opt-in overlay |
| `:ad-api` | Pure-JVM `AdProvider`, `AdGateController` (timeout + fallback), and `WaterfallOrder` A/B selector |
| `:ad-noop` | Default zero-SDK, zero-secret open-source adapter |
| `:ad-ir-waterfall` | Single-APK remote-weighted `Adivery ⇄ Tapsell Plus → House Ad` waterfall (`irDirect`) |
| `:ad-tapsell-plus` / `:ad-adivery` | Standalone Iran ad SDK adapters |
| `:ad-admob` | Google AdMob + UMP consent adapter (`globalStore`) |

---

## Build & Test

```bash
# Run all unit tests (pure-JVM + Android flavors)
gradle --no-daemon --max-workers=4 :core-parser:test :core-ai:test :ad-api:test :app:testIrDirectDebugUnitTest :app:testGlobalStoreDebugUnitTest

# Build both flavors (open-source zero-secret :ad-noop)
gradle --no-daemon --max-workers=4 :app:assembleIrDirectDebug :app:assembleGlobalStoreDebug

# Build single-APK Iran waterfall (requires local ad-secrets.properties or CI env vars)
gradle --no-daemon --max-workers=4 -PpmsAdProvider=ir-waterfall -PenableWaterfallSdks=true :app:assembleIrDirectDebug
```

## Project Tracking & Releases

- Roadmap & architecture decisions live in Git under [`.gsd/`](.gsd/ROADMAP.md) and [`AGENTS.md`](AGENTS.md).
- Pushing a `v*` tag triggers [`.github/workflows/release.yml`](.github/workflows/release.yml) to build a signed R8 APK, compute `SHA-256`, generate `apps.json`, and publish a GitHub Release automatically.
- Direct download & live web/iOS analyzer: **[https://tory.ir/deals](https://tory.ir/deals)**.

### Android 13+ Sideload Note ("Restricted settings")
For APKs installed from a browser, Android 13–16 locks SMS permission until allowed once:
1. **Settings → Apps → Tory Deals**
2. Tap **⋮** (top-right) → **Allow restricted settings**
3. Go to **Permissions → SMS → Allow**

---

<div align="center">
  <b>If this project helps you save money without sacrificing your privacy, consider giving it a ⭐!</b>
</div>
