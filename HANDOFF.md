# A.I.M. Mobile Backup (`aim-mobile-backup`) — Engineering Handoff

> **Updated:** 2026-12-26T07:28:00-05:00
> **Updated by:** Antigravity (`1a024aa9-bd63-4b78-8d6b-ad43bdcbb587` from `Ad-Free SMS Backup & Restore`)
> **Priority Mission:** Execute Issue #1 — Build v1 A.I.M. Delta Sync 4-Stream Tailscale/LAN Shipper (`POST /api/v1/delta` -> `aim-calendar:8765`)
> **Operator:** Brian (`@BrianV1981`)

---

## 0. COMPLETED WORK (DO NOT REVISIT)
| Session | Work | Status |
|---------|------|--------|
| `1a024aa9` | Scaffolded `aim-mobile-backup`, installed J.O.S.H.U.A. v1.8.0 (clean non-contributor OS + `.\aim.ps1 doctor` verified), and registered `aim-mobile-backup` in A-Mail | ✅ RESOLVED |
| `1a024aa9` | Seeded clean Android Kotlin/Compose base from `Ad-Free SMS Backup & Restore @ c5eb5b1` (`applicationId = "com.aim.mobilebackup"`, MIT `LICENSE`, clean UTF-8 `.gitignore`) | ✅ RESOLVED |
| `1a024aa9` | Negotiated v1 HTTP/Tailscale Delta Sync wire contract (`port 8765`, `POST /api/v1/delta`, two-phase SHA-256 ACK, `X-AIM-Device-ID` isolation) with live `aim-calendar` agent via A-Mail (`thr_df59dce21ea7`) | ✅ RESOLVED |
| `1a024aa9` | Locked architectural decisions (dual `MANAGE_EXTERNAL_STORAGE` + SAF TalkerACR storage, dual `Authorization: Bearer` + `Aim-Connect-Webhook-Secret` headers), indexed LanceDB (`.\aim.ps1 index`), verified `.\gradlew.bat testDebugUnitTest`, published `BrianV1981/aim-mobile-backup`, and migrated parent Issue #24 -> Issue #1 | ✅ RESOLVED |

---

## 1. PROJECT IDENTITY
**A.I.M. Mobile Backup** (`https://github.com/BrianV1981/aim-mobile-backup`, package `com.aim.mobilebackup`) is an MIT-licensed, sideloaded Android 14/15 background telemetry shipper built in 100% Kotlin and Jetpack Compose. It pushes tiny, zero-deletion daily incremental diffs (`~5–30 MB/day`) across 4 handset streams (SMS, binary MMS media, Call Logs, and `TalkerACR` call recordings) directly over Home Wi-Fi / Tailscale to [`aim-calendar`](https://github.com/BrianV1981/aim-calendar) (`http://<host>:8765/api/v1/delta`).

This repository was intentionally split out of `Ad-Free SMS Backup & Restore` (GPLv3 consumer Google Play Store app) so `aim-mobile-backup` has **zero Google Play Store policy restrictions**, **zero Google Drive / Play Services OAuth bloat**, and full freedom to ship `TalkerACR` `.amr` recordings and integrate directly with `aim-calendar`.

### Your Knowledge Base
- `.\memory-wiki\index.md`
- `.\memory-wiki\pages\architecture_and_origin.md`
- `.\memory-wiki\pages\aim_calendar_wire_contract_v1.md`
- `.\memory-wiki\pages\android_storage_and_os_constraints.md`
- `.\AGENTS.md`

---

## 2. YOUR MISSION: BUILD V1 A.I.M. DELTA SYNC SHIPPER & COORDINATE WITH `aim-calendar`
Transform the seeded full-snapshot consumer codebase into a rock-solid, TDD-verified **4-Stream Incremental Delta Shipper** matching `aim-calendar`'s v1 wire contract (`memory-wiki/pages/aim_calendar_wire_contract_v1.md`).

### Execution Queue (in order)

#### 1️⃣ Coordinate `aim-calendar` Receiver (`core/ingest_receiver.py`) via A-Mail
**Problem:** `aim-mobile-backup` (`origin` on GitHub + Issue #1) is ready, while `aim-calendar` (`tmux:aim-calendar`) is waiting on an Operator-approved A-Mail dispatch to open its server-side issue and implement `core/ingest_receiver.py` on TCP `8765`.
**Fix:** Once Operator approves starting execution, dispatch `aim-calendar` via `amail send --from aim-mobile-backup --to aim-calendar --reply-to aim-mobile-backup --operator-approved --wake` confirming the locked v1 contract (`Authorization: Bearer <token>` + `Aim-Connect-Webhook-Secret` accepted).
**Key files:** `.\AGENTS.md`, `.\memory-wiki\pages\aim_calendar_wire_contract_v1.md`

#### 2️⃣ De-Bloat Legacy Consumer Google Drive / Broken Restore Code
**Problem:** The seeded code still carries Google Play Services / Drive OAuth dependencies, `DriveSyncEngine.kt`, a broken `RestoreOrchestrator.kt` (`val hash = "-"`), `ROLE_SMS` dummy manifest components, and a `BackupWorker.kt` that aborts whenever Google Drive is not signed in.
**Fix:** Inside a GitOps worktree (`.\aim.ps1 fix 1` or atomic sub-issues), strip Google Drive / Google Sign-In dependencies from `app/build.gradle.kts`, remove `DriveSyncEngine.kt` and broken consumer Restore UI/orchestrator, and remove `ROLE_SMS` dummy manifest receivers/services so the app is purely a clean read-only shipper (`READ_SMS`, `READ_CALL_LOG`, `READ_CONTACTS`, `INTERNET`, `MANAGE_EXTERNAL_STORAGE`).
**Key files:** `.\app\build.gradle.kts`, `.\app\src\main\AndroidManifest.xml`, `.\app\src\main\java\com\example\smsbackuprestore\worker\BackupWorker.kt`

#### 3️⃣ Watermark-Gated Incremental Extractors & Binary MMS Delta Archiver (Streams 1–3)
**Problem:** `SmsExtractionEngine`, `MmsExtractionEngine`, and `CallLogExtractionEngine` currently dump 100% of device history on every run, and `BackupOrchestrator` Base64-encodes MMS media inside `messages.xml` (+33% bloat).
**Fix:** Add `sinceTimestamp` watermark parameters (with `-5 minute` self-healing overlap buffer; watch `Telephony.Mms.DATE` **seconds vs. milliseconds**!) to all 3 extractors. Build `DeltaBundleBuilder` producing `delta_<device>_<YYYYMMDDTHHMMSSZ>.zip` containing `manifest.json`, `sms/sms_delta.xml` (`<smses>` with `<part ... file="media/<filename>" />`), `calls/calls_delta.xml`, and raw binary `media/<filename>` entries.
**Key files:** `.\app\src\main\java\com\example\smsbackuprestore\data\extraction\SmsExtractionEngine.kt`, `.\app\src\main\java\com\example\smsbackuprestore\data\extraction\MmsExtractionEngine.kt`, `.\app\src\main\java\com\example\smsbackuprestore\data\extraction\CallLogExtractionEngine.kt`, `.\app\src\main\java\com\example\smsbackuprestore\data\archiver\BackupOrchestrator.kt`

#### 4️⃣ Stream 4: Dual-Mode `TalkerAcrSyncEngine` with Baseline Cutoff & Batch Chunking
**Problem:** `aim-calendar`'s TalkerACR audio horizon is stuck at `2026-11-10` (46+ days behind) due to TalkerACR's cloud paywall, while the phone holds `15,000+` historical `.amr` files.
**Fix:** Build `TalkerAcrSyncEngine.kt` supporting **both** `MANAGE_EXTERNAL_STORAGE` auto-detect (`/storage/emulated/0/TalkerACR/All` fast `< 50 ms` `java.io.File` scan) as primary **and** optional SAF `DocumentsContract` custom-folder picker override. Filter against `synced_audio_manifest.json` **and** a configurable baseline cutoff date (e.g., `2026-11-09` so the 15,000 already-diarized 2023–2026 files are not re-uploaded!), capping each delta ZIP batch safely below `50–100 MB`.
**Key files:** `.\app\src\main\java\com\example\smsbackuprestore\data\extraction\` (new `TalkerAcrSyncEngine.kt`)

#### 5️⃣ Two-Phase SHA-256 `AimCalendarSyncEngine` (`GET /api/v1/health` & `POST /api/v1/delta`)
**Problem:** `AimConnectSyncEngine.kt` currently posts `multipart/form-data` to `/api/upload` and ignores response payload integrity.
**Fix:** Upgrade `AimConnectSyncEngine.kt` (or `AimCalendarSyncEngine.kt`) to compute the ZIP's lowercase 64-hex SHA-256, stream raw `application/zip` to `POST /api/v1/delta` sending **both** `Authorization: Bearer <token>` and `Aim-Connect-Webhook-Secret: <token>` alongside `X-AIM-Device-ID`, `X-AIM-Bundle-ID`, and `X-AIM-SHA256`, parse the JSON receipt, and advance watermarks + `synced_audio_manifest.json` **only** when `HTTP 200` returns matching `sha256` and `bundle_id`.
**Key files:** `.\app\src\main\java\com\example\smsbackuprestore\data\sync\AimConnectSyncEngine.kt`

#### 6️⃣ Standalone `WorkManager` Scheduler & Sovereign Telemetry Compose UI
**Problem:** `SettingsScreen.kt` gates scheduled backups on Google Drive sign-in, and `DashboardScreen.kt` is designed around manual full-snapshot Backup/Restore.
**Fix:** Redesign `DashboardScreen.kt` and `SettingsScreen.kt` for A.I.M. Delta Sync: Server URL (`http://<tailscale-ip>:8765`), Token, **Device ID slug** (required, e.g., `dev-phone`), TalkerACR storage access grant + optional SAF custom folder + baseline date cutoff, `"Test Receiver Health"` (`GET /api/v1/health`), `"Sync Delta Now"`, live per-stream watermark/horizon cards, and standalone `WorkManager` periodic sync (every 15m–6h on Wi-Fi/Tailscale + battery-not-low).
**Key files:** `.\app\src\main\java\com\example\smsbackuprestore\ui\screens\DashboardScreen.kt`, `.\app\src\main\java\com\example\smsbackuprestore\ui\screens\SettingsScreen.kt`, `.\app\src\main\java\com\example\smsbackuprestore\ui\viewmodel\BackupViewModel.kt`

---

## 3. DETAILED ANALYSIS / BREAKDOWN

### Live `aim-calendar` Counterpart Status (from A-Mail `thr_df59dce21ea7`)
- `aim-calendar` (`tmux:aim-calendar`, `~/aim-calendar`, `main @ 6378e1b`, `51/51` pytest green) is **online** in WSL2.
- Current production horizons in `aim-calendar`:
  - Call Logs: `2026-12-25` (`calls-20261225054502.xml`)
  - SMS/MMS: `2026-12-02` (`sms-20261202045641.xml` — 24 days behind)
  - TalkerACR Audio: `2026-11-10` (`15,060` `.amr` on disk, `11,622/11,622` Golden calls diarized + LanceDB vectorized — 46 days behind)
- `core/ingest_receiver.py` on port `8765` is planned in `aim-calendar/HANDOFF.md` (§2/§7) and `aim-calendar` is standing by to open its GitHub issue and implement `core/ingest_receiver.py` to the exact v1 contract in `memory-wiki/pages/aim_calendar_wire_contract_v1.md` as soon as the Operator gives the greenlight.

### Why `Telephony.Mms.DATE` Needs Special Care
- `Telephony.Sms.DATE` and `CallLog.Calls.DATE` store **milliseconds** (`13 digits`).
- `Telephony.Mms.DATE` stores **seconds** (`10 digits`) in SQLite, even though `MmsExtractionEngine.kt:55` multiplies `< 10_000_000_000L` values by `1000L` after reading the cursor.
- Therefore, SQLite `selection = "${Telephony.Mms.DATE} > ?"` MUST compare in **seconds** (or handle dual-scale explicitly: `(date < 10000000000 AND date > ?) OR (date >= 10000000000 AND date > ?)` — dual-scale SQLite predicate is immune to vendor quirks!).

---

## 4. IMPLEMENTATION STRATEGY
1. **Align with Operator on Turn 1** (remember the **YOLO Restraint Mandate** if Operator opens with a question!). Confirm whether to immediately dispatch `aim-calendar` in parallel (`core/ingest_receiver.py`) and start **Issue #1** (`.\aim.ps1 fix 1`).
2. **Strict GitOps Worktrees (`.\aim.ps1 fix <id>` -> `..\..\aim.ps1 promote`):**
   - Never edit Kotlin/Gradle files on `main`.
   - Break the implementation into clean, atomic issues/worktrees (e.g., Issue 1: De-bloat Drive/Restore & clean permissions; Issue 2: Watermark extractors + binary MMS Delta ZIP builder + unit tests; Issue 3: `TalkerAcrSyncEngine` + baseline cutoff/chunking + unit tests; Issue 4: Two-phase SHA-256 `AimCalendarSyncEngine` + `WorkManager` + Compose UI).
3. **TDD First (`.\gradlew.bat testDebugUnitTest`):**
   - Extract pure-JVM testable classes for `WatermarkStore`, `DeltaManifestBuilder`, `XmlDeltaSerializer`, `TalkerAcrDiffPlanner`, and `AimCalendarSyncEngine` (tested against `okhttp3.mockwebserver.MockWebServer` verifying `200` valid SHA-256 advances watermark, while `200` mismatched SHA-256 or `500` leaves watermark untouched!).

---

## 5. THE CRITICAL TRAPS & WARNINGS
> **⚠️ EPISTEMIC / OPERATIONAL WARNINGS**
> 1. **PRODUCTION ISOLATION (`X-AIM-Device-ID`) IS SACRED:** `aim-calendar` holds live production Daily Notes (`2,093+` notes, `154,612+` LanceDB rows). **NEVER** allow default or unconfigured dev builds to push under a production device ID. Require explicit user entry of `Device ID` (e.g., `dev-phone`) before enabling sync!
> 2. **NEVER EDIT KOTLIN WITH POWERSHELL DOUBLE-QUOTED STRINGS (`"@ ... "@`):** PowerShell evaluates `${variable}` inside `"@ ... "@` as empty strings, silently corrupting Kotlin string templates (this exact mistake broke `RestoreOrchestrator.kt` and `DashboardScreen.kt` in the parent repo). Always use `edit_file` / `write_file`.
> 3. **15,000+ HISTORICAL `.amr` FLOOD HAZARD:** If `TalkerAcrSyncEngine` runs against a phone with 3 years of `TalkerACR/All/*.amr` without a baseline date cutoff (e.g., `2026-11-09`) or batch size limit, it will attempt to zip gigabytes of already-diarized audio on first run. Always enforce **both** a configurable `Audio Baseline Cutoff Date` and a per-bundle byte/count cap (`<= 50 MB` per ZIP).
> 4. **CROSS-OS A-MAIL (`OMIT --wake` ON REPLIES TO WINDOWS SIDECAR):** When messaging `aim-calendar` (WSL2 `driver=tmux`), pass `--wake` + `--operator-approved`. Remind `aim-calendar` in your body to **omit `--wake`** when replying to `aim-mobile-backup` (`driver=agy-desktop-sidecar` on Windows 11).
> 5. **GRADLE `ANDROID_HOME` IN WORKTREES:** Root `local.properties` is gitignored, so freshly spawned `workspace/issue-*` worktrees won't inherit `local.properties`. Always prefix Gradle invocations in worktrees with `$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat testDebugUnitTest`.
> 6. **NO BARE `python3` ON WINDOWS & NO POLLING TIMERS:** Use `.\aim.ps1` (or `.\joshua_os\venv\Scripts\python.exe`), never bare `python3` (`rc=9009` Store stub). Do not set recurring background polling timers; use `amail wait` or native async task completion.

---

## 6. KEY PATHS
- **Project Root:** `.`
- **Constitution & Rules:** `.\AGENTS.md`
- **J.O.S.H.U.A. CLI Launcher (Windows):** `.\aim.ps1`
- **Memory Wiki Index:** `.\memory-wiki\index.md`
- **Wire Contract v1 Spec:** `.\memory-wiki\pages\aim_calendar_wire_contract_v1.md`
- **Gradle App Config:** `.\app\build.gradle.kts`
- **Android Manifest:** `.\app\src\main\AndroidManifest.xml`
- **Extraction Engines:** `.\app\src\main\java\com\example\smsbackuprestore\data\extraction\`
- **Archiver / Orchestrator:** `.\app\src\main\java\com\example\smsbackuprestore\data\archiver\BackupOrchestrator.kt`
- **HTTP Sync Engine:** `.\app\src\main\java\com\example\smsbackuprestore\data\sync\AimConnectSyncEngine.kt`
- **Background Worker:** `.\app\src\main\java\com\example\smsbackuprestore\worker\BackupWorker.kt`
- **Compose Screens:** `.\app\src\main\java\com\example\smsbackuprestore\ui\screens\`

---

## 7. THE FULL PICTURE / WHAT COMES AFTER
1. **End-to-End LAN/Tailscale Verification (`dev-phone` -> `aim-calendar:8765`):** Verify `< 50 MB` daily delta pushes land in `conversations/delta_inbox/dev-phone/` with verified SHA-256 receipts and survive app swipe-kill + Samsung reboot.
2. **Production Cutover (`prod-primary`):** Catch up the `2026-12-02` SMS/MMS gap and `2026-11-10` TalkerACR audio gap cleanly over Wi-Fi/Tailscale, retiring Google Drive monolithic XML exports (`CAL-012`).
3. **Phase 2 UX Bonus (`"Ask A.I.M."` Tab):** Add a read-only Compose search tab querying `aim-calendar`'s `talker_cartridge.lance` hybrid RAG endpoint over Tailscale for instant mobile lookup of past customer quotes, MMS photos, and call transcripts.
4. **Parent Repo Cleanup (`Ad-Free SMS Backup & Restore`):** Close/migrate Issue #24 in `BrianV1981/Ad-Free-SMS-Backup-Restore` pointing to `aim-mobile-backup` so the parent repo remains a pure GPLv3 Play Store app.

---

## 8. OPERATOR PREFERENCES
- **Direct, concise, zero fluff.** Lead with actions/findings; end every response in `aim-mobile-backup` with the `🔊` Spoken Summary block mandated in `AGENTS.md` §1.
- **YOLO Restraint Mandate:** When Brian asks a question or discusses architecture, answer and **STOP**—never modify files or dispatch peers unprompted.
- **Strict GitOps + Empirical TDD:** Every code/config change goes through a GitHub/local issue + `workspace/` worktree (`.\aim.ps1 fix` -> `.\gradlew.bat testDebugUnitTest` -> `..\..\aim.ps1 promote`) with surgical `git add <file>` staging (`memory-wiki/` and `HANDOFF.md` commit directly to `main`).
- **Custom Header & Explicit UX Explanations:** Brian likes clear in-app Settings explanations for self-hosted A.I.M. endpoints and clean, scoped secret authentication.

---

## 9. IMMEDIATE NEXT STEPS
1. Run `.\aim.ps1 doctor` and read `HANDOFF.md` + `memory-wiki/pages/aim_calendar_wire_contract_v1.md`.
2. Verify A-Mail registration (`amail agents --check`; already registered as `aim-mobile-backup` using `agy-desktop-sidecar`).
3. Check GitHub Issue #1 (`gh issue view 1`) and await Operator Brian's go-ahead to:
   - Dispatch `aim-calendar` via A-Mail (`--operator-approved --wake`) to open its ticket and build `core/ingest_receiver.py` (`port 8765`), and
   - Spawn `.\aim.ps1 fix 1` to de-bloat Google Drive/Restore and implement the v1 4-stream Delta Sync engine with TDD unit tests.
