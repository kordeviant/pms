# PromoManagementSystem (`com.tory.pms`)

## Vision
Open-source, privacy-first, **backendless** Android SMS discount & promo helper built by Tory.
It analyzes promotional SMS messages locally on-device, ranks the hottest/highest discounts in the foreground, proactively alerts users via smart notification (default) or opt-in floating bubble when they open matching merchant apps (e.g., Snapp, Digikala, Okala), and monetizes transparently through swappable ad adapters injected at CI/CD release build time.

## Distribution Model
- **Single app identity:** `PromoManagementSystem` (`com.tory.pms`).
- **One global codebase, two channel flavors:**
  - `irDirect`: Direct APK distributed via `tory.ir` (no app store restriction) — full `READ_SMS` + `RECEIVE_SMS` history/live scan, `UsageStatsManager` app watcher, opt-in overlay bubble, `Tapsell Plus` / `Adivery` ad adapters, static `apps.json` self-updater with SHA-256 verification.
  - `globalStore`: Store-compliant flavor (Google Play — UAE/Oman/Global) — `NotificationListenerService` only (zero `READ_SMS`, zero `REQUEST_INSTALL_PACKAGES`), `AdMob` + UMP consent + remote config pattern.
- **No hard IP gating inside the app:** Region differences are handled cleanly by flavor + merchant JSON rules (`merchants_ir.json`, `merchants_global.json`). On `tory.ir`, offer language/manual selection so Iranian users on VPNs can still access the direct APK.

## Trust & Security Principles
1. **Zero backend for SMS:** Raw SMS text never leaves the phone and is discarded immediately after local parsing (only a SHA-256 dedup hash is saved).
2. **Encrypted local storage:** Parsed promo fields are encrypted at rest using Android Keystore AES-256-GCM (`:core-storage`).
3. **Open-source core:** Public repo uses `:ad-noop` and zero secrets. Official releases inject only ad provider IDs and signing keys in CI/CD.
4. **Honest monetization:** Never lock a user's own discount code behind an unavailable ad (2.5s timeout -> house-ad/passthrough). No hidden VPN tunneling, no geo-spoofing, no background surprise ads.
