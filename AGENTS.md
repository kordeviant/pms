# AGENTS.md — PromoManagementSystem (`com.tory.pms`)

Instructions for all AI coding agents (Antigravity, Claude Code, Codex, etc.) working in this repository.

## 1. Source of Truth & Task Tracking
All project plans, milestones, requirements, and task state live in Git under `.gsd/`:
- `.gsd/PROJECT.md` — Product vision, architecture constraints, and hard boundaries.
- `.gsd/REQUIREMENTS.md` — Functional, security, and distribution requirements with IDs.
- `.gsd/ROADMAP.md` — Phased roadmap and acceptance criteria.
- `.gsd/STATE.md` — Current milestone, completed work, next action, and blockers.

Before starting any task:
1. Read `.gsd/STATE.md` and `.gsd/ROADMAP.md`.
2. Execute the next unblocked phase item with atomic Git commits.
3. Verify empirically (`./gradlew :core-parser:test`, flavor builds, merged-manifest check).
4. Update `.gsd/STATE.md` and `.gsd/ROADMAP.md` before finishing.

## 2. Architecture Boundaries (Do Not Violate)
- **Single applicationId:** `com.tory.pms` across flavors (`irDirect`, `globalStore`).
- **Backendless SMS privacy:** Raw SMS text is **never** sent off-device and **never** persisted unencrypted. `:core-parser` must stay pure Kotlin JVM with **zero** `INTERNET` or Android dependencies.
- **Manifest separation:**
  - `irDirect` may declare `READ_SMS`, `RECEIVE_SMS`, `REQUEST_INSTALL_PACKAGES`, and opt-in `SYSTEM_ALERT_WINDOW`.
  - `globalStore` **must never** declare `READ_SMS`, `RECEIVE_SMS`, or `REQUEST_INSTALL_PACKAGES` in its merged manifest (Google Play policy compliance). Use `NotificationListenerService` only.
- **Ad isolation:** All ad logic goes through `:ad-api` (`AdProvider` + `AdGateController`).
  - Default open-source build uses `:ad-noop` with zero secrets.
  - Real ad IDs and signing keystores are injected strictly via CI/CD secrets or untracked local Gradle properties (`-PpmsAdProvider=...`).
  - Never block a user's own SMS discount code behind a failed/no-fill ad (always enforce timeout fallback).
  - Never add hidden VPN tunneling, geo-spoofing, or background auto-triggered ads.

## 3. Build & Verification Commands
Use worker bounds on multi-core hosts:
```bash
# Pure JVM parser unit tests
gradle --no-daemon --max-workers=4 :core-parser:test

# Build both flavors (open-source noop ad adapter)
gradle --no-daemon --max-workers=4 :app:assembleIrDirectDebug :app:assembleGlobalStoreDebug

# Build with a specific ad adapter module compiled in
gradle --no-daemon --max-workers=4 -PpmsAdProvider=tapsell-plus :app:assembleIrDirectDebug
gradle --no-daemon --max-workers=4 -PpmsAdProvider=adivery :app:assembleIrDirectDebug
gradle --no-daemon --max-workers=4 -PpmsAdProvider=admob :app:assembleGlobalStoreDebug

# Optional: compile real external SDK wrappers in private CI
# -PenableTapsellSdk=true -PenableAdiverySdk=true -PenableAdmobSdk=true
```
(Replace `gradle` with `./gradlew` once wrapper JAR is present or run via local Gradle 8.12+.)
