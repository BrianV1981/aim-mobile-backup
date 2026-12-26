# A.I.M. Mobile Backup (`aim-mobile-backup`) — Engineering Handoff

> **Updated:** 2026-12-26T13:02:00-05:00
> **Updated by:** Antigravity (`566f27cc-77f0-4ea6-add6-4fdf5e35c964`)
> **Priority Mission:** Execute Locked Phased Roadmap — Issue #2 (`v0.3.0`: History Ledger + In-App User Guide & `ⓘ` Bubbles + Reliability) → Issue #3 (`v0.4.0`: Pluggable `SyncDestination` Core + Cloudflare/LAN Failover + WebDAV/S3) → Issue #4 (`v0.5.0`: Pure-REST OAuth PKCE Cloud Connectors + Optional Encryption)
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

---

## 1. PROJECT IDENTITY
**A.I.M. Mobile Backup** (`https://github.com/BrianV1981/aim-mobile-backup`, package `com.aim.mobilebackup`, currently **`v0.2.1` @ `ce63f78`**, `23/23` unit tests green, 0 Kotlin warnings) is an MIT-licensed, sideloaded Android 14/15 sovereign 4-stream incremental delta shipper built in 100% Kotlin and Jetpack Compose using the `aim-connect` V4 Emerald Matrix design system.

Its core 4-stream delta engine (SMS, raw binary MMS media, Call Logs, TalkerACR `.amr` + `.props/*.json`, plus unlocked Restricted RCS) is **empirically proven end-to-end** against [`aim-calendar`](https://github.com/BrianV1981/aim-calendar) (`aim-receiver.service` on `192.168.4.20:8765`). Operator Brian has now locked in the strategic vision to evolve `aim-mobile-backup` into the **do-it-all open-source sovereign backup juggernaut** via clean, phased architecture (Issues **#2 → #3 → #4**) while keeping **zero Google Play Services SDK bloat** and explicitly excluding `"Ask A.I.M."` scope creep.

### Your Knowledge Base
- `.\memory-wiki\index.md`
- `.\memory-wiki\pages\sovereign_roadmap_and_ui_v2.md`
- `.\memory-wiki\pages\architecture_and_origin.md`
- `.\memory-wiki\pages\aim_calendar_wire_contract_v1.md`
- `.\memory-wiki\pages\android_storage_and_os_constraints.md`
- `.\AGENTS.md`

---

## 2. YOUR MISSION: EXECUTE PHASED ROADMAP (ISSUES #2 → #3 → #4)
Execute the Operator-approved 3-milestone roadmap cleanly in atomic GitOps worktrees (`.\aim.ps1 fix <issue_id>` → TDD `testDebugUnitTest` + `assembleDebug` → `..\..\aim.ps1 promote`), keeping the UI cohesive with the Emerald Matrix design system (no feature slap-on!).

### Execution Queue (in order)

#### 1️⃣ Issue #2 (`v0.3.0`) — Sync History Ledger, Built-In User Guide & `ⓘ` Info Bubbles, and Background Reliability
**Problem:** Users need full audit visibility into every past sync/failure, clear in-app education (including Cloudflare Tunnel `100 MB` upload limits, Tailscale, and Restricted RCS), and guardrails so Samsung One UI never silently stalls `WorkManager`.
**Fix:** Inside `.\aim.ps1 fix 2`:
1. Build atomic **`SyncHistoryStore`** (`sync_history.json`, bounded 200-entry ring buffer capturing timestamp, trigger `Manual|Scheduled`, `bundle_id`, verified `SHA-256`, bytes, duration ms, 4-stream counts, outcome `Synced|UpToDate|Failed`, error message) + Emerald Matrix **Sync History** screen/route accessible from Dashboard & Settings.
2. Create **`docs/USER_GUIDE.md`** in repo AND an offline **Sovereign User Guide** sheet/screen inside Settings covering Home LAN (WSL2 Hyper-V firewall), Tailscale, **Cloudflare Tunnel (`100 MB` Free/Pro cap → `40 MB` MMS / `25–50 MB` Audio)**, Restricted RCS (`Option A` vs `Option B` ADB), and TalkerACR cutoffs; add sleek **`ⓘ` info bubbles** beside technical fields across Settings.
3. Add **Background Failure Alert Notification** (`BackupWorker` fires an Android notification only on failure; declare `POST_NOTIFICATIONS`) + **1-tap Samsung/Android Battery Optimization Exemption Check** (`PowerManager.isIgnoringBatteryOptimizations`) inside **Settings → Schedule**.
4. Unit-test `SyncHistoryStore` + coordinator history recording, bump to **`v0.3.0`**, build `aim-mobile-backup-v0.3.0-debug.apk`, and promote.
**Key files:** `.\app\src\main\java\com\example\smsbackuprestore\data\state\`, `.\app\src\main\java\com\example\smsbackuprestore\data\sync\DeltaSyncCoordinator.kt`, `.\app\src\main\java\com\example\smsbackuprestore\worker\BackupWorker.kt`, `.\app\src\main\java\com\example\smsbackuprestore\ui\screens\SettingsScreen.kt`, `.\app\src\main\java\com\example\smsbackuprestore\ui\screens\DashboardScreen.kt`, `.\docs\USER_GUIDE.md`

#### 2️⃣ Issue #3 (`v0.4.0`) — Pluggable `SyncDestination` Core, LAN/Cloudflare Failover & Universal Self-Hosted Targets
**Problem:** Transport is currently tied to a single HTTP URL (`AimCalendarSyncEngine`), with no automatic LAN → Tailscale/Cloudflare failover, no Cloudflare Access service-token headers, and no WebDAV/S3 support.
**Fix:** Inside `.\aim.ps1 fix 3`:
1. Define clean **`SyncDestination`** interface (`id`, `name`, `type`, `testHealth()`, `uploadBundle(bundle, sha256Hex)`) and refactor `DeltaSyncCoordinator` to ship through it (reusing all watermark, cutoff, chunking, 0-byte idle, and history ledger logic).
2. Upgrade **`AimHttpDestination`**: add optional **Secondary / Remote Failover URL** (try fast LAN with short connect timeout first, auto-failover to Tailscale/Cloudflare URL off-site) + optional **Cloudflare Access headers** (`CF-Access-Client-Id`, `CF-Access-Client-Secret`).
3. Implement pure-OkHttp **`WebDavDestination`** (Nextcloud, Synology NAS, OwnCloud) and **`S3CompatibleDestination`** (AWS SigV4 `PUT` for Cloudflare R2, Backblaze B2, MinIO, S3) with full `MockWebServer` unit tests.
4. Optionally generalize Stream 4 into **Multi-Folder Custom Harvester** (watch arbitrary local/SAF folders with file-type filter + cutoff + chunking).
5. Bump to **`v0.4.0`** and promote.
**Key files:** `.\app\src\main\java\com\example\smsbackuprestore\data\sync\`, `.\app\src\main\java\com\example\smsbackuprestore\data\model\DeltaSyncModels.kt`, `.\app\src\main\java\com\example\smsbackuprestore\ui\screens\SettingsScreen.kt`

#### 3️⃣ Issue #4 (`v0.5.0`) — Pure-REST OAuth 2.0 PKCE Cloud Connectors (Google Drive, Dropbox, OneDrive) + Optional Encryption
**Problem:** Operator wants `aim-mobile-backup` to serve as the complete open-source juggernaut capable of backing up to consumer clouds too — **without** re-introducing heavy Google Play Services SDK bloat (`play-services-auth` / `google-api-services-drive`).
**Fix:** Inside `.\aim.ps1 fix 4`:
1. Build a clean, Play-Services-free **OAuth 2.0 PKCE** flow (`CustomTabs` / redirect) with token refresh persistence.
2. Implement pure-OkHttp REST connectors behind `SyncDestination`: **`GoogleDriveDestination`** (Drive API v3 resumable upload), **`DropboxDestination`** (API v2 upload/session), and **`OneDriveDestination`** (Microsoft Graph upload session), all unit-tested via `MockWebServer`.
3. Add optional per-destination **AES-256-GCM** client-side envelope encryption (with pure-JVM round-trip unit tests) for untrusted consumer clouds, keeping raw unencrypted ZIPs default for trusted self-hosted `aim-calendar` endpoints.
4. Bump to **`v0.5.0`** and promote.
**Key files:** `.\app\src\main\java\com\example\smsbackuprestore\data\sync\`, `.\app\src\main\java\com\example\smsbackuprestore\data\crypto\`

---

## 3. DETAILED ANALYSIS / BREAKDOWN

### Live Environment & Verified Hardware State (`2026-12-26`)
- **`aim-calendar` Server (`aim-receiver.service`):** Live & running in WSL2 (`0.0.0.0:8765`, `f6c2a54`, `65/65` pytest green, LAN `http://192.168.4.20:8765`, Hyper-V Firewall rule `AIMDeltaReceiver8765` open for `-Profile Any`).
- **Brian's Galaxy S23 (`dev-phone`, `SM_S911U`):**
  - Running **`v0.2.1`** (`ce63f78`), paired via Wireless ADB (`Wireless-ADB`, note port changes if Wireless Debugging toggles).
  - `READ_RESTRICTED_MESSAGES: allow` active; 25 verified bundles landed in `~/aim-calendar/conversations/delta_inbox/dev-phone/` (`1.3 GB` chunked + `17` encrypted 1-on-1 RCS messages from `2026-12-26`). `prod-primary` inbox is 100% untouched.
- **Wife's Business Phone (`prod-primary` — Ready Whenever Brian Requests Cutover):**
  - Target config: `Receiver Base URL = http://192.168.4.20:8765` (or Cloudflare/Tailscale), `Device ID = prod-primary`, `Messages Cutoff = 2026-12-01` (24-day SMS/MMS gap), `Audio Cutoff = 2026-11-09` (46-day TalkerACR gap, skipping 15,000+ already-diarized historical `.amr` files), `Grant All Files`, `Periodic Sync = 1h–3h`, plus optional 1-time `adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow`.

### Explicit Scope Boundaries (Locked by Operator `2026-12-26`)
- **IN SCOPE:** Clean phased execution of Issues #2 (`v0.3.0`), #3 (`v0.4.0`), and #4 (`v0.5.0`) using Emerald Matrix UI components (`AimGlassCard`, `AimMonospacePill`, `AimSectionLabel`, `AimThemeSwatchGrid`, Inter + JetBrains Mono).
- **OUT OF SCOPE:** **"Ask A.I.M."** mobile RAG/chat tab is explicitly deferred as scope creep (`aim-connect` owns the AI terminal/RAG UI). Never re-add `play-services-auth` or Google Play Services SDK dependencies.

---

## 4. IMPLEMENTATION STRATEGY
1. **Align with Operator on Turn 1** (observe **YOLO Restraint Mandate** if Brian opens with a question!). Confirm whether to kick off **Issue #2 (`v0.3.0`)** immediately (`.\aim.ps1 fix 2`) or perform `prod-primary` cutover first.
2. **Strict Atomic GitOps Worktrees (`.\aim.ps1 fix <id>` → `..\..\aim.ps1 promote`):**
   - Never edit Kotlin/Gradle files directly on `main`.
   - Always run `.\gradlew.bat --stop` inside the worktree before `..\..\aim.ps1 promote` so Windows file handles don't block worktree removal.
   - Always copy the freshly built `aim-mobile-backup-v<X.Y.Z>-debug.apk` to root `app/build/outputs/apk/debug/` (removing the old versioned APK) before tearing down the worktree, and if Wireless ADB is connected, offer `adb install -r` straight to Brian's S23.
3. **Pure-JVM TDD + `MockWebServer` First:**
   - Keep storage/serialization/signing/networking logic in pure JVM classes (zero Android Context required in unit tests) and verify with `$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat testDebugUnitTest assembleDebug --console=plain` (0 failures, 0 warnings).

---

## 5. THE CRITICAL TRAPS & WARNINGS
> **⚠️ EPISTEMIC / OPERATIONAL WARNINGS**
> 1. **PRODUCTION ISOLATION (`X-AIM-Device-ID`) IS SACRED:** `aim-calendar` holds live production Daily Notes (`2,093+` notes, `154,612+` LanceDB rows). **NEVER** default `deviceId` to `prod-primary` or push dev tests under production IDs.
> 2. **KEEP `androidx.fragment:fragment-ktx:1.8.6` PINNED:** `biometric:1.1.0` pulls ancient transitive `fragment:1.2.5`, which crashes all Compose `rememberLauncherForActivityResult` launchers with `IllegalArgumentException: Can only use lower 16 bits for requestCode`. Never remove `androidx-fragment-ktx`!
> 3. **KOTLIN NESTED BLOCK COMMENTS (`/*` IN KDOC):** Writing `.props/*.json` inside `/** ... */` opens a nested Kotlin block comment and breaks compilation. Never put `/*` inside KDoc!
> 4. **SINGLE-LINE PILLS & 1-LINE TEXT FIELD LABELS:** Always keep `maxLines = 1, softWrap = false` on `AimMonospacePill`, give sibling `Row` titles `Modifier.weight(1f)`, and keep `OutlinedTextField` floating labels short (1 line) so Samsung One UI font scaling never squishes pills or clips notches.
> 5. **CLOUDFLARE `100 MB` EDGE UPLOAD CAP & `15,000+` `.amr` FLOOD:** Cloudflare Free/Pro rejects `> 100 MB` bodies (`HTTP 413`). Always preserve configurable MMS (`40/80/120 MB`) & Audio (`25/50/100 MB`) chunking plus baseline cutoff dates.
> 6. **WINDOWS WORKTREE GRADLE & POWERSHELL TRAPS:** Always prefix Gradle in worktrees with `$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"`, stop the Gradle daemon (`.\gradlew.bat --stop`) before `promote`, NEVER edit `.kt` files via PowerShell double-quoted here-strings (`@" ... "@`), and NEVER invoke bare `python3` on Windows (`rc=9009` stub — use `.\aim.ps1`).
> 7. **CROSS-OS A-MAIL:** Sending from Windows to WSL2 `tmux` peers requires `wsl bash -lc "amail pulse --agent <target> --json"` after `amail send` (Windows host returns `HOST_MISMATCH` on `--wake`); remind WSL2 peers to **omit `--wake`** when replying to `aim-mobile-backup` (`agy-desktop-sidecar`).

---

## 6. KEY PATHS
- **Project Root:** `<repo-root>`
- **Constitution & Rules:** `.\AGENTS.md`
- **J.O.S.H.U.A. CLI Launcher (Windows):** `.\aim.ps1`
- **Memory Wiki:** `.\memory-wiki\index.md`, `.\memory-wiki\pages\sovereign_roadmap_and_ui_v2.md`, `.\memory-wiki\pages\aim_calendar_wire_contract_v1.md`, `.\memory-wiki\pages\android_storage_and_os_constraints.md`
- **Latest Built APK:** `.\app\build\outputs\apk\debug\aim-mobile-backup-v0.2.1-debug.apk`
- **Gradle & Version Catalog:** `.\app\build.gradle.kts`, `.\gradle\libs.versions.toml`
- **Android Manifest:** `.\app\src\main\AndroidManifest.xml`
- **Models & State:** `.\app\src\main\java\com\example\smsbackuprestore\data\model\DeltaSyncModels.kt`, `.\app\src\main\java\com\example\smsbackuprestore\data\state\WatermarkStore.kt`, `SyncConfigStore.kt`, `DiagnosticLog.kt`
- **Extractors & Archiver:** `.\app\src\main\java\com\example\smsbackuprestore\data\extraction\` (`WatermarkQueryBuilder.kt`, `SmsExtractionEngine.kt`, `MmsExtractionEngine.kt`, `CallLogExtractionEngine.kt`, `TalkerAcrDiffPlanner.kt`, `TalkerAcrSyncEngine.kt`), `.\app\src\main\java\com\example\smsbackuprestore\data\archiver\` (`DeltaXmlSerializer.kt`, `DeltaBundleBuilder.kt`)
- **Transport & Coordinator:** `.\app\src\main\java\com\example\smsbackuprestore\data\sync\` (`AimCalendarSyncEngine.kt`, `DeltaSyncCoordinator.kt`)
- **RCS Role Helper & Worker:** `.\app\src\main\java\com\example\smsbackuprestore\rcs\RcsRoleStubs.kt`, `.\app\src\main\java\com\example\smsbackuprestore\worker\` (`BackupWorker.kt`, `WorkManagerHelper.kt`)
- **Emerald Matrix UI:** `.\app\src\main\java\com\example\smsbackuprestore\ui\theme\Theme.kt`, `.\app\src\main\java\com\example\smsbackuprestore\ui\components\AimComponents.kt`, `.\app\src\main\java\com\example\smsbackuprestore\ui\screens\` (`DashboardScreen.kt`, `SettingsScreen.kt`), `.\app\src\main\java\com\example\smsbackuprestore\ui\viewmodel\BackupViewModel.kt`
- **Unit Test Suite (23/23 passing):** `.\app\src\test\java\com\example\smsbackuprestore\`

---

## 7. THE FULL PICTURE / WHAT COMES AFTER
1. **Milestone `v0.3.0` (Issue #2):** Sync History Ledger + Offline/Repo User Guide (`docs/USER_GUIDE.md`) + `ⓘ` info bubbles + Failure Alert Notifications + Samsung Battery Exemption Check.
2. **Milestone `v0.4.0` (Issue #3):** Pluggable `SyncDestination` core + LAN-to-Remote (Tailscale/Cloudflare) failover + `CF-Access-*` headers + pure-OkHttp WebDAV & S3-Compatible connectors + optional multi-folder custom harvester.
3. **Milestone `v0.5.0` (Issue #4):** Pure-OkHttp OAuth 2.0 PKCE connectors for Google Drive, Dropbox, and OneDrive + optional AES-256-GCM client-side encryption for untrusted clouds.
4. **Production Cutover (`prod-primary`):** Sideload onto Brian's wife's business phone (`Device ID = prod-primary`, `Messages Cutoff = 2026-12-01`, `Audio Cutoff = 2026-11-09`, `READ_RESTRICTED_MESSAGES allow`) to permanently close `aim-calendar`'s `2026-12-02` SMS/MMS and `2026-11-10` TalkerACR audio gaps.
5. **Parent Repo Cleanup (`Ad-Free SMS Backup & Restore`):** Close/migrate parent Issue #24 pointing to `aim-mobile-backup` once Brian is ready.

---

## 8. OPERATOR PREFERENCES
- **Direct, concise, zero fluff.** Lead with actions/findings; end every response in `aim-mobile-backup` with the `🔊` Spoken Summary block mandated in `AGENTS.md` §1 (1–2 sentences for routine updates; expanded when explaining options/architecture).
- **YOLO Restraint Mandate:** When Brian asks a question or discusses architecture, answer and **STOP**—never modify files or dispatch peers unprompted.
- **No Feature Slap-On:** Keep UI clean, tabbed, and aligned with `aim-connect` V4 Emerald Matrix (`Inter` + `JetBrains Mono`, 4 themes, contextual `ⓘ` explanations instead of cluttered walls of text).
- **Strict GitOps + Empirical TDD:** Every code/config change goes through a GitHub issue + `workspace/` worktree (`.\aim.ps1 fix <id>` → `.\gradlew.bat testDebugUnitTest assembleDebug` → `..\..\aim.ps1 promote`) with surgical `git add <file>` staging (`memory-wiki/` and `HANDOFF.md` commit directly to `main`).
- **Wireless ADB Installs:** Brian's S23 supports Wireless Debugging — once paired, push new versioned APKs directly via `adb install -r` so he doesn't have to copy APKs over USB.

---

## 9. IMMEDIATE NEXT STEPS
1. Run `.\aim.ps1 doctor`, `git status -sb`, and `gh issue list` to verify clean `main` (`ce63f78` + handoff commit) and Issues #2, #3, #4 open.
2. Read `memory-wiki/pages/sovereign_roadmap_and_ui_v2.md` and `gh issue view 2`.
3. Confirm with Operator Brian (respecting YOLO Restraint if he asks a question!) whether to launch immediately into **Issue #2 (`.\aim.ps1 fix 2`, `v0.3.0`)** — Sync History Ledger, Built-In User Guide + `docs/USER_GUIDE.md` + `ⓘ` info bubbles, failure alerts, and Samsung battery check — and then continue sequentially through **Issue #3 (`v0.4.0`)** and **Issue #4 (`v0.5.0`)**.
