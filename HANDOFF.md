# A.I.M. Mobile Backup (`aim-mobile-backup`) — Engineering Handoff

> **Updated:** 2026-12-28T20:54:00-05:00
> **Updated by:** Antigravity (`088e159f-2d06-4329-9a4c-6ddeaf0f5795`)
> **Priority Mission:** Cut over primary production S23 (`prod-primary`) to `aim-mobile-backup v0.7.1` + `aim-recorder v1.1.0` once Wireless Debugging is toggled ON + Optional Legacy Repo Archive (`Ad-Free-SMS-Backup-Restore#25`) & Automated GitHub Releases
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
| `088e159f` | Completed & promoted Issue #9 (`v0.6.0`, `d7d39ab`, `65/65` tests green) & Issue #16 (`v0.6.1`, `b1f573d`, `66/66` tests green): built zero-deletion, duplicate-safe Sovereign Restore Engine (`DeltaBundleReader`, `RestoreDeduplicationPolicy`, `RestoreEngine`, `AndroidHandsetRestoreTarget`, `RestoreScreen`, `AIMENC1` on-device decryption, temporary `ROLE_SMS` + `WRITE_CALL_LOG` guards) and added `aim-recorder v0.5.0` Schema v2.1 support (`.flac` + `.props/media/*.jpg` bookmark photos across Native + SAF + Restore) | ✅ RESOLVED |
| `088e159f` | Verified `aim-calendar` already shipped `.m4a`/`.ogg` + Schema v2 ingestion (`ecc019d`, `#44`), then coordinated Wire Contract v1.1 (`GET /api/v1/bundles`) via A-Mail (`thr_b416c8fc9e55`, `aim-calendar` landed `8571d57` live on `:8765`), and shipped Issue #17 (`v0.7.0`, `a1d659a`, `68/68` tests green): Server & Cloud-first chronological multi-bundle restore across all 6 `SyncDestination`s (`AimHttpDestination` LAN→Remote failover, WebDAV, S3 SigV4, Google Drive, Dropbox, OneDrive) + `RemoteRestoreCoordinator` (1-bundle temp cache, SHA-256 verification) | ✅ RESOLVED |
| `088e159f` | Shipped Issue #18 (`v0.7.1`, `4c938d4`, CI Run `52427118409` green in `1m31s`, `68/68` tests green): relicensed `aim-mobile-backup` (plus local sibling workspaces `aim-md` `a1508dd` and `aim-vault` `e112fbb`) to **Apache License 2.0 + `NOTICE`** (GitHub Licensee verified `apache-2.0`), installed `v0.7.1` (`versionCode=23`) on `dev-phone` alongside `aim-recorder v1.1.0`, fixed `BrianV1981/aim-google` MIT dual copyright + upstream `steipete/gogcli` credit (`4776905`), and scaffolded `../aim-md` (J.O.S.H.U.A. v1.8.0, `83` LanceDB fragments, A-Mail `aim-md`, complete phased blueprint & `12,353`-plugin Obsidian demand matrix) | ✅ RESOLVED |

---

## 1. PROJECT IDENTITY
**A.I.M. Mobile Backup** (`https://github.com/BrianV1981/aim-mobile-backup`, package `com.aim.mobilebackup`, currently **`v0.7.1` @ `4c938d4`**, **`68/68` unit tests green across 19 suites**, `0` Kotlin warnings, **GitHub Actions CI Run `52427118409` green**, **`0` open issues**) is an **Apache-2.0-licensed** (`LICENSE` + `NOTICE`), sideloaded Android 14/15 sovereign 4-stream incremental delta shipper **and** Server/Cloud Restore Engine built in 100% Kotlin and Jetpack Compose using the unified 6-theme A.I.M. Emerald Matrix design system (matching `aim-grammar` and sibling `aim-recorder`).

Brian's Samsung Galaxy S23 (`dev-phone`) is live on **`aim-mobile-backup v0.7.1`** + **`aim-recorder v1.1.0`** (`51` verified bundles on `aim-calendar`), and his primary production Galaxy S23 (`prod-primary`, currently on `aim-mobile-backup v0.5.3` with `22` verified bundles) is approved by Brian for full cutover to **`aim-mobile-backup v0.7.1` + `aim-recorder v1.1.0`** as soon as her phone toggles Wireless Debugging ON.

### Your Knowledge Base
- `<repo-root>\memory-wiki\index.md`
- `<repo-root>\memory-wiki\pages\sovereign_roadmap_and_ui_v2.md`
- `<repo-root>\memory-wiki\pages\device_onboarding_sop.md`
- `<repo-root>\memory-wiki\pages\architecture_and_origin.md`
- `<repo-root>\memory-wiki\pages\aim_calendar_wire_contract_v1.md`
- `<repo-root>\memory-wiki\pages\android_storage_and_os_constraints.md`
- `<repo-root>\AGENTS.md`

---

## 2. YOUR MISSION: `prod-primary` FULL CUTOVER & ECOSYSTEM CLEANUP
All planned milestones (`v0.1.0 → v0.7.1`, Issues `#1–#18`) are shipped, tested (`68/68` green), and CI-verified with **`0` open issues** in `aim-mobile-backup`.

### Execution Queue (in order — confirm readiness with Operator Brian first!)

#### 1️⃣ Full Production Cutover on Production S23 (`prod-primary`, Operator-Approved!)
**Status:** Brian confirmed *"she is ready to switch over completely, both apps have worked flawlessly"* — only waiting for her S23 (`adb-redacted._adb-tls-connect._tcp`) to toggle **Settings → Developer options → Wireless debugging → ON** on home Wi-Fi (already paired; no pairing code needed).
**Execution Steps (once she toggles Wireless Debugging ON):**
1. Sideload `<repo-root>\app\build\outputs\apk\debug\aim-mobile-backup-v0.7.1-debug.apk` (`adb -s <prod> install -r`) and `../aim-recorder\app\build\outputs\apk\debug\aim-recorder-v1.1.0-debug.apk`.
2. Pre-grant all ADB permissions & Samsung One UI guardrails so Accessibility enables with zero "Restricted settings" lockouts:
   - `appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow`
   - `appops set com.aim.mobilebackup MANAGE_EXTERNAL_STORAGE allow`
   - `appops set com.aim.recorder ACCESS_RESTRICTED_SETTINGS allow`
   - `appops set com.aim.recorder MANAGE_EXTERNAL_STORAGE allow`
   - `dumpsys deviceidle whitelist +com.aim.mobilebackup` & `+com.aim.recorder`
3. Keep TalkerACR installed/untouched until she records **1 verified live call** in A.I.M. Recorder and confirms it ships cleanly into `delta_inbox/prod-primary/`.
4. Optionally configure a Tailscale/Cloudflare Secondary Failover URL on `prod-primary` for off-site sync.

#### 2️⃣ Optional Open-Source Release Hygiene (When Brian Requests)
- **Archive Legacy Repo (`BrianV1981/Ad-Free-SMS-Backup-Restore#25`):** Sovereign Restore (`v0.6.0` + `v0.7.0` Server & Cloud Pull) now completely supersedes the legacy repo; confirm with Brian before adding the successor banner and archiving `Ad-Free-SMS-Backup-Restore`.
- **Automated GitHub Releases (`.apk` + `.sha256`):** Brian chose pure open-source GitHub distribution (skipping Play Store politics & extra hub apps); optionally add a tag-triggered Release job to `.github/workflows/ci.yml` so Obtainium users get automatic updates.
- **Sibling Workspaces Ready for Fresh Sessions:** `../aim-md` (`a1508dd`, Apache-2.0) and `../aim-vault` (`e112fbb`, Apache-2.0) are both locally scaffolded with clean J.O.S.H.U.A. OS, `memory-wiki/`, and `HANDOFF.md` (not yet pushed to GitHub).

---

## 3. DETAILED ANALYSIS / BREAKDOWN

### Live Environment & Verified Hardware State (`2026-12-28`)
- **`aim-calendar` Receiver:** Running in WSL2 (`aim-receiver.service`, LAN `http://192.168.4.20:8765`, Hyper-V Firewall rule `AIMDeltaReceiver8765` open, `AIM_ALLOWED_DEVICES=dev-phone,prod-primary`, `AIM_PROD_DEVICES=prod-primary`). Both `.m4a`/`.ogg` + Schema v2 diarization (`ecc019d`) AND Wire Contract v1.1 read-only `GET /api/v1/bundles` restore endpoints (`8571d57`, `122/122` tests green) are LIVE (`51` `dev-phone` bundles, `22` `prod-primary` bundles).
- **Brian's Galaxy S23 (`dev-phone`, `SM_S911U`, `adb-redacted._adb-tls-connect._tcp`, `Wireless-ADB`):**
  - Running **`aim-mobile-backup v0.7.1`** (`versionCode=23`, Apache-2.0) and **`aim-recorder v1.1.0`** (`versionCode=13`).
  - `READ_RESTRICTED_MESSAGES: allow` active; instant `ACTION_RECORDING_FINALIZED` broadcast handshake live-verified; Server Restore wired directly to `http://192.168.4.20:8765`.
- **Primary Production Galaxy S23 (`prod-primary`, `SM_S911U`, `adb-redacted._adb-tls-connect._tcp`):**
  - Reclaimed `36.80 GB` by clearing & uninstalling `com.riteshsahu.SMSBackupRestore`; currently running `aim-mobile-backup v0.5.3` with `22` verified bundles in `delta_inbox/prod-primary/`. Ready to cut over to `aim-mobile-backup v0.7.1` + `aim-recorder v1.1.0` once Wireless Debugging is flipped ON.
- **GitHub Actions CI:** `.github/workflows/ci.yml` live and green on `main` (Run `52427118409` `success` in `1m31s`); GitHub Licensee verified **`Apache License 2.0`**.

### Explicit Scope Boundaries (Locked by Operator)
- **IN SCOPE:** Clean open-source Apache-2.0 distribution via GitHub, Server & Cloud Restore (`v0.7.0+`), Universal Audio Source Hub (`.amr`/`.m4a`/`.ogg`/`.flac` + Schema v2.1 `.props/media/*.jpg`), 6-theme unified A.I.M. Emerald Matrix UX, zero Play Services bloat, and strict `X-AIM-Device-ID` isolation.
- **OUT OF SCOPE:** Google Play Store app-hub / sideloader wrapper, `"Ask A.I.M."` mobile RAG/chat tab (`aim-connect` owns it), bolting a Markdown editor (`aim-md` owns it) into `aim-mobile-backup`, and re-adding `play-services-auth` / `google-api-services-drive`.

---

## 4. IMPLEMENTATION STRATEGY
1. **Align with Operator on Turn 1** (strictly observe **YOLO Restraint Mandate** on inquiries!). Confirm whether `prod-primary` has Wireless Debugging toggled ON for the `v0.7.1` + `aim-recorder v1.1.0` cutover.
2. **Wireless ADB Discovery on Windows PowerShell 5.1:** Always run `& $adb start-server; Start-Sleep -Seconds 6; & $adb mdns services; & $adb devices -l` inside a **single** shell session (non-daemon tool sessions terminate background child processes on exit, so `adb` needs a 5–6s window in the same invocation to hear mDNS broadcasts).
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
- **Latest Built APK:** `<repo-root>\app\build\outputs\apk\debug\aim-mobile-backup-v0.7.1-debug.apk`
- **Sibling Latest Recorder APK:** `../aim-recorder\app\build\outputs\apk\debug\aim-recorder-v1.1.0-debug.apk`
- **License & Attribution:** `<repo-root>\LICENSE` (Apache-2.0), `<repo-root>\NOTICE`
- **Gradle & Manifest:** `<repo-root>\app\build.gradle.kts`, `<repo-root>\app\src\main\AndroidManifest.xml`
- **Audio Source Hub & Extractors:** `<repo-root>\app\src\main\java\com\example\smsbackuprestore\data\extraction\` (`AudioSourceRegistry.kt`, `TalkerAcrSyncEngine.kt`, `TalkerAcrDiffPlanner.kt`, `WatermarkQueryBuilder.kt`, `SmsExtractionEngine.kt`, `MmsExtractionEngine.kt`, `CallLogExtractionEngine.kt`)
- **Sovereign Restore Engine:** `<repo-root>\app\src\main\java\com\example\smsbackuprestore\data\restore\` (`RestoreModels.kt`, `RestoreDeduplicationPolicy.kt`, `DeltaBundleReader.kt`, `RestoreEngine.kt`, `RemoteRestoreCoordinator.kt`, `AndroidHandsetRestoreTarget.kt`)
- **Archiver, Crypto, Auth & Transport:** `data\archiver\DeltaBundleBuilder.kt`, `data\crypto\BundleEncryptor.kt`, `data\auth\` (`OAuthPkceEngine.kt`, `OAuthTokenStore.kt`, `OAuthCallbackHandler.kt`), `data\sync\` (`DeltaSyncCoordinator.kt`, `SyncDestination.kt`, `AimCalendarSyncEngine.kt`, `AimHttpDestination.kt`, `WebDavDestination.kt`, `S3CompatibleDestination.kt`, `GoogleDriveDestination.kt`, `DropboxDestination.kt`, `OneDriveDestination.kt`)
- **Workers & Handshake:** `worker\` (`BackupWorker.kt`, `WorkManagerHelper.kt`, `AimRecorderBroadcastReceiver.kt`, `ScheduleDelayCalculator.kt`, `SyncNotificationHelper.kt`, `BatteryOptimizationHelper.kt`)
- **Unified 6-Theme Tactile Matrix UI:** `MainActivity.kt`, `Navigation.kt`, `ui\theme\` (`Theme.kt`, `AimMatrixScramble.kt`), `ui\components\AimComponents.kt`, `ui\screens\` (`DashboardScreen.kt`, `RestoreScreen.kt`, `SettingsScreen.kt`, `SyncHistoryScreen.kt`, `UserGuideScreen.kt`), `ui\viewmodel\` (`BackupViewModel.kt`, `RestoreViewModel.kt`)
- **Unit Test Suite (`68/68` passing across 19 suites):** `<repo-root>\app\src\test\java\com\example\smsbackuprestore\`
- **Sibling Workspaces:** `../aim-recorder` (live `v1.1.0`), `../aim-md` (`a1508dd`, Apache-2.0), `../aim-vault` (`e112fbb`, Apache-2.0)

---

## 7. THE FULL PICTURE / WHAT COMES AFTER
1. **`prod-primary` Cutover (`aim-mobile-backup v0.7.1` + `aim-recorder v1.1.0`):** Push both APKs over Wireless ADB, verify 1 live call recording in A.I.M. Recorder lands in `delta_inbox/prod-primary/`, and optionally configure Tailscale/Cloudflare Secondary Failover URL.
2. **Legacy Repo Closeout (`BrianV1981/Ad-Free-SMS-Backup-Restore#25`):** Add successor banner pointing to `aim-mobile-backup` and archive once Brian approves.
3. **Automated GitHub Releases:** Optional tag-triggered GitHub Release job publishing signed `.apk` + `.sha256` assets for Obtainium users.
4. **Ecosystem Next Builds (Separate Sessions):** Kick off Phase 1 in `../aim-md` (Apache-2.0 paywall-free Obsidian replacement) and `../aim-vault` (Apache-2.0 harness-agnostic Zero-Trust Agentic Secret Broker).

---

## 8. OPERATOR PREFERENCES
- **Direct, concise, zero fluff.** Lead with actions/findings; end every response in `aim-mobile-backup` with the `🔊` Spoken Summary block mandated in `AGENTS.md` §1 (1–2 sentences for routine updates; expanded when explaining options/architecture).
- **YOLO Restraint Mandate:** When Brian asks a question or discusses architecture, answer and **STOP**—never modify files or dispatch peers unprompted.
- **No Feature Slap-On & Unified Brand:** Keep UI cohesive across `aim-grammar`, `aim-mobile-backup`, and `aim-recorder` (all 6 canonical themes, Press-Any-Button Matrix Scramble, no-wrap `AimMatrixButton`/`OutlinedButton`/`Chip`, `"Own your stack. Don't rent a seat."` hero, and Buy Me a Coffee card).
- **Strict GitOps + Empirical TDD:** Every code/config change goes through a GitHub issue + `workspace/` worktree (`.\aim.ps1 fix <id>` → `.\gradlew.bat testDebugUnitTest assembleDebug` → `..\..\aim.ps1 promote`) with surgical `git add <file>` staging (`memory-wiki/` and `HANDOFF.md` commit directly to `main`).
- **Wireless ADB + Visual Verification:** Push new APKs via `adb install -r` straight to Brian's S23 (`dev-phone`) and verify UI changes via clean binary `adb shell screencap -p` + `adb pull` screenshots.

---

## 9. IMMEDIATE NEXT STEPS
1. Run `.\aim.ps1 doctor`, `git status -sb`, and `gh issue list --state open` to confirm clean `main` (`v0.7.1`, `0` open issues, CI green).
2. Check active A-Mail inbox: `aim-mail --mailbox-dir "%USERPROFILE%\.aim\mailbox" inbox aim-mobile-backup --state active`.
3. Confirm with Operator Brian (respecting YOLO Restraint if he opens with a question!) whether his primary production S23 (`prod-primary`) has Wireless Debugging toggled ON for the `aim-mobile-backup v0.7.1` + `aim-recorder v1.1.0` cutover, or whether he wants to archive `Ad-Free-SMS-Backup-Restore#25` / add automated GitHub Releases.
