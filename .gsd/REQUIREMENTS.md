# Requirements — PromoManagementSystem

## Functional
- **REQ-F01:** Parse Persian and English promo SMS locally into structured fields (`merchantId`, `code`, `discountType`, `discountValue`, `currency`, `maxCap`, `minOrder`, `rawExpiryText`, `dedupHash`, `receivedAt`).
- **REQ-F02:** Normalize Persian/Arabic digits (`۰-۹`, `٠-٩`) and Arabic letters (`ي`, `ك`).
- **REQ-F03:** Reject non-promo SMS (OTPs, bank transactions, verification codes).
- **REQ-F04:** Load country merchant dictionaries from JSON assets (`merchants_ir.json`, `merchants_global.json`) — Snapp, Digikala, Okala, Tapsi, Torob, Basalam included for Iran.
- **REQ-F05:** Foreground UI showing hottest/highest ranked discounts, searchable and filterable by company/merchant, plus Persian RTL strings (`values-fa`).
- **REQ-F06:** Background merchant-app detector (`UsageStatsManager`) with cooldown & mute list triggering a high-priority heads-up **Notification** by default.
- **REQ-F07:** Opt-in **Floating Overlay** bubble (`SYSTEM_ALERT_WINDOW`) disabled by default, user-togglable in settings.
- **REQ-F08:** Store-safe SMS ingestion via `NotificationListenerService` (`globalStore` and optional on `irDirect`).
- **REQ-F09:** Full inbox scan + live `RECEIVE_SMS` receiver isolated strictly to `irDirect` flavor.
- **REQ-F10:** "Copy & Open App" action routes through `AdGateController` (frequency cap, 2.5s timeout, house-ad fallback, never locks user's code).
- **REQ-F11:** Static self-update manifest (`releases/apps.json`) with SHA-256 verification and PackageInstaller flow for `irDirect`.

## Architecture & Multi-Provider Monetization
- **REQ-A01:** Unified `applicationId = "com.tory.pms"` across flavors.
- **REQ-A02:** Shared `:ad-api` module with swappable adapters: `:ad-noop`, `:ad-tapsell-plus`, `:ad-adivery`, `:ad-admob`.
- **REQ-A03:** Active adapter selectable at build time via `-PpmsAdProvider=<provider>` with CI-injected secrets (zero secrets committed in git).
- **REQ-A04:** Remote JSON ad config schema supporting dynamic `showAds`, `timeoutMs`, and ad unit IDs without APK rebuilds.

## Security & Compliance
- **REQ-S01:** `:core-parser` is pure Kotlin JVM (no Android, no `INTERNET`).
- **REQ-S02:** Parsed coupons stored encrypted at rest via Android Keystore AES-256-GCM; raw SMS bodies discarded.
- **REQ-S03:** `globalStore` merged manifest contains **zero** `READ_SMS`, `RECEIVE_SMS`, or `REQUEST_INSTALL_PACKAGES` permissions (enforced in CI).
- **REQ-S04:** No hidden VPN tunneling, geo-spoofing, or invalid-traffic mechanisms.
