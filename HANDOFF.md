# A.I.M. Mobile Backup (`aim-mobile-backup`) — Engineering Handoff

> **Updated:** 2026-12-30T03:30:00-05:00
> **Updated by:** Antigravity (`dbc31fe1-9bbe-4e5c-830e-12009fa64969`)
> **Priority Mission:** Execute Codified 5-Phase S-Tier Hardening Roadmap — **Phase 2 Next (`Issue #24` → `Phase 3 #25` → `Phase 4 #23` → `Phase 5 #22`)** (Phase 1 `#26` Complete @ `v0.7.3`) & Optional `prod-primary` Recorder Switch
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
| `565638c0` | Executed E2E `aim-audit` (`artifacts/AUDIT_AIM_MOBILE_BACKUP.md`, Pass 1 `B−` → Pass 2 **`A`**) and closed all 7 baseline findings (`AMB-001`–`AMB-007`) across Issues **#19** (`426f75c`: `AndroidKeyStore` 256-bit `AES-GCM` `aimks1:` secret-at-rest wrapping in `SyncConfigStore`/`OAuthTokenStore` + API 34+ `sentFromPackage` & 10s cooldown guard in `AimRecorderBroadcastReceiver`), **#21** (`d31c172`: pruned 6 dead seed files, added compiling `AimMobileBackupInstrumentedTest` + CI `:app:compileDebugAndroidTestKotlin`, centralized `AimBuildInfo` + dynamic `DiagnosticLog`), and **#20** (`f9a64d5`, **`v0.7.2`**, `73/73` pure-JVM tests across `20` suites, F-Droid `dependenciesInfo`, `.github/workflows/release.yml`, published GitHub Release `v0.7.2` `.apk` + `SHA256SUMS.txt` in Run `52438296193`) | ✅ RESOLVED |
| `565638c0` | Opened 5 elaborated S-Tier Roadmap Issues (`#22–#26`), shipped flagship visual `README.md` overhaul (**#27** `de37401` — `docs/assets/` 3-phone hero mockup, animated `aim-mobile-backup-demo.gif`, 6 framed Android 15 Compose screenshots + 6-theme showcase, competitive matrix, interactive scenarios, Mermaid diagram, updated GitHub repo description & 15 topics), and completed `aim-joshua` A-Mail dispatch `thr_3bac270e4fed` (**#28** `21d7657`, CI Run `52467173849` green — canonical `Built by One Person — Not a SaaS` + Buy Me a Coffee / `AIM-Connect` banner) | ✅ RESOLVED |
| `565638c0` | Upgraded both live Samsung Galaxy S23 handsets (`dev-phone` `Wireless-ADB` & wife's business S23 `prod-primary` `Wireless-ADB`) to **`aim-mobile-backup v0.7.2` (`versionCode=24`)** + **`aim-recorder v1.1.0` (`versionCode=13`)** over Wireless ADB: pre-granted `READ_RESTRICTED_MESSAGES: allow`, `ACCESS_RESTRICTED_SETTINGS: allow`, `MANAGE_EXTERNAL_STORAGE: allow`, runtime permissions, and Doze exemptions on `prod-primary`, and empirically verified `KEYSTORE_MIGRATED=True` with all watermarks, `60 KB` `sync_history.json`, and `274 KB` `synced_audio_manifest.json` preserved (`84205dc`) | ✅ RESOLVED |
| `dbc31fe1` | Codified the dependency-ordered **5-Phase S-Tier Hardening Roadmap (`#26 → #24 → #25 → #23 → #22`)** and completed **Phase 1 — Issue `#26`** (`v0.7.3`, `versionCode=25`, `4beb0e9` + `94a5aa7`, **`78/78` pure-JVM tests green across `21` suites**, `0` warnings, **GitHub Actions CI Run `52711764889` green**): refactored internal namespace `com.example.smsbackuprestore` → `com.aim.mobilebackup` (`<activity-alias>` single-icon launcher shortcut + `AimMobileBackupApplication` / `LegacyCompatWorkerFactory` shims + root-anchored `.gitignore` `/aim`), shipped CIDR-scoped `SovereignTransportSecurityPolicy` (pre-DNS `ProxySelector` `302` downgrade block + `CLOUD_OAUTH_STRICT`) & 1-tap TOFU SPKI SHA-256 TLS pinning (`Settings → Receiver`), and verified live in-place `adb install -r` upgrade on `dev-phone` (`Wireless-ADB`, `PID 16782`, shortcuts, watermarks & `aimks1:` Keystore secrets intact) | ✅ RESOLVED |

---

## 1. PROJECT IDENTITY
**A.I.M. Mobile Backup** (`https://github.com/BrianV1981/aim-mobile-backup`, package & internal namespace `com.aim.mobilebackup`, currently **`v0.7.3` @ `94a5aa7` (`4beb0e9` + `94a5aa7`)**, **`78/78` pure-JVM unit tests green across 21 suites** + `:app:compileDebugAndroidTestKotlin` CI-gated, `0` Kotlin warnings, **GitHub Actions CI Run `52711764889` & Release Run `52438296193` green**, living audit `artifacts/AUDIT_AIM_MOBILE_BACKUP.md` at **Overall Grade `A`**) is an **Apache-2.0-licensed** (`LICENSE` + `NOTICE`), sideloaded Android 14/15 sovereign 4-stream incremental delta shipper **and** Server/Cloud Restore Engine built in 100% Kotlin and Jetpack Compose using the unified 6-theme A.I.M. Emerald Matrix design system (matching `aim-grammar` and sibling `aim-recorder`).

Brian's Samsung Galaxy S23 (`dev-phone`, `83+` verified bundles on `aim-calendar`) is now live on **`aim-mobile-backup v0.7.3` (`versionCode=25`, `PID 16782`, in-place upgraded across the `com.aim.mobilebackup` refactor with `<activity-alias>` shortcut & `aimks1:` Keystore secrets preserved)**, his primary production Galaxy S23 (`prod-primary`, `26+` verified bundles on `aim-calendar`) is live on **`aim-mobile-backup v0.7.2` (`versionCode=24`, `KEYSTORE_MIGRATED=True`)** + **`aim-recorder v1.1.0` (`versionCode=13`)**, and **Phases 2–5 (`Issues #24, #25, #23, #22`)** of our codified 5-Phase S-Tier Hardening Roadmap are queued in exact dependency order.

### Your Knowledge Base
- `<repo-root>\memory-wiki\index.md`
- `<repo-root>\memory-wiki\pages\sovereign_roadmap_and_ui_v2.md`
- `<repo-root>\memory-wiki\pages\device_onboarding_sop.md`
- `<repo-root>\memory-wiki\pages\architecture_and_origin.md`
- `<repo-root>\memory-wiki\pages\aim_calendar_wire_contract_v1.md`
- `<repo-root>\memory-wiki\pages\android_storage_and_os_constraints.md`
- `<repo-root>\artifacts\AUDIT_AIM_MOBILE_BACKUP.md`
- `<repo-root>\AGENTS.md`

---

## 2. YOUR MISSION: CODIFIED 5-PHASE S-TIER HARDENING ROADMAP (EXECUTE PHASE 2 NEXT)
Operator Brian locked in the dependency-ordered **5-Phase S-Tier Hardening Roadmap (`#26 → #24 → #25 → #23 → #22`)** specifically sequenced for **zero rework and zero handset data churn** (namespace cleanup first so every new class/test/ProGuard rule lands directly in `com.aim.mobilebackup.*`, `.aimprofile` migration export *before* the one-time debug→release signing key swap, and coordinated `aim-recorder` signature IPC last).

### Codified 5-Phase S-Tier Roadmap (Execute in Strict Phase Order)

#### ✅ Phase 1 — COMPLETED (`v0.7.3`, Issue `#26` Closed @ `4beb0e9` + `94a5aa7`)
- **Delivered:** Internal namespace migration `com.example.smsbackuprestore` → `com.aim.mobilebackup` (`<activity-alias>` single-icon home-screen shortcut continuity + `AimMobileBackupApplication` / `LegacyCompatWorkerFactory` WorkManager shim + root-anchored `.gitignore` `/aim`), CIDR-scoped `SovereignTransportSecurityPolicy` (blocking public WAN `http://` & pre-DNS `302` `HTTPS → HTTP` redirect downgrades via `ProtocolException` + `ProxySelector`, while allowing RFC-1918 LAN & Tailscale `100.64.0.0/10`), `CLOUD_OAUTH_STRICT` HTTPS enforcement, and 1-tap TOFU SPKI SHA-256 TLS pinning (`Settings → Receiver`). Verified `78/78` tests green, CI Run `52711764889` green, and live `dev-phone` in-place upgrade (`PID 16782`).

#### ▶️ Phase 2 — NEXT UP (`v0.7.4`, Open GitHub Issue `#24` — S-Tier Pillar 3: Large-Migration Resilience)
- **Problem:** `BackupWorker` currently stops at `maxBatchesPerRun = 5` and returns `Result.success()` even when `outcome.hasMoreMms || outcome.remainingAudioFiles > 0` (stalling `1–10 GB` Day-1/post-travel catch-ups until the next schedule/call), and `5 × 80 MB = 400 MB` over slow cellular/Tailscale links approaches Android 14/15's **10-minute `JobScheduler` execution cutoff**.
- **Fix & Guardrails:**
  1. Build pure-JVM `ContinuationDrainPolicy` (`shouldEnqueueContinuation(outcome, chainDepth, maxChainDepth = 50)`) returning `true` when `(outcome.hasMoreMms || outcome.remainingAudioFiles > 0) && outcome.batchesSent > 0 && chainDepth < maxChainDepth`.
  2. Cap background worker slices to **`2–3` batches per slice (or `< 4 min` elapsed wall-clock budget)** and self-chain unique work `aim_delta_sync_continuation_drain` (`ExistingWorkPolicy.REPLACE`, `5s` breathing delay, preserving user `Constraints` and `SyncExecutionLock.mutex`).
  3. Upgrade manual UI `BackupViewModel.syncDeltaNow()` to drain multi-batch queues cleanly to `UpToDate` with live batch progress (`Batch N · X remaining`) and a **Cancel Sync** button.
  4. Declare `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, and `SystemForegroundService` `foregroundServiceType="dataSync"` (`tools:node="merge"`), use `setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)` on immediate/continuation drains, and wrap any `setForegroundAsync` call in `try / catch (ForegroundServiceStartNotAllowedException)` so Samsung One UI 6/7 background runs **never** crash.
  5. Add `RECEIVE_BOOT_COMPLETED` permission + `SyncScheduleBootstrapReceiver` (`ACTION_BOOT_COMPLETED` + `ACTION_MY_PACKAGE_REPLACED`) calling `WorkManagerHelper.ensureInstantWatcherArmed(context, config)`.
- **Key files:** `<repo-root>\app\src\main\java\com\aim\mobilebackup\worker\BackupWorker.kt`, `WorkManagerHelper.kt`, `ui\viewmodel\BackupViewModel.kt`, `ui\screens\DashboardScreen.kt`, `app\src\main\AndroidManifest.xml`.

#### ⏭️ Phase 3 (`v0.7.5`, Open GitHub Issue `#25` — S-Tier Pillar 4: Provable DR & Fleet Onboarding)
- **Deliverables & Crucial Phase-5 Hook:**
  1. **`ArchiveVerificationCoordinator` (`Verify Archive Integrity` in `RestoreScreen`):** Mode 1 `Quick Catalog Audit` (`< 2s`) + Mode 2 `Deep Cryptographic Scrub` (`restic check` equivalent with `O(1)` 1-bundle temp space verifying outer SHA-256, `AIMENC1` AES-256-GCM tags, ZIP CRC-32s, and SAX XML vs `manifest.json` counts with **zero** handset writes + copyable Cryptographic Verification Receipt). **Guardrail:** Display total download GB upfront before starting Deep Scrub and warn on metered cellular.
  2. **`PortableProfileCodec` (`AIMENC1`-encrypted `.aimprofile` in `Settings → System`):**
     - **Default Mode (`Fleet Template`):** Strips `deviceId = ""` and resets watermarks so onboarding a new handset can never accidentally impersonate `prod-primary`.
     - **Opt-In Mode (`Same-Device Migration Backup`):** Bundles `deviceId`, `delta_watermarks.json`, and `synced_audio_manifest.json` (`274 KB` on `prod-primary`) inside the `AIMENC1` envelope so **Phase 5's one-time debug→release signing reinstall** restores 100% of secrets, watermarks, and audio deduplication state in 15 seconds with zero duplicate uploads!

#### ⏭️ Phase 4 (`v0.7.6`, Open GitHub Issue `#23` — S-Tier Pillar 2: Headless OS Boundary Testing)
- **Deliverables & CI Speed Guardrails:**
  1. Add test-only Robolectric (`4.14.1`), `androidx.work:work-testing` (`2.10.0`), and `androidx.compose.ui:ui-test-junit4` (`isIncludeAndroidResources = true`; zero production APK bloat).
  2. **Pin a single `@Config(sdk = [34])`** across all Robolectric suites so GitHub Actions caches **one** `android-all` JAR (`< 90s` total CI runtime), and pass a pure-JVM `AtRestSecretCodec` into `SyncConfigStore(context, secretCodec)` (since JVM Robolectric lacks a hardware `AndroidKeyStore` JCA provider).
  3. Build `FakeHandsetTelephonyProvider` (`assertEquals(0, provider.deleteCallCount)`) + 5 suites covering `Sms/Mms/CallLog` extractors, full `Provider → AIMENC1 → AndroidHandsetRestoreTarget → Provider` multipart MMS round-trip, `SyncConfigStore` `aimks1:` XML migration, `BackupWorker` + `ContinuationDrainPolicy`, and `360dp` narrow-viewport Compose screen no-wrap checks.

#### 🏁 Phase 5 (`v0.8.0` / `v1.0.0` Capstone, Open GitHub Issue `#22` — S-Tier Pillar 1: Supply Chain, Release Keystore & Signature IPC)
- **Deliverables & IPC Safety Guardrail:**
  1. Commit final-namespace `app/proguard-rules.pro` (`-dontobfuscate` preserving `com.aim.mobilebackup.*` `@Serializable` models, `OkHttp`, and `BackupWorker` / `LegacyCompatWorkerFactory`) and verify `assembleRelease`.
  2. Provision persistent A.I.M. Ecosystem release keystore (`AIM_KEYSTORE_*` secrets across `aim-mobile-backup` + sibling `aim-recorder`), verify APK v2/v3 certs via `apksigner verify --print-certs` in `.github/workflows/release.yml`, and publish canonical SHA-256 cert fingerprint + copyable Obtainium config in `README.md` / `docs/USER_GUIDE.md`.
  3. **Bilateral `aim-recorder` Signature IPC Guardrail:** Verified `aim-recorder` (`AimBackupHandshake.kt:38`) dispatches `ACTION_RECORDING_FINALIZED` via `setPackage("com.aim.mobilebackup")`. Do **NOT** put a manifest `protectionLevel="signature"` permission gate on `AimRecorderBroadcastReceiver` until `aim-recorder` simultaneously declares `<uses-permission>` and is signed with the shared release key (or enforce `PackageManager.checkSignatures` alongside `sentFromPackage` so `adb shell` tests and transitional builds aren't silently dropped by AMS).
  4. Use Phase 3's `.aimprofile` (`Same-Device Migration` mode) to transition `dev-phone` and `prod-primary` from debug-signed APKs to permanent release-signed APKs in 15 seconds with zero re-uploads.

#### Optional Live Operations (Whenever Approved by Operator)
- **Switch Active Accessibility Call Listener on Production S23 (`prod-primary`):** Flip Accessibility from TalkerACR Helper → **A.I.M. Recorder** (`v1.1.0` already installed & pre-granted on `prod-primary`) and verify 1 live `.m4a` call lands in `delta_inbox/prod-primary/`.
- **Archive Legacy Repo (`BrianV1981/Ad-Free-SMS-Backup-Restore#25`):** Add successor banner pointing to `BrianV1981/aim-mobile-backup` and archive once Brian approves.

---

## 3. DETAILED ANALYSIS / BREAKDOWN

### Live Environment & Verified Hardware State (`2026-12-30`)
- **`aim-calendar` Receiver:** Running in WSL2 (`aim-receiver.service`, LAN `http://192.168.4.20:8765`, Hyper-V Firewall rule `AIMDeltaReceiver8765` open, `AIM_ALLOWED_DEVICES=dev-phone,prod-primary`, `AIM_PROD_DEVICES=prod-primary`). Supports `.amr`/`.m4a`/`.ogg`/`.flac` + Schema v2.1 diarization AND Wire Contract v1.1 `GET /api/v1/bundles` restore endpoints (`83+` `dev-phone` bundles, `26+` `prod-primary` bundles).
- **Brian's Galaxy S23 (`dev-phone`, `SM_S911U`, `adb-redacted._adb-tls-connect._tcp`, `Wireless-ADB`):**
  - Upgraded in-place on `2026-12-30` to **`aim-mobile-backup v0.7.3`** (`versionCode=25`, `PID 16782`, `<activity-alias>` single launcher icon + `LegacyCompatWorkerFactory` + `aimks1:` Keystore secrets & watermarks verified intact) alongside **`aim-recorder v1.1.0`** (`versionCode=13`).
- **Primary Production Galaxy S23 (`prod-primary`, `SM_S911U`, `adb-redacted._adb-tls-connect._tcp`, `Wireless-ADB`):**
  - Running **`aim-mobile-backup v0.7.2`** (`versionCode=24`, `KEYSTORE_MIGRATED=True`) and **`aim-recorder v1.1.0`** (`versionCode=13`) with all ADB permissions, `READ_RESTRICTED_MESSAGES: allow`, `ACCESS_RESTRICTED_SETTINGS: allow`, `MANAGE_EXTERNAL_STORAGE: allow`, and Doze exemptions pre-granted; all watermarks and `274 KB` `synced_audio_manifest.json` preserved (`v0.7.3+` will drop in seamlessly via `<activity-alias>` + `LegacyCompatWorkerFactory`).
- **GitHub Actions CI & Releases:** `.github/workflows/ci.yml` (`Android CI` Run `52711764889` green on `94a5aa7`, `78/78` unit tests + `:app:compileDebugAndroidTestKotlin` + `assembleDebug`) and `.github/workflows/release.yml` (`Release APK & Checksums` Run `52438296193` green, published GitHub Release **`v0.7.2`** with `.apk` + `SHA256SUMS.txt`).

### Explicit Scope Boundaries (Locked by Operator)
- **IN SCOPE:** Clean open-source Apache-2.0 distribution via GitHub Releases / Obtainium, S-Tier Hardening Pillars (`#22–#26`), Server & Cloud Restore (`v0.7.0+`), Universal Audio Source Hub (`.amr`/`.m4a`/`.ogg`/`.flac` + Schema v2.1 `.props/media/*.jpg`), `AndroidKeyStore` secret-at-rest wrapping (`aimks1:`), 6-theme unified A.I.M. Emerald Matrix UX, zero Play Services bloat, and strict `X-AIM-Device-ID` isolation.
- **OUT OF SCOPE:** Google Play Store app-hub / sideloader wrapper, `"Ask A.I.M."` mobile RAG/chat tab (`aim-connect` owns it), bolting a Markdown editor (`aim-md` owns it) into `aim-mobile-backup`, and re-adding `play-services-auth` / `google-api-services-drive`.

---

## 4. IMPLEMENTATION STRATEGY
1. **Align with Operator on Turn 1** (strictly observe **YOLO Restraint Mandate** on inquiries!). Confirm which S-Tier issue (`#22–#26`), `prod-primary` recorder Accessibility switch, or legacy archive task Brian wants executed first.
2. **Wireless ADB Discovery on Windows PowerShell 5.1:** Always run `& $adb start-server; Start-Sleep -Seconds 6; & $adb mdns services; & $adb devices -l` inside a **single** shell session (non-daemon tool sessions terminate background child processes on exit, so `adb` needs a 5–8s window in the same invocation to hear mDNS broadcasts).
3. **Strict Atomic GitOps Worktrees (`.\aim.ps1 fix <id>` → `..\..\aim.ps1 promote --yes`):**
   - Never edit Kotlin/Gradle/res/README files directly on `main` (`memory-wiki/` and `HANDOFF.md` are exempt per `AGENTS.md` §9; `artifacts/AUDIT_AIM_MOBILE_BACKUP.md` is the living `aim-audit` desk file).
   - Keep `AimBuildInfo.kt` (`VERSION_NAME` / `VERSION_CODE`) in lockstep with `app/build.gradle.kts` (`DiagnosticLogAndBuildInfoTest` enforces exact parity!).
   - Always set `$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"` and run `.\gradlew.bat --stop` inside the worktree before `..\..\aim.ps1 promote --yes` (pass `--yes` so `promote` merges non-interactively without waiting on stdin!).
   - Always stage the freshly built `aim-mobile-backup-v<X.Y.Z>-debug.apk` to root `app\build\outputs\apk\debug\` (removing the older versioned APK) before tearing down the worktree.
4. **Pure-JVM / Robolectric TDD + AndroidTest Gate:**
   - Always verify `.\gradlew.bat testDebugUnitTest :app:compileDebugAndroidTestKotlin assembleDebug --console=plain` (`0` failures, `0` warnings) before committing.
   - When capturing ADB screenshots on Windows PowerShell 5.1, ALWAYS use `adb shell screencap -p /sdcard/<name>` + `adb pull` (NEVER `adb exec-out screencap -p > file.png`, which PowerShell 5.1 corrupts into UTF-16LE text!).

---

## 5. THE CRITICAL TRAPS & WARNINGS
> **⚠️ EPISTEMIC / OPERATIONAL WARNINGS**
> 1. **PRODUCTION ISOLATION (`X-AIM-Device-ID`) IS SACRED:** `aim-calendar` holds live production Daily Notes (`2,093+` notes, `154,612+` LanceDB rows) and live `prod-primary` deltas. **NEVER** default `deviceId` to `prod-primary` or push dev tests under production IDs.
> 2. **KEEP `androidx.fragment:fragment-ktx:1.8.6` PINNED:** `biometric:1.1.0` pulls ancient transitive `fragment:1.2.5`, which crashes all Compose `rememberLauncherForActivityResult` launchers with `IllegalArgumentException: Can only use lower 16 bits for requestCode`. Never remove `androidx-fragment-ktx`!
> 3. **KOTLIN NESTED BLOCK COMMENTS (`/*` IN KDOC):** Writing `.props/*.json` inside `/** ... */` opens a nested Kotlin block comment and breaks compilation. Never put `/*` inside KDoc!
> 4. **ZERO-WRAP BUTTON & PILL HYGIENE:** Always use `AimMatrixButton`, `AimMatrixOutlinedButton`, `AimMatrixChip`, and `AimMonospacePill` (`maxLines = 1, softWrap = false`, sibling `Modifier.weight(1f)` in `Row`s, 1-line `OutlinedTextField` labels) so Samsung One UI font scaling never wraps labels mid-word or clips notches.
> 5. **DELTA ZIP v1 AUDIO PREFIX (`audio/TalkerACR/All`):** `aim-calendar/core/ingest_receiver.py:341` extracts production audio strictly from `audio/TalkerACR/All`. Do NOT change `TalkerAcrSyncEngine.ZIP_AUDIO_PREFIX` without coordinating `aim-calendar` first.
> 6. **WINDOWS POWERSHELL 5.1 TRAPS:** Never use `adb exec-out ... > file.png` (UTF-16LE corruption — use `adb shell screencap -p /sdcard/...` + `adb pull`); avoid embedded `"` inside PowerShell `$body` passed to `gh.exe` or `aim-mail.exe` (pipe `@' ... '@ | gh issue create --body-file -` or use quote-free single-quoted `@' ... '@`); always pass `--yes` to `..\..\aim.ps1 promote --yes` so merge confirmation never blocks non-interactive shells; stop Gradle daemon before `promote`; never invoke bare `python3` on Windows (`rc=9009` — use `.\aim.ps1` or `.\joshua_os\venv\Scripts\python.exe`).
> 7. **CROSS-OS A-MAIL:** Sending from Windows to WSL2 `tmux` peers (like `aim-joshua` or `aim-calendar`) requires `wsl bash -lc "AIM_MAILBOX_DIR='$HOME/.aim/mailbox' amail pulse --agent <target> --json"` after `aim-mail send/reply`; when messaging Windows `agy-desktop-sidecar` peers (like `aim-recorder`), **omit `--wake`**!
> 8. **ANDROID 14/15 (`targetSdk = 36`) & TRANSPORT / `.gitignore` TRAPS:**
>    - Keep `.gitignore` J.O.S.H.U.A. runtime entries **root-anchored** (`/aim`, `/joshua_os/`, `/workspace/`, `/archive/`) — an unanchored `aim` rule silently masks new files created under `app/src/*/java/com/aim/mobilebackup/`!
>    - `CleartextTransportBlockedException` MUST remain a subclass of `java.net.ProtocolException` (not bare `IOException`) so OkHttp's `RetryAndFollowUpInterceptor` treats pre-DNS `ProxySelector` blocks as fatal and never spin-retries.
>    - Keep `<activity-alias android:name="com.example.smsbackuprestore.MainActivity">` (holding the sole `MAIN`/`LAUNCHER` filter) and `LegacyCompatWorkerFactory` permanently intact so upgrades from `<= v0.7.2` never duplicate launcher icons, drop pinned shortcuts, or fail persisted `WorkManager` jobs.
>    - For Issue `#24` (`Phase 2`), declare `RECEIVE_BOOT_COMPLETED` + `FOREGROUND_SERVICE_DATA_SYNC`, use `2–3` batch slices (`< 4 min`), and catch `ForegroundServiceStartNotAllowedException`.

---

## 6. KEY PATHS
- **Project Root:** `<repo-root>`
- **Constitution & Rules:** `<repo-root>\AGENTS.md`
- **J.O.S.H.U.A. CLI Launcher (Windows):** `<repo-root>\aim.ps1`
- **Living Product-Truth Audit (Grade `A`):** `<repo-root>\artifacts\AUDIT_AIM_MOBILE_BACKUP.md`
- **GitHub Actions CI & Releases:** `<repo-root>\.github\workflows\ci.yml`, `.github\workflows\release.yml`
- **README & Visual Showcase Assets:** `<repo-root>\README.md`, `docs\USER_GUIDE.md`, `docs\assets\` (`aim-mobile-backup-hero.png`, `aim-mobile-backup-demo.gif`, `01`–`06` framed Compose cards)
- **Memory Wiki:** `<repo-root>\memory-wiki\index.md`, `pages\sovereign_roadmap_and_ui_v2.md`, `pages\device_onboarding_sop.md`, `pages\aim_calendar_wire_contract_v1.md`
- **Latest Built APK:** `<repo-root>\app\build\outputs\apk\debug\aim-mobile-backup-v0.7.3-debug.apk`
- **Sibling Latest Recorder APK:** `../aim-recorder\app\build\outputs\apk\debug\aim-recorder-v1.1.0-debug.apk`
- **License & Attribution:** `<repo-root>\LICENSE` (Apache-2.0), `<repo-root>\NOTICE`
- **Gradle, Version SoT, App & Manifest:** `<repo-root>\app\build.gradle.kts`, `app\src\main\java\com\aim\mobilebackup\AimBuildInfo.kt`, `app\src\main\java\com\aim\mobilebackup\AimMobileBackupApplication.kt`, `app\src\main\AndroidManifest.xml`, `app\src\main\res\xml\network_security_config.xml`
- **Audio Source Hub & Extractors:** `<repo-root>\app\src\main\java\com\aim\mobilebackup\data\extraction\` (`AudioSourceRegistry.kt`, `TalkerAcrSyncEngine.kt`, `TalkerAcrDiffPlanner.kt`, `WatermarkQueryBuilder.kt`, `SmsExtractionEngine.kt`, `MmsExtractionEngine.kt`, `CallLogExtractionEngine.kt`)
- **Sovereign Restore Engine:** `<repo-root>\app\src\main\java\com\aim\mobilebackup\data\restore\` (`RestoreModels.kt`, `RestoreDeduplicationPolicy.kt`, `DeltaBundleReader.kt`, `RestoreEngine.kt`, `RemoteRestoreCoordinator.kt`, `AndroidHandsetRestoreTarget.kt`)
- **Archiver, Crypto, Keystore, Auth & Transport Security:** `app\src\main\java\com\aim\mobilebackup\data\` — `archiver\DeltaBundleBuilder.kt`, `crypto\` (`BundleEncryptor.kt`, `AtRestSecretCodec.kt`, `AndroidKeystoreSecretCipher.kt`), `auth\` (`OAuthPkceEngine.kt`, `OAuthTokenStore.kt`, `OAuthCallbackHandler.kt`), `sync\` (`SovereignTransportSecurityPolicy.kt`, `DeltaSyncCoordinator.kt`, `SyncDestination.kt`, `SyncDestinationFactory.kt`, `AimCalendarSyncEngine.kt`, `AimHttpDestination.kt`, `WebDavDestination.kt`, `S3CompatibleDestination.kt`, `GoogleDriveDestination.kt`, `DropboxDestination.kt`, `OneDriveDestination.kt`)
- **Workers, Legacy Shim & Handshake:** `app\src\main\java\com\aim\mobilebackup\worker\` (`BackupWorker.kt`, `LegacyCompatWorkerFactory.kt`, `WorkManagerHelper.kt`, `AimRecorderBroadcastReceiver.kt`, `ScheduleDelayCalculator.kt`, `SyncNotificationHelper.kt`, `BatteryOptimizationHelper.kt`)
- **Unified 6-Theme Tactile Matrix UI:** `app\src\main\java\com\aim\mobilebackup\` — `MainActivity.kt`, `Navigation.kt`, `ui\theme\` (`Theme.kt`, `AimMatrixScramble.kt`), `ui\components\AimComponents.kt`, `ui\screens\` (`DashboardScreen.kt`, `RestoreScreen.kt`, `SettingsScreen.kt`, `SyncHistoryScreen.kt`, `UserGuideScreen.kt`), `ui\viewmodel\` (`BackupViewModel.kt`, `RestoreViewModel.kt`)
- **Test Suites (`78/78` JVM passing across 21 suites + `androidTest`):** `<repo-root>\app\src\test\java\com\aim\mobilebackup\` (including `data\sync\SovereignTransportSecurityPolicyTest.kt`), `app\src\androidTest\java\com\aim\mobilebackup\ui\AimMobileBackupInstrumentedTest.kt`
- **Sibling Workspaces:** `../aim-recorder` (live `v1.1.1` / `v1.1.0`), `../aim-md` (`a1508dd`, Apache-2.0), `../aim-vault` (`e112fbb`, Apache-2.0)

---

## 7. THE FULL PICTURE / WHAT COMES AFTER
1. **Codified S-Tier Hardening Roadmap (`Phases 2–5`):**
   - **Phase 2 (`Issue #24` → `v0.7.4`):** Self-chaining `ContinuationDrainPolicy` (`2–3` batch slices / `< 4 min` budget), manual UI multi-batch drain + Cancel, safe Android 14/15 `FOREGROUND_SERVICE_DATA_SYNC` / `OutOfQuotaPolicy`, and `BOOT_COMPLETED` + `MY_PACKAGE_REPLACED` re-arming.
   - **Phase 3 (`Issue #25` → `v0.7.5`):** `restic check`-style non-destructive `ArchiveVerificationCoordinator` + `AIMENC1` `.aimprofile` export/import (both `deviceId = ""` Fleet Template and Same-Device Migration modes).
   - **Phase 4 (`Issue #23` → `v0.7.6`):** Headless Robolectric (`@Config(sdk = [34])`) + `work-testing` + Compose UI CI boundary suites (`FakeHandsetTelephonyProvider` proving `deleteCallCount == 0`).
   - **Phase 5 (`Issue #22` → `v0.8.0` / `v1.0.0`):** Final-namespace `proguard-rules.pro` (`-dontobfuscate`), persistent A.I.M. Ecosystem release keystore, `apksigner` CI verification, Obtainium continuity, bilateral `aim-recorder` signature IPC, and 15-second `.aimprofile` Same-Device Migration cutover on `dev-phone` & `prod-primary`.
2. **`prod-primary` Call-Listener Switch (`TalkerACR` → `A.I.M. Recorder`):** Flip Accessibility call listener on primary production S23 (`prod-primary`) once Brian gives the word, verify 1 live `.m4a` call lands in `delta_inbox/prod-primary/`, and optionally configure Tailscale/Cloudflare Secondary Failover URL.
3. **Legacy Repo Closeout (`BrianV1981/Ad-Free-SMS-Backup-Restore#25`):** Add successor banner pointing to `aim-mobile-backup` and archive once Brian approves.
4. **Ecosystem Next Builds (Separate Sessions):** Kick off Phase 1 in `../aim-md` (Apache-2.0 paywall-free Obsidian replacement) and `../aim-vault` (Apache-2.0 harness-agnostic Zero-Trust Agentic Secret Broker).

---

## 8. OPERATOR PREFERENCES
- **Direct, concise, zero fluff.** Lead with actions/findings; end every response in `aim-mobile-backup` with the `🔊` Spoken Summary block mandated in `AGENTS.md` §1 (1–2 sentences for routine updates; expanded when explaining options/architecture).
- **YOLO Restraint Mandate:** When Brian asks a question or discusses architecture, answer and **STOP**—never modify files or dispatch peers unprompted.
- **No Feature Slap-On & Unified Brand:** Keep UI cohesive across `aim-grammar`, `aim-mobile-backup`, and `aim-recorder` (all 6 canonical themes, Press-Any-Button Matrix Scramble, no-wrap `AimMatrixButton`/`OutlinedButton`/`Chip`, `"Own your stack. Don't rent a seat."` hero, and canonical `Built by One Person — Not a SaaS` + Buy Me a Coffee / `AIM-Connect` README block).
- **Strict GitOps + Empirical TDD:** Every code/config change goes through a GitHub issue + `workspace/` worktree (`.\aim.ps1 fix <id>` → `.\gradlew.bat testDebugUnitTest :app:compileDebugAndroidTestKotlin assembleDebug` → `..\..\aim.ps1 promote --yes`) with surgical `git add <file>` staging (`memory-wiki/` and `HANDOFF.md` commit directly to `main`).
- **Wireless ADB + Visual Verification:** Push new APKs via `adb install -r` straight to Brian's S23 (`dev-phone`) and verify UI changes via clean binary `adb shell screencap -p` + `adb pull` screenshots.

---

## 9. IMMEDIATE NEXT STEPS
1. Run `.\aim.ps1 doctor`, `git status -sb`, and `gh issue list --state open` to confirm clean `main` (`v0.7.3 @ 94a5aa7`, Phase 1 `#26` closed, Phases 2–5 `#24, #25, #23, #22` open, CI Run `52711764889` green).
2. Check active A-Mail inbox: `aim-mail --mailbox-dir "%USERPROFILE%\.aim\mailbox" inbox aim-mobile-backup --state active`.
3. Align with Operator Brian on Turn 1 (respecting YOLO Restraint if he opens with a question!) and proceed with **Phase 2 (`Issue #24` — Large-Migration Resilience: `.\aim.ps1 fix 24`)**, followed by Phase 3 (`#25`), Phase 4 (`#23`), and Phase 5 (`#22`).
