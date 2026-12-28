# A.I.M. Mobile Backup (`aim-mobile-backup`) — Engineering Handoff

> **Updated:** 2026-12-28T13:59:00-05:00
> **Updated by:** Antigravity (`0b42fcf7-b3a2-4b3c-8d04-85066e54c83c`)
> **Priority Mission:** Execute Issue #9 (`v0.6.0`: Sovereign Restore Engine to officially supersede `Ad-Free-SMS-Backup-Restore#25`) + Optional `v0.5.8` rollout to `prod-primary` & `aim-calendar` `.m4a` diarization coordination
> **Operator:** Brian (`@BrianV1981`)

---

## 0. COMPLETED WORK (DO NOT REVISIT)
| Session | Work | Status |
|---------|------|--------|
| `1a024aa9` | Scaffolded `aim-mobile-backup`, installed J.O.S.H.U.A. v1.8.0 (clean non-contributor OS + `.\aim.ps1 doctor` verified), and registered `aim-mobile-backup` in A-Mail | ✅ RESOLVED |
| `1a024aa9` | Seeded clean Android Kotlin/Compose base from `Ad-Free SMS Backup & Restore @ c5eb5b1` (`applicationId = "com.aim.mobilebackup"`, MIT `LICENSE`, clean UTF-8 `.gitignore`) | ✅ RESOLVED |
| `1a024aa9` | Negotiated v1 HTTP/Tailscale Delta Sync wire contract (`port 8765`, `POST /api/v1/delta`, two-phase SHA-256 ACK, `X-AIM-Device-ID` isolation) with live `aim-calendar` agent via A-Mail (`thr_df59dce21ea7`) | ✅ RESOLVED |
| `1a024aa9` | Locked architectural decisions (dual `MANAGE_EXTERNAL_STORAGE` + SAF TalkerACR storage, dual `Authorization: Bearer` + `Aim-Connect-Webhook-Secret` headers), indexed LanceDB (`.\aim.ps1 index`), verified `.\gradlew.bat testDebugUnitTest`, published `BrianV1981/aim-mobile-backup`, and migrated parent Issue #24 -> Issue #1 | ✅ RESOLVED |
| `566f27cc` | Dispatched `aim-calendar` via A-Mail (`20261226T124211210569Z_be0aa041`, delivered via WSL2 `amail pulse`); `aim-calendar` promoted Issues #25–#28 (`f6c2a54`, `65/65` pytest green) and brought `aim-receiver.service` live on `0.0.0.0:8765` | ✅ RESOLVED |
| `566f27cc` | Completed & promoted Issue #1 (`6ec590c`, `v0.1.0`): stripped Play Services/Drive & Restore bloat, built 4-stream watermark extractors (dual-scale MMS), streaming binary `DeltaBundleBuilder`, dual-mode `TalkerAcrSyncEngine`, two-phase SHA-256 `AimCalendarSyncEngine`, standalone `WorkManager`, and TDD + `MockWebServer` unit test suite | ✅ RESOLVED |
| `566f27cc` | Field-hardened `v0.1.0 → v0.1.4` on live Samsung Galaxy S23 (`dev-phone`, `7a87bb8`, `e8d65b2`, `9d6a4a6`, `19c39ff`, `ca8baab`): versioned APK output, `DiagnosticLog` + crash capture, `androidx.fragment:fragment-ktx:1.8.6` 32-bit `requestCode` fix, `80 MB` MMS media chunking + `Messages Cutoff Date`, and 0-byte idle short-circuit (`23/23` tests green) | ✅ RESOLVED |
| `566f27cc` | Shipped `v0.2.0 → v0.2.1` (`f082425`, `ce63f78`, 0 warnings): ported `aim-connect` V4 Emerald Matrix 4-theme design system (`Emerald`/`OLED`/`Light`/`Navy`, offline Inter + JetBrains Mono, 40dp grid + aurora, 2×2 stream grid, 4-tab Settings, sticky Sync bar) + dual Restricted RCS unlock (Option A temp `ROLE_SMS` + Option B ADB) | ✅ RESOLVED |
| `566f27cc` | Empirically verified end-to-end on Brian's S23 (`dev-phone`) over Home Wi-Fi (`192.168.4.20:8765` after Hyper-V firewall rule): 25 verified delta bundles (`1.3 GB` chunked, `has_base64=False`, 0-byte idle proven, zero leftover handset temp ZIPs, `prod-primary` untouched), paired Wireless ADB (`Wireless-ADB`), unlocked `READ_RESTRICTED_MESSAGES: allow` capturing 17 encrypted 1-on-1 RCS texts from `2026-12-26`, and opened Roadmap Issues #2, #3, #4 | ✅ RESOLVED |
| `0b42fcf7` | Completed entire phased roadmap (`v0.3.0 → v0.5.0`, Issues #2 `58897dc`, #5 `ed0e0a8`, #3 `46b678e`, #4 `6e328f6` closed): atomic 200-entry `SyncHistoryStore` + screen, `docs/USER_GUIDE.md` + offline guide + `ⓘ` bubbles, failure alerts & Samsung battery check, custom schedule (`>=15m` + `HH:mm`) + OS `ContentUriTrigger` instant call/text sync, pluggable `SyncDestination` (LAN→Remote failover, `CF-Access`, WebDAV, S3 SigV4), Play-Services-free OAuth 2.0 PKCE (Google Drive, Dropbox, OneDrive), and streaming `AIMENC1` AES-256-GCM encryption | ✅ RESOLVED |
| `0b42fcf7` | Field-hardened `v0.5.1 → v0.5.3` (Issues #6 `871edd1`, #7 `7dbac25`, #8 `3bdac72`), provisioned primary production S23 (`prod-primary` — reclaimed `36.80 GB` by uninstalling legacy SyncTech app, now actively shipping live production deltas to `delta_inbox/prod-primary/`), codified `memory-wiki/pages/device_onboarding_sop.md` (`4729f3c`), and cross-linked consolidation Issues `aim-mobile-backup#9` ↔ `Ad-Free-SMS-Backup-Restore#25` | ✅ RESOLVED |
| `0b42fcf7` | Shipped `v0.5.4 → v0.5.5` (Issues #10 `9e34b6c`, #11 `a000674`): integrated `aim-recorder` (`Documents/AIMRecorder/All` + byte-for-byte v2 `.props` + `AimRecorderBroadcastReceiver` for `ACTION_RECORDING_FINALIZED`, live-verified `delta_dev-phone_20261228T174857Z.zip`) and upgraded Stream 4 into the Universal Audio Source Hub (`AudioSourceRegistry`: A.I.M. Recorder, Talker ACR, Cube ACR, Samsung Call Recorder, ACR Phone, Stock/Voice Recorder, Custom SAF) with per-recorder toggles and live file counts | ✅ RESOLVED |
| `0b42fcf7` | Shipped `v0.5.6 → v0.5.8` (Issues #12 `13151c3`, #13 `abc7ac5`, #14 `1299d0f`, #15 `6632236`, `61/61` unit tests green, `0` warnings): new A.I.M. Emerald Matrix adaptive icon + mipmaps, all 6 canonical `aim-grammar` themes (`emerald`/`oled`/`light`/`navy`/`cyber`/`amber`), Press-Any-Button Matrix Scramble (`AimMatrixScramble.kt`, `AimMatrixButton`/`OutlinedButton`/`Chip`, root `LocalMatrixScramblePulse`, strict no-wrap), `"Own your stack. Don't rent a seat."` hero + Buy Me a Coffee (`buymeacoffee.com/brianv1981`) card (bilaterally synced with `aim-recorder` via A-Mail), and green GitHub Actions CI (Run `52357190776`, reported to `aim-joshua` for `aim-ecosystem#5`) | ✅ RESOLVED |
| `0b42fcf7` | Scaffolded sibling workspaces `../aim-recorder` (`AAC-LC .m4a @ 48 kbps`, now live & unified) and `../aim-vault` (harness-agnostic Zero-Trust Agentic Secret Broker, local commit `e20c87e`) | ✅ RESOLVED |

---

## 1. PROJECT IDENTITY
**A.I.M. Mobile Backup** (`https://github.com/BrianV1981/aim-mobile-backup`, package `com.aim.mobilebackup`, currently **`v0.5.8` @ `6632236`**, **`61/61` unit tests green**, `0` Kotlin warnings, **GitHub Actions CI green**) is an MIT-licensed, sideloaded Android 14/15 sovereign 4-stream incremental delta shipper built in 100% Kotlin and Jetpack Compose using the unified 6-theme A.I.M. Emerald Matrix design system (matching `aim-grammar` and sibling `aim-recorder`).

Both live Samsung Galaxy S23 handsets (`dev-phone` on `v0.5.8` and Brian's wife's `prod-primary` on `v0.5.3`) are actively shipping isolated delta bundles into [`aim-calendar`](https://github.com/BrianV1981/aim-calendar) (`ingest_receiver.py` on `192.168.4.20:8765`), and Stream 4 now ships a full **Universal Audio Source Hub** (`AudioSourceRegistry`) with seamless switching between A.I.M. Recorder, Talker ACR, Cube ACR, Samsung Call Recorder, ACR Phone, Stock/Voice Recorder, and Custom SAF.

### Your Knowledge Base
- `<repo-root>\memory-wiki\index.md`
- `<repo-root>\memory-wiki\pages\sovereign_roadmap_and_ui_v2.md`
- `<repo-root>\memory-wiki\pages\device_onboarding_sop.md`
- `<repo-root>\memory-wiki\pages\architecture_and_origin.md`
- `<repo-root>\memory-wiki\pages\aim_calendar_wire_contract_v1.md`
- `<repo-root>\memory-wiki\pages\android_storage_and_os_constraints.md`
- `<repo-root>\AGENTS.md`

---

## 2. YOUR MISSION: SOVEREIGN RESTORE ENGINE (ISSUE #9 / `v0.6.0`) & PRODUCTION POLISH
The entire `v0.3.0 → v0.5.8` roadmap is shipped and live-verified. Only **Issue #9** remains open in `aim-mobile-backup`, alongside optional operational upgrades for `prod-primary` and sibling repos.

### Execution Queue (in order — confirm priority with Operator Brian first!)

#### 1️⃣ Issue #9 (`v0.6.0`) — Sovereign Restore Engine & Supersede `Ad-Free-SMS-Backup-Restore#25`
**Problem:** `aim-mobile-backup` is currently backup-only; legacy `BrianV1981/Ad-Free-SMS-Backup-Restore` cannot be formally retired (`Ad-Free-SMS-Backup-Restore#25`) until `aim-mobile-backup` can cleanly restore delta ZIPs (including optional `AIMENC1` AES-256-GCM decryption) onto a fresh handset.
**Fix:** Inside `.\aim.ps1 fix 9`:
1. Build pure-JVM streaming **`DeltaBundleReader`** (reads `manifest.json`, `sms/sms_delta.xml`, `calls/calls_delta.xml`, raw `media/*` parts, and optional `BundleEncryptor.decryptFile(...)` for `.zip.aimenc` envelopes) with full unit tests.
2. Build Android **`RestoreCoordinator`** (temporary `ROLE_SMS` handoff via existing `RcsRoleHelper`, idempotent duplicate-safe SMS/MMS/Call Log insertion, strict zero-deletion guard, and non-destructive audio extraction to target folder).
3. Add a clean Emerald Matrix **Restore** flow accessible from Settings → System (or dedicated route) using `AimMatrixButton` / `AimMatrixOutlinedButton` (no-wrap, 6-theme unified).
4. Optionally evaluate clean `sovereign` (default, zero Play Services) vs `playStore` Gradle product flavors if Brian still wants a Play Store distribution track.
5. Bump to **`v0.6.0`**, verify `testDebugUnitTest assembleDebug` + GitHub Actions CI green, promote, and coordinate archiving `Ad-Free-SMS-Backup-Restore#25`.
**Key files:** `<repo-root>\app\src\main\java\com\example\smsbackuprestore\data\archiver\`, `<repo-root>\app\src\main\java\com\example\smsbackuprestore\data\crypto\BundleEncryptor.kt`, `<repo-root>\app\src\main\java\com\example\smsbackuprestore\rcs\RcsRoleStubs.kt`, `<repo-root>\app\src\main\java\com\example\smsbackuprestore\ui\screens\SettingsScreen.kt`

#### 2️⃣ Optional Operational Upgrades (When Brian Requests)
- **Upgrade `prod-primary` (`Wireless-ADB`) from `v0.5.3` → `v0.5.8`:** Push `aim-mobile-backup-v0.5.8-debug.apk` over Wireless ADB so Brian's wife gets the Universal Audio Source Hub, new A.I.M. brand icon, 6 themes, and tactile Matrix controls, plus optionally configure a Tailscale/Cloudflare Secondary Failover URL for off-site sync.
- **`aim-calendar` `.m4a`/`.ogg` Ingestion Follow-Up (Requires Operator Approval Before A-Mail Dispatch):** Currently `aim-calendar/core/ingest_receiver.py` copies `.m4a` + v2 `.props/*.json` out of `audio/TalkerACR/All` verbatim (`shutil.copy2`), but only increments `audio_copied` on `.amr`, and `batch_diarize.py` / `batch_ingest.py` still filter `f.endswith(".amr")`. Coordinate with `aim-calendar` when Brian switches `prod-primary` from TalkerACR to `aim-recorder`.
- **Publish `aim-vault` Remote & Explore `aim-md`:** `../aim-vault` (`e20c87e`) is currently local-only (not yet pushed to GitHub). Brian also discussed building a paywall-free sovereign Markdown/calendar app (`aim-md`) informed by the `obsidian-releases` plugin demand scan (`12,353` plugins analyzed).

---

## 3. DETAILED ANALYSIS / BREAKDOWN

### Live Environment & Verified Hardware State (`2026-12-28`)
- **`aim-calendar` Receiver:** Running in WSL2 (`ingest_receiver.py` pid `677`, LAN `http://192.168.4.20:8765`, Hyper-V Firewall rule `AIMDeltaReceiver8765` open, `AIM_ALLOWED_DEVICES=dev-phone,prod-primary`, `AIM_PROD_DEVICES=prod-primary`).
- **Brian's Galaxy S23 (`dev-phone`, `SM_S911U`, `adb-redacted._adb-tls-connect._tcp`):**
  - Running **`aim-mobile-backup v0.5.8`** (`6632236`) and **`aim-recorder v0.3.1+`** (visually unified on all 6 `aim-grammar` themes, Matrix scramble, and no-wrap controls).
  - `READ_RESTRICTED_MESSAGES: allow` active; verified live `delta_dev-phone_20261228T174857Z.zip` (`1.31 MB`) containing 4 live A.I.M. Recorder `.m4a` + Schema v2 `.props/*.json` sidecars alongside 2 TalkerACR `.amr` recordings, plus live `ACTION_RECORDING_FINALIZED` broadcast handshake & 0-byte deduplication.
- **Primary Production Galaxy S23 (`prod-primary`, `SM_S911U`, `adb-redacted._adb-tls-connect._tcp`, `Wireless-ADB`):**
  - Reclaimed `36.80 GB` by clearing & uninstalling `com.riteshsahu.SMSBackupRestore`; running `aim-mobile-backup v0.5.3` with `READ_RESTRICTED_MESSAGES: allow`, `MANAGE_EXTERNAL_STORAGE: allow`, battery exemption, and TalkerACR intact.
  - Actively shipping verified production delta bundles into `~/aim-calendar/conversations/delta_inbox/prod-primary/` (`2026-12-27` catch-up + live `2026-12-28` deltas).
- **GitHub Actions CI:** `.github/workflows/ci.yml` live on `main` (`1299d0f`, Run `52357190776` `success` in `4m10s`; auto-runs on every `push`/`pull_request` to `main`).

### Explicit Scope Boundaries (Locked by Operator)
- **IN SCOPE:** Clean phased execution of Issue #9 (`v0.6.0` Restore Engine), 6-theme unified A.I.M. Emerald Matrix UX (`AimMatrixButton`, `AimMatrixOutlinedButton`, `AimMatrixChip`, `AimSovereignHeroCard`, `AimCoffeeSupportCard`), zero Play Services bloat, and strict `X-AIM-Device-ID` isolation.
- **OUT OF SCOPE:** `"Ask A.I.M."` mobile RAG/chat tab (`aim-connect` owns it), bolting a Markdown editor (`aim-md`) into `aim-mobile-backup`, and re-adding `play-services-auth` / `google-api-services-drive`.

---

## 4. IMPLEMENTATION STRATEGY
1. **Align with Operator on Turn 1** (strictly observe **YOLO Restraint Mandate** on inquiries!). Confirm whether to kick off **Issue #9 (`v0.6.0` Restore Engine)**, push `v0.5.8` to `prod-primary`, or coordinate `.m4a` diarization with `aim-calendar`.
2. **Strict Atomic GitOps Worktrees (`.\aim.ps1 fix <id>` → `..\..\aim.ps1 promote`):**
   - Never edit Kotlin/Gradle/res files directly on `main`.
   - Always set `$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"` and run `.\gradlew.bat --stop` inside the worktree before `..\..\aim.ps1 promote` so Windows file handles don't block worktree deletion.
   - Always stage the freshly built `aim-mobile-backup-v<X.Y.Z>-debug.apk` to root `app\build\outputs\apk\debug\` (removing the older versioned APK) before tearing down the worktree.
3. **Pure-JVM TDD + Live S23 Verification:**
   - Keep parsing, decryption, registry, and policy logic in pure-JVM classes tested via `.\gradlew.bat testDebugUnitTest assembleDebug --console=plain` (`0` failures, `0` warnings).
   - When capturing ADB screenshots on Windows PowerShell 5.1, ALWAYS use `adb shell screencap -p /sdcard/<name>` + `adb pull` (NEVER `adb exec-out screencap -p > file.png`, which PowerShell 5.1 corrupts into UTF-16LE text!).

---

## 5. THE CRITICAL TRAPS & WARNINGS
> **⚠️ EPISTEMIC / OPERATIONAL WARNINGS**
> 1. **PRODUCTION ISOLATION (`X-AIM-Device-ID`) IS SACRED:** `aim-calendar` holds live production Daily Notes (`2,093+` notes, `154,612+` LanceDB rows) and live `prod-primary` deltas. **NEVER** default `deviceId` to `prod-primary` or push dev tests under production IDs.
> 2. **KEEP `androidx.fragment:fragment-ktx:1.8.6` PINNED:** `biometric:1.1.0` pulls ancient transitive `fragment:1.2.5`, which crashes all Compose `rememberLauncherForActivityResult` launchers with `IllegalArgumentException: Can only use lower 16 bits for requestCode`. Never remove `androidx-fragment-ktx`!
> 3. **KOTLIN NESTED BLOCK COMMENTS (`/*` IN KDOC):** Writing `.props/*.json` inside `/** ... */` opens a nested Kotlin block comment and breaks compilation. Never put `/*` inside KDoc!
> 4. **ZERO-WRAP BUTTON & PILL HYGIENE:** Always use `AimMatrixButton`, `AimMatrixOutlinedButton`, `AimMatrixChip`, and `AimMonospacePill` (`maxLines = 1, softWrap = false`, sibling `Modifier.weight(1f)` in `Row`s, 1-line `OutlinedTextField` labels) so Samsung One UI font scaling never wraps labels mid-word or clips notches.
> 5. **DELTA ZIP v1 AUDIO PREFIX (`audio/TalkerACR/All`):** `aim-calendar/core/ingest_receiver.py:341` extracts production audio strictly from `audio/TalkerACR/All`. Do NOT change `TalkerAcrSyncEngine.ZIP_AUDIO_PREFIX` without coordinating `aim-calendar` first.
> 6. **WINDOWS POWERSHELL 5.1 TRAPS:** Never use `adb exec-out ... > file.png` (UTF-16LE corruption — use `adb shell screencap -p /sdcard/...` + `adb pull`); avoid embedded `"` inside PowerShell `$body` passed to `aim-mail.exe` (use single-quoted `@' ... '@`); stop Gradle daemon before `promote`; never invoke bare `python3` on Windows (`rc=9009` — use `.\aim.ps1` or `.\joshua_os\venv\Scripts\python.exe`).
> 7. **CROSS-OS A-MAIL:** Sending from Windows to WSL2 `tmux` peers (like `aim-joshua` or `aim-calendar`) requires `wsl bash -lc "amail pulse --agent <target> --json"` after `aim-mail send/reply`; when messaging Windows `agy-desktop-sidecar` peers (like `aim-recorder`), **omit `--wake`**!

---

## 6. KEY PATHS
- **Project Root:** `<repo-root>`
- **Constitution & Rules:** `<repo-root>\AGENTS.md`
- **J.O.S.H.U.A. CLI Launcher (Windows):** `<repo-root>\aim.ps1`
- **GitHub Actions CI:** `<repo-root>\.github\workflows\ci.yml`
- **Memory Wiki:** `<repo-root>\memory-wiki\index.md`, `pages\sovereign_roadmap_and_ui_v2.md`, `pages\device_onboarding_sop.md`, `pages\aim_calendar_wire_contract_v1.md`
- **Latest Built APK:** `<repo-root>\app\build\outputs\apk\debug\aim-mobile-backup-v0.5.8-debug.apk`
- **Gradle & Manifest:** `<repo-root>\app\build.gradle.kts`, `<repo-root>\app\src\main\AndroidManifest.xml`
- **Audio Source Hub & Extractors:** `<repo-root>\app\src\main\java\com\example\smsbackuprestore\data\extraction\` (`AudioSourceRegistry.kt`, `TalkerAcrSyncEngine.kt`, `TalkerAcrDiffPlanner.kt`, `WatermarkQueryBuilder.kt`, `SmsExtractionEngine.kt`, `MmsExtractionEngine.kt`, `CallLogExtractionEngine.kt`)
- **Archiver, Crypto, Auth & Transport:** `data\archiver\DeltaBundleBuilder.kt`, `data\crypto\BundleEncryptor.kt`, `data\auth\` (`OAuthPkceEngine.kt`, `OAuthTokenStore.kt`, `OAuthCallbackHandler.kt`), `data\sync\` (`DeltaSyncCoordinator.kt`, `SyncDestination.kt`, `AimCalendarSyncEngine.kt`, `WebDavDestination.kt`, `S3CompatibleDestination.kt`, `GoogleDriveDestination.kt`, `DropboxDestination.kt`, `OneDriveDestination.kt`)
- **Workers & Handshake:** `worker\` (`BackupWorker.kt`, `WorkManagerHelper.kt`, `AimRecorderBroadcastReceiver.kt`, `ScheduleDelayCalculator.kt`, `SyncNotificationHelper.kt`, `BatteryOptimizationHelper.kt`)
- **Unified 6-Theme Tactile Matrix UI:** `MainActivity.kt`, `ui\theme\` (`Theme.kt`, `AimMatrixScramble.kt`), `ui\components\AimComponents.kt`, `ui\screens\` (`DashboardScreen.kt`, `SettingsScreen.kt`, `SyncHistoryScreen.kt`, `UserGuideScreen.kt`), `ui\viewmodel\BackupViewModel.kt`
- **Unit Test Suite (`61/61` passing across 17 suites):** `<repo-root>\app\src\test\java\com\example\smsbackuprestore\`
- **Sibling Workspaces:** `../aim-recorder`, `../aim-vault`

---

## 7. THE FULL PICTURE / WHAT COMES AFTER
1. **Milestone `v0.6.0` (Issue #9):** Sovereign Restore Engine (streaming `DeltaBundleReader`, `AIMENC1` decryption, temporary `ROLE_SMS` duplicate-safe restore, non-destructive audio restore) → closes and retires `BrianV1981/Ad-Free-SMS-Backup-Restore#25`.
2. **`prod-primary` Upgrade & Failover:** Push `v0.5.8` (or `v0.6.0`) to primary production S23 (`Wireless-ADB`) and optionally configure Tailscale/Cloudflare Secondary Failover URL for off-site sync.
3. **`aim-calendar` `.m4a` Diarization Support:** Coordinate with `aim-calendar` to extend `batch_diarize.py` / `batch_ingest.py` + `ingest_receiver.py` counter from `.amr`-only to `.m4a`/`.ogg` so `aim-recorder` calls diarize straight into Daily Notes & LanceDB.
4. **Ecosystem Strategy:** Build `aim-vault` MVP (harness-agnostic Zero-Trust Agentic Secret Broker), publish its GitHub remote, and evaluate standalone cross-platform `aim-md` (free-sync, AI-native Markdown + Calendar cockpit informed by `obsidian-releases` stats) without bloating `aim-mobile-backup`.

---

## 8. OPERATOR PREFERENCES
- **Direct, concise, zero fluff.** Lead with actions/findings; end every response in `aim-mobile-backup` with the `🔊` Spoken Summary block mandated in `AGENTS.md` §1 (1–2 sentences for routine updates; expanded when explaining options/architecture).
- **YOLO Restraint Mandate:** When Brian asks a question or discusses architecture, answer and **STOP**—never modify files or dispatch peers unprompted.
- **No Feature Slap-On & Unified Brand:** Keep UI cohesive across `aim-grammar`, `aim-mobile-backup`, and `aim-recorder` (all 6 canonical themes, Press-Any-Button Matrix Scramble, no-wrap `AimMatrixButton`/`OutlinedButton`/`Chip`, `"Own your stack. Don't rent a seat."` hero, and Buy Me a Coffee card).
- **Strict GitOps + Empirical TDD:** Every code/config change goes through a GitHub issue + `workspace/` worktree (`.\aim.ps1 fix <id>` → `.\gradlew.bat testDebugUnitTest assembleDebug` → `..\..\aim.ps1 promote`) with surgical `git add <file>` staging (`memory-wiki/` and `HANDOFF.md` commit directly to `main`).
- **Wireless ADB + Visual Verification:** Push new APKs via `adb install -r` straight to Brian's S23 (`dev-phone`) and verify UI changes via clean binary `adb shell screencap -p` + `adb pull` screenshots.

---

## 9. IMMEDIATE NEXT STEPS
1. Run `.\aim.ps1 doctor`, `git status -sb`, and `gh issue list --state open` to confirm clean `main` (`6632236` + handoff commit) and Issue #9 open.
2. Check active A-Mail inbox: `aim-mail --mailbox-dir "%USERPROFILE%\.aim\mailbox" inbox aim-mobile-backup --state active`.
3. Confirm with Operator Brian (respecting YOLO Restraint if he opens with a question!) whether to kick off **Issue #9 (`.\aim.ps1 fix 9`, `v0.6.0` Sovereign Restore Engine)**, push `v0.5.8` to `prod-primary`, or coordinate `aim-calendar`'s `.m4a` diarization update.
