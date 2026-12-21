# PromoManagementSystem (`com.tory.pms`)

Open-source, privacy-first, **backendless** Android SMS discount & promo helper.

- **Local-only analysis:** SMS messages are parsed on-device and discarded; only encrypted promo metadata and a SHA-256 deduplication hash are stored.
- **Foreground feed:** Hottest/highest discount ranking, searchable and filterable by company (Snapp, Digikala, Okala, Tapsi, Torob, Basalam, and more).
- **Smart background alerts:** Detects when you open a matching merchant app and shows a heads-up notification by default (plus an **opt-in** floating overlay bubble toggle).
- **Multi-flavor & multi-ad architecture:**
  - `irDirect`: Full SMS inbox scan + live receiver + self-updater (`tory.ir/releases/apps.json`).
  - `globalStore`: Store-compliant (`NotificationListenerService` only — zero `READ_SMS` / `REQUEST_INSTALL_PACKAGES`).
  - Ad adapters selected at build time via `-PpmsAdProvider=noop|tapsell-plus|adivery|admob`.
- **Transparent builds:** Public repo builds cleanly with `:ad-noop` and zero secrets. Official releases inject only ad SDK credentials and release signing keys in CI/CD.

## Project Tracking
Roadmap, requirements, and agent state are managed in Git under [`.gsd/`](.gsd/ROADMAP.md) and [`AGENTS.md`](AGENTS.md).

## Modules
| Module | Purpose |
|---|---|
| `:app` | Android app (`com.tory.pms`), flavors `irDirect` & `globalStore`, Material 3 RTL UI |
| `:core-parser` | Pure Kotlin JVM SMS normalizer, merchant matcher, regex parser, scorer (no network) |
| `:core-storage` | Android Keystore AES-256-GCM encrypted promo storage (no raw SMS bodies) |
| `:core-bg` | Foreground app watcher, cooldown/mute store, notification trigger, notification listener, opt-in overlay |
| `:ad-api` | `AdProvider` contract, `AdRuntimeConfig`, and `AdGateController` (2.5s timeout + fallback) |
| `:ad-noop` | Default zero-SDK, zero-secret open-source adapter |
| `:ad-tapsell-plus` | Tapsell Plus mediation adapter (Tapsell + Adivery) |
| `:ad-adivery` | Standalone Adivery adapter |
| `:ad-admob` | Google AdMob + UMP consent + remote-config adapter (`globalStore`) |

## Build
```bash
# Run pure-JVM parser tests
gradle --no-daemon --max-workers=4 :core-parser:test

# Build both flavors (default open-source noop ads)
gradle --no-daemon --max-workers=4 :app:assembleIrDirectDebug :app:assembleGlobalStoreDebug

# Select an ad adapter module
gradle --no-daemon --max-workers=4 -PpmsAdProvider=tapsell-plus :app:assembleIrDirectDebug
gradle --no-daemon --max-workers=4 -PpmsAdProvider=adivery :app:assembleIrDirectDebug
gradle --no-daemon --max-workers=4 -PpmsAdProvider=admob :app:assembleGlobalStoreDebug
```

See [`.github/workflows/release.yml`](.github/workflows/release.yml) for CI secret injection (`AD_PROVIDER`, ad zone IDs, keystore) and SHA-256 release publishing.
