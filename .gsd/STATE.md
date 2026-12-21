# GSD State — PromoManagementSystem

- **Current Milestone:** M1 — Iran MVP & Multi-Flavor Open-Source Core
- **Active Phase:** Phase 2 — Real Iran SMS Corpus & Parser Hardening
- **Status:** ready
- **Last Updated:** 2026-12-21
- **Application ID:** `com.tory.pms`
- **Display Name:** `PromoManagementSystem`

## Completed (Phase 1 & Phase 2a — Verified)
- Pure JVM unit tests pass: `:core-parser:test` (9/9, covering diacritics, reversed `%`, Shamsi/relative expiry, million/short-Toman slang, OTP/bank rejection) and `:ad-api:test` (3/3).
- Both flavor debug APKs built cleanly with default `:ad-noop`: `irDirectDebug` & `globalStoreDebug`.
- All 3 additional ad adapters verified to compile against `:app`: `tapsell-plus`, `adivery`, `admob`.
- Merged manifest verified: `globalStore` contains zero `READ_SMS`, `RECEIVE_SMS`, or `REQUEST_INSTALL_PACKAGES` permissions; `irDirect` isolates them cleanly.
- Verified live on OnePlus Nord N10 (`BE2029`) via remote ADB tunnel: installed, launched with zero crashes, scanned latest 500 SMS -> 88 encrypted promos stored (`digikala: 21`, `snapp: 18`, `snappfood: 14`, `digipay: 12`, `other: 12`, `torob: 3`, `technolife: 3`, `basalam: 3`, `tapsi: 2`). Confirmed `payload_enc` is Base64 AES-256-GCM ciphertext.
- Verified real package names added to `merchants_ir.json`: `com.digikala.firebolt`, `com.okala`.
- Git-based AI governance established: `.gsd/`, `AGENTS.md`, `.github/workflows/ci.yml`, `.github/workflows/release.yml`, `releases/apps.json`.

## Decisions Locked
1. Single `applicationId` (`com.tory.pms`) across `irDirect` and `globalStore`.
2. Backendless SMS processing — zero raw SMS sent off-device or stored in plaintext.
3. All 4 ad adapters included as isolated modules: `:ad-noop` (open-source default), `:ad-tapsell-plus`, `:ad-adivery`, `:ad-admob`.
4. Background UX: smart Notification default + opt-in Floating Overlay (`SYSTEM_ALERT_WINDOW`) toggle.
5. No strict Iran IP gating inside the app; region handled by flavors + merchant JSON.
6. No hidden VPN / geo-spoofing ad logic.
7. Git-based AI task management uses `.gsd/` + `AGENTS.md` + GitHub Actions/Issue templates.

## Next Action
Finish Phase 2: ignore "up to 99% amazing sale" banner hype when an explicit fixed-amount promo code exists, expand inbox scan paging (beyond 500), and add `WorkManager` background polling for `ForegroundAppWatcher`.

## Blockers / External Prerequisites (For Later Phases)
- Phase 3: Tapsell Plus / Adivery direct-APK whitelisting + real CI secret values.
- Phase 4: Release signing keystore stored in GitHub Secrets + Iran-reachable hosting path on `tory.ir/releases/`.
- Phase 5: UAE/Oman legal entity + Play Console/AdMob account for `globalStore`.
