# GSD State — PromoManagementSystem

- **Current Milestone:** M1 — Iran MVP & Multi-Flavor Open-Source Core
- **Active Phase:** Phase 3 — Ad Gate UX, Remote Config & CI Secrets Wiring
- **Status:** in_progress
- **Last Updated:** 2026-12-22
- **Application ID:** `com.tory.pms`
- **Display Name:** `PromoManagementSystem`

## Completed (Phase 1 & Phase 2a/2b — Verified)
- Pure JVM unit tests pass: `:core-parser:test` (16/16: `ActiveWindowResolverTest` 6/6 + `DiscountParserTest` 10/10) and `:ad-api:test` (3/3).
- Lightweight offline temporal engine added (`JalaliCalendar` + `ActiveWindowResolver`): exact Jalali↔Gregorian leap-year math, Persian month names, Shamsi year wrap, weekdays, `today`/`tonight`/`tomorrow`, relative days/hours, and `ساعت HH:MM` override (~5 KB pure Kotlin, zero ML bloat).
- `EncryptedPromoStore` upgraded to `DB_VERSION = 2` with non-destructive `expires_at` index column; `MainActivity` adds default-ON `Active only` filter chip and live remaining-time / `Expired` badges.
- Fixed Digikala `تا ۹۹٪ تخفیف شگفت‌انگیز` hype override when a fixed code amount is present.
- Live-verified on OnePlus Nord N10 (`BE2029`) via remote ADB tunnel: 88 promos parsed from latest 500 SMS -> **49/88 (55%) resolved exact expiry timestamps**, **47 expired automatically hidden**, **2 verified active (dated)** surfaced, zero crashes, `globalStore` manifest clean.
- Fixed misleading `Used` button copy -> `Mark used` / `استفاده کردم` (and `Undo` / `بازگردانی` when marked, plus `✓ Used` badge); confirmed all 88 DB rows had `used = 0`.
- Added `LanguageManager` smart auto-detection (`auto` default: system preferred locales -> enabled Persian keyboard IME -> `Asia/Tehran` timezone) + manual `Auto / فارسی / English` selector in Settings. Live-verified auto-switching to Persian RTL on the `en-US` OnePlus device with zero crashes.
- Added body-first brand intelligence (`MerchantCatalog.matchMessageDetailed` + `PromoIntelligence`): message body overrides shared aggregator shortcodes, unknown brands inferred from URL domains or Persian phrases (`other` dropped from **12 -> 3** on live OnePlus scan!), promotion category classification (`RIDE`/`FOOD`/`SUPERMARKET`/`SHOPPING`/`TRAVEL`/`ENTERTAINMENT`/`TELECOM`/`FINTECH`), `freeDelivery`, `maxUses`, and `scopeTags`. Unit tests: **22/22 pass**.
- Replaced manual Scan button with **zero-click automatic full + incremental delta sync** (`SmsInboxBridge` + `PromoEvents` StateFlow): streams live batches (`500/batch`) with progress bar on first launch, syncs only `date > lastInboxScanAtMs` on subsequent opens, reacts instantly to `LiveSmsReceiver` / `PromoNotificationListener`, and keeps optional `Re-analyze all SMS` in Settings. Verified live on OnePlus 27,468-SMS inbox: **297 promos in 18s (177 dated = 60%, 173 expired auto-hidden, only 7 `other` = 2.3%)**, zero crashes.
- Added **on-demand original SMS viewer dialog** on promo card tap (`SmsInboxBridge.lookupOriginalMessage`): reads original SMS directly from device inbox (`irDirect`) with Jalali/Gregorian timestamp, sender, code, and `Copy & Open` button — **zero raw SMS text persisted in `pms_encrypted.db`**. Live-verified tapping `تکنولایف` card on OnePlus (`message_chars=162, found_original_sms=True`).
- Upgraded `CryptoBox` to backward-compatible **envelope encryption** (`env1:` AES-256-GCM DEK wrapped once by Android Keystore). Live OnePlus benchmark: **297 promos/18s -> 3,030 promos/15s (~12.6x faster!)**.
- Added battery-safe **`PromoWatcherService` + `BootCompletedReceiver`** (screen-on-only 4s polling, pauses on `SCREEN_OFF`, localized Persian high-priority promo notification). Live-verified on OnePlus: opening Digikala (`com.digikala.firebolt`) automatically fired `channel=pms_promo_alerts` (`importance=4`) with zero crashes.
- Fixed Persian month word-boundary bug (`راس ساعت ۱۲ دیجی‌کالا` previously parsed as `12 دی`), added `14-day` freshness TTL on undated SMS (dropped fake **977 codes / 837M Toman** -> realistic active count!), added **180-day** sanity guard on resolved expiry timestamps, added **`weurl`** shortener filter.
- Added **real on-device ML module (`:core-ai` + `ml/`)** — **136.4 KB INT8 quantized** hashed-ngram multinomial models (`is_promo`, `expiry_intent`, `category`) trained on 4,700 redacted SMS + synthetic seeds (`val_promo=99.32%`, `unseen_expiry=95.35%` INT8=FP32, `unseen_category=83.72%`). Pure-Kotlin runtime (`FeatureHasher` + `PromoAiEngine`), zero native `.so` bloat, Python↔Kotlin bit-parity verified (`26/26` tests pass). Live OnePlus expiry coverage jumped **`55% -> 67%` (1,231/1,824 in 15s)**, `active_now=3`, APK `6.7 MB`.
- Added **full Light/Dark theme parity** (`values-night/colors.xml`, `values-night/themes.xml`, chip color selectors, explicit crisp white `btnUseCode` text), fixed **`تا ۱/۵ میلیون` -> `5 فروردین` (`94d`)** slash-decimal bug, expanded `maxCapRegex` (`تخفیف تا`, `حداکثر`, slash decimals like `1/5 میلیون`), and included capped `%` `maxCap` values in dashboard totals. Live-verified on dark-mode OnePlus: **`۱۰۰٬۰۰۰ تومان` (`۲ کد فعال`)**, Digikala shows **`سقف 100,000 ت • حداقل خرید 700,000 ت`**, **`28/28` unit tests pass**, zero crashes.
- Redesigned header with custom coupon/tag vector logo (`ic_pms_tag`, `ic_pms_launcher`), localized brand title **`توری تخفیف` / `Tory Deals`**, and circular settings icon button (`ic_settings`).
- Implemented **Phase 3 ad-gated code reveal & copy** (masked `XX••••` codes, redacted code inside SMS viewer dialog until unlocked, persistent per-code unlock, countdown **House-Ad Sponsor Dialog**), `RemoteAdConfigLoader` (read-only JSON config), and `AppUpdateChecker` (`irDirect` `apps.json` + SHA-256 verifier). Live-verified on OnePlus: tapping masked `codeBox` opens `تبلیغ حامی` -> countdown enables `نمایش کد`, `globalStore` manifest clean, zero crashes.
- Wired **real Tapsell Plus `2.3.3` & Adivery `4.10.0` SDK adapters** behind `enableTapsellSdk` / `enableAdiverySdk` (`src/sdkEnabled` vs zero-secret `src/sdkDisabled`), reading gitignored `ad-secrets.properties` or CI env vars. Separated load timeout from full-screen video playback in `AdGateController`. Both real SDK builds succeed; Adivery `4.10.0` live-verified on `Axiom_2` (Android 16, `7.7 MB` APK, clean manifest).
- Built single-APK **`:ad-ir-waterfall`** (`Adivery 4.10.0 → Tapsell Plus 2.3.3 → House Ad`) with R8/ProGuard keep rules and CI release support. Verified **R8 Release build (`6.6 MB`, `lintVitalRelease` pass)**, `globalStore` manifest clean, and **both SDKs initializing live on `Axiom_2`** (`Adivery configured` + `TapsellPlus initialized network=TAPSELLPLUS`, zero crashes).
- Redesigned consumer UI around **Value vs Expiry segmented sort bar (`بیشترین ارزش` | `نزدیک‌ترین انقضا`)**, **strict Value-only 3-dot color key** (`۵۰۰هـ+` / `۱۵۰هـ+` / `۵۰هـ+`, independent of expiry countdown), **spacious 3-up horizontal hero carousel** (`PromoTileAdapter`), **scannable vertical all-deals list** (`PromoRowAdapter`), and **Material 3 Detail BottomSheet** (`bottom_sheet_promo_detail.xml` with ad-gated masked code box, `CheckBox`, redacted original SMS lookup, and CTA). Removed dead `PromoAdapter.kt` and `item_promo.xml`. Verified unit tests (`:core-parser:test`, `:core-ai:test`, `:ad-api:test`), `irDirectDebug` waterfall build, `globalStoreDebug` clean manifest, and live install + both-SDK init on `Axiom_2` with zero crashes. (Live `uiautomator` visual verification pending user unlocking `Axiom_2` lockscreen.)
- Added **remote-weighted 50/50 A/B waterfall** (`WaterfallOrder`, persistent `adBucket` 0..99 in `AppPreferences`, `adiveryFirstPercent`, optional remote placement/zone overrides, and opt-in HTTPS-only anonymous aggregate `adTelemetryUrl` in `RemoteAdConfigLoader` + `IranWaterfallAdProvider` + `releases/ad-config-ir.json`).
- Added **`irDirect` Evergreen one-click self-updater** (`AppUpdateChecker.parseManifest` with `minSupportedVersionCode`/`forceUpdate`, HTTPS-only atomic `downloadApk`, strict `SHA-256` gate, `irDirect`-only `FileProvider` + `AppUpdateBridge`, clean no-op on `globalStore`, and Material 3 update banner/force-dialog in `MainActivity`). Unit tests: **38/38 passed** (`core-parser` 24, `core-ai` 2, `ad-api` 6, `app/irDirect` 3, `app/globalStore` 3). `globalStore` manifest verified free of `READ_SMS`/`RECEIVE_SMS`/`REQUEST_INSTALL_PACKAGES`/`FileProvider`.
- Added **Active-Discount Analytics Dashboard** hero card (total valid unused Toman + count + interactive company breakdown strip), replaced button with clear **`CheckBox` (`استفاده نشده` / `استفاده‌شده`)**, and redesigned promo cards (`brand avatar circle`, semantic discount pills, dashed coupon-code container, clean spacing).

## Decisions Locked
1. Single `applicationId` (`com.tory.pms`) across `irDirect` and `globalStore`.
2. Backendless SMS processing — zero raw SMS sent off-device or stored in plaintext.
3. All 4 ad adapters included as isolated modules: `:ad-noop` (open-source default), `:ad-tapsell-plus`, `:ad-adivery`, `:ad-admob`.
4. Background UX: smart Notification default + opt-in Floating Overlay (`SYSTEM_ALERT_WINDOW`) toggle.
5. No strict Iran IP gating inside the app; region handled by flavors + merchant JSON.
6. No hidden VPN / geo-spoofing ad logic.
7. Git-based AI task management uses `.gsd/` + `AGENTS.md` + GitHub Actions/Issue templates.

## Next Action
Move to Phase 3 (real Tapsell Plus + Adivery SDK integration & CI secrets, remote `ad-config.json` + Effilio affiliate JSON) OR continue polishing Phase 2 (expand remaining unknown-date patterns + UI polish for inferred brands / `tory.ir` download page).

## Blockers / External Prerequisites (For Later Phases)
- Phase 3: Tapsell Plus / Adivery direct-APK whitelisting + real CI secret values.
- Phase 4: Release signing keystore stored in GitHub Secrets + Iran-reachable hosting path on `tory.ir/releases/`.
- Phase 5: UAE/Oman legal entity + Play Console/AdMob account for `globalStore`.
