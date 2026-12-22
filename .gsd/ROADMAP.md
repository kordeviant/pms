# Roadmap — PromoManagementSystem (`com.tory.pms`)

Git-tracked roadmap managed via GSD (`.gsd/`). Each phase produces verified commits.

## Phase 1 — Foundation, Core Engine & Multi-Flavor Scaffold (Completed)
- [x] Initialize Git repository and `.gsd/` + `AGENTS.md` governance docs.
- [x] Gradle multi-module setup (`:app`, `:core-parser`, `:core-storage`, `:core-bg`, `:ad-api`, `:ad-noop`, `:ad-tapsell-plus`, `:ad-adivery`, `:ad-admob`).
- [x] Pure-Kotlin `:core-parser` (digit/percent/text normalization, Iran merchant JSON, regex parser, OTP/bank filter, SHA-256 dedup, hottest scorer) + JUnit test suite.
- [x] Encrypted `:core-storage` (Android Keystore AES-256-GCM + SQLite promo store, zero raw SMS persistence).
- [x] `:core-bg` (foreground watcher, cooldown/mute manager, smart notification trigger, `NotificationListenerService`, opt-in overlay controller).
- [x] All 4 ad adapter modules (`noop`, `tapsell-plus`, `adivery`, `admob`) + `AdGateController` (2.5s timeout + frequency cap + house-ad fallback).
- [x] `:app` with `irDirect` and `globalStore` flavors, Material 3 RTL UI (hottest feed, search, merchant filter, settings/privacy screen, overlay toggle, reveal/copy + open target app).
- [x] GitHub Actions CI (`ci.yml` + `release.yml`) and `releases/apps.json` schema.
- [x] Empirical verification: parser & ad-api unit tests, debug APK builds for both flavors, compile checks for all 4 ad adapters, merged-manifest check.

## Phase 2 — Real Iran SMS Corpus & Parser Hardening (In Progress)
- [x] Collect anonymized real-world promo SMS patterns from test device (27,468 inbox rows scanned locally; zero personal/bank/OTP data committed).
- [x] Add diacritic/tatweel stripping (`اُکالا` -> `اکالا`), reversed percent (`%70`), million/short-Toman slang (`میلیون`, `م‌ت`, `تومانی`, `کف ۳م‌ت`), URL stripping before code extraction, bank-sender blocklist, and Shamsi/relative expiry dates.
- [x] Update `merchants_ir.json` with verified device package names (`com.digikala.firebolt`, `com.okala`), verified sender shortcodes, and `snappfood`, `digipay`, `technolife`, `banimode`, `divar`.
- [x] Verify end-to-end on real Android device (OnePlus Nord N10, `irDirectDebug`): 88 encrypted promos parsed from latest 500 SMS; zero crashes; AES-256-GCM ciphertext verified in `pms_encrypted.db`.
- [x] Implement lightweight offline temporal engine (`JalaliCalendar` + `ActiveWindowResolver`) resolving Jalali, Gregorian, weekday, and relative expiry dates relative to `receivedAtMs` (zero ML bloat).
- [x] Wire `expires_at` index column (`DB_VERSION = 2` non-destructive migration), expiry-aware scoring, `Active only` filter chip, and remaining-time/expired card badges.
- [x] Prefer fixed code amounts over marketing banner hype (`تا ۹۹٪ تخفیف شگفت‌انگیز`) and verify live on OnePlus (49/88 = 55% dates resolved; 47 expired filtered out cleanly).
- [x] Body-first brand extraction (`MerchantCatalog.matchMessageDetailed` + `PromoIntelligence`): handles shared aggregator shortcodes, infers unknown brands from URL domains/Persian phrases (`other` dropped `12 -> 3` live), classifies `PromoCategory`, and extracts `freeDelivery`, `maxUses`, `scopeTags`.
- [x] Zero-click automatic full + incremental delta sync (`SmsInboxBridge` + `PromoEvents` reactive feed + live progress bar); optional rescan moved to Settings.
- [x] Performance boost for first-run 27k-SMS full scan: `CryptoBox` upgraded to backward-compatible envelope encryption (`env1:` software DEK wrapped once by Android Keystore) — live speedup from **297 -> 3,030 encrypted promos in 15s (~12.6x faster!)**.
- [x] Battery-safe `PromoWatcherService` (`foregroundServiceType="specialUse"`, screen-on-only 4s polling, `BootCompletedReceiver`, localized Persian promo notification) — live-verified opening Digikala (`com.digikala.firebolt`) fires high-priority `pms_promo_alerts` notification!
- [x] Fix Persian month word-boundary bug (`ساعت ۱۲ دیجی‌کالا` != `12 دی`), add 14-day undated freshness TTL + 180-day max expiry sanity guard.
- [x] Add Active-Discount Analytics Dashboard (valid unused Toman total + company breakdown strip), `CheckBox` (`استفاده نشده`/`استفاده‌شده`), and modern coupon-style card redesign.
- [x] Redesign feed UI with Value/Expiry segmented sort bar, strict Value-only 3-dot color key, 3-up horizontal hero carousel, scannable vertical list, and Material 3 Detail BottomSheet (removed obsolete `PromoAdapter`/`item_promo`).
- [x] Build lightweight real on-device ML module (`:core-ai` + `ml/train_promo_ml.py` + `app/src/main/assets/pms_ai_model.bin`, **136.4 KB INT8**, zero native `.so` bloat): trained on 4,700 anonymized SMS + synthetic seeds (`is_promo` val `99.32%`, unseen Persian slang `expiry_intent` **`95.35%`** FP32/INT8 zero-drop, `category` **`83.72%`**).
- [x] Live-verified hybrid ML + `JalaliCalendar` on OnePlus (`2bdfcff9`): expiry coverage jumped **`55% -> 67%` (`1,231/1,824` in 15s)**, `26/26` unit tests pass, APK `6.7 MB` debug, zero crashes.
- [ ] Optional future ML upgrade: fine-tune a Persian DistilBERT/ONNX model on GPU and swap behind `OnDeviceAiModel` when a larger manually labeled corpus exists.
- [ ] Optional migration of `:core-storage` from Keystore-AES SQLite to Room + SQLCipher if needed.

## Phase 3 — Ad Gate UX, Remote Config & CI Secrets Wiring (In Progress)
- [x] Gate **in-app code reveal, copy, and original SMS dialog** behind `AdGateController` (masked `XX••••` code box, redacted code inside SMS dialog until unlocked, persistent per-code unlock so re-copying the same code doesn't re-show ads).
- [x] Add sleek countdown **House-Ad / Sponsor Dialog** (`dialog_house_ad.xml`) for `:ad-noop`, timeout, and Iran VPN no-fill fallback.
- [x] Implement `RemoteAdConfigLoader` (fetches `ad-config.json` from `tory.ir` with local cache, zero SMS data sent) and `AppUpdateChecker` (`irDirect` `apps.json` + SHA-256 verifier).
- [x] Wire real **Tapsell Plus `2.3.3`** and **Adivery `4.10.0`** adapters + single-APK **`:ad-ir-waterfall`** (`Adivery → Tapsell Plus → House Ad`) with R8/ProGuard consumer rules. Debug (`12 MB`) & R8 Release (`6.6 MB`) APKs build cleanly with `lintVitalRelease` pass; **both SDKs live-verified initializing on `Axiom_2`!**
- [x] Add **remote-weighted 50/50 A/B waterfall** (`WaterfallOrder`, persistent device bucket, `adiveryFirstPercent`, optional placement/zone overrides, opt-in anonymous HTTPS `adTelemetryUrl`, and `releases/ad-config-ir.json`).
- [x] Generate permanent `release.keystore` (stored securely outside Git at `~/.tory-secrets/pms-release.jks`), sign `irDirectRelease` (`v0.2.0`, `6.6 MB`), compute SHA-256, and stage upload bundle in `dist/releases/pms/` (`APK`, `apps.json`, `ad-config-ir.json`, `assetlinks.json`).
- [x] Upload `dist/releases/pms/` to `tory.ir/releases/pms/` (+ `assetlinks.json` to `/.well-known/assetlinks.json`) via GitOps `pms-releases` PVC (`1Gi`) + Ingress (`b5e0ee8`, verified live HTTP/2 200).
- [x] Add GitHub Secrets (`TAPSELL_*`, `ADIVERY_*`, `PMS_KEYSTORE_*`) for `release.yml` CI builds on `kordeviant/pms` (uploaded encrypted via local LibSodium script, zero plaintext in chat/Git).
- [ ] Wire static affiliate/CPS deep-link template JSON (Effilio / merchant links) without touching SMS data.

## Phase 4 — `tory.ir` Release Hub & Direct APK Beta
- [x] Host signed `irDirect` APK + SHA-256 + `apps.json` on `https://tory.ir/releases/pms/` (`pms-releases` static nginx Deployment + PVC in namespace `tory`).
- [x] Add download page on `tory.ir` (`/deals` + HomePage card + Footer link in `tory-platform` `2ccf947`, deployed as `registry.tory.ir/tory:dev-50.0.1797935664`).
- [ ] Test on real Xiaomi (MIUI/HyperOS), Samsung, and Pixel devices (Autostart, battery optimization, Play Protect UX, VPN-on ad fallback).
- [x] Implement in-app Evergreen one-click self-updater (`irDirect` only) reading `apps.json` (`minSupportedVersionCode`/force-update), downloading over HTTPS, verifying SHA-256, and launching `PackageInstaller` via `FileProvider` (`globalStore` remains clean no-op).

## Phase 5 — Global Store Launch (UAE / Oman / Multi-Country)
- [ ] Add `merchants_ae.json`, `merchants_om.json`, and localized strings (`values-ar`).
- [ ] Register legal UAE/Oman Play Console + AdMob accounts, configure `app-ads.txt` and UMP consent.
- [ ] Build `globalStore` release with `-PpmsAdProvider=admob -PenableAdmobSdk=true` and verify clean manifest + Play Console review.
