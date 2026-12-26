# Android 14/15 Storage, Permissions & Tooling Constraints

## 1. Reading `TalkerACR/All/*.amr` + `.props/*.json` on Android 13/14/15 (Stream 4)

- **The OS Trap:** On Android 11–15, Scoped Storage prevents standard media permissions (`READ_MEDIA_AUDIO`) from seeing non-media sidecar files like `TalkerACR/All/.props/<call>.json` (and hidden dot-directories like `.props/`) created by another app.
- **Locked-In Dual-Mode Strategy (Fast Path + Custom Fallback):**
  1. **Primary Fast Path (`MANAGE_EXTERNAL_STORAGE`):** Because `aim-mobile-backup` is MIT-licensed and sideloaded (never distributed on Google Play), declare `<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" />` (`Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`). Once granted, auto-detect `/storage/emulated/0/TalkerACR/All` (`Environment.getExternalStorageDirectory()`) and scan `15,000+` `.amr` + `.props/*.json` files via native `java.io.File` in `< 50 ms` with zero folder-picker friction.
  2. **Optional Custom Override (`ACTION_OPEN_DOCUMENT_TREE` SAF Fallback):** Provide an optional *"Choose Custom Audio Folder"* override in Settings using `ActivityResultContracts.OpenDocumentTree()` + `takePersistableUriPermission()` and direct `DocumentsContract.buildChildDocumentsUriUsingTree(...)` cursor queries (never `DocumentFile.listFiles()`, which stalls over IPC on 15,000+ files). This covers microSD cards or non-standard recorder directories cleanly.
- **Catch-Up Batch Sizing Guard:**
  - Because `aim-calendar`'s audio horizon is `2026-11-10` while the phone holds `15,000+` historical `.amr` files, `TalkerAcrSyncEngine` MUST support:
    1. An optional **"Initial Audio Cutoff Timestamp / Baseline Date"** setting (e.g., `2026-11-09`) OR pre-seeding `synced_audio_manifest.json` so it does not re-upload all 15,000 historical `.amr` files from 2023–2026 on Day 1!
    2. A **per-bundle max chunk cap** (e.g., max `50–100 MB` or `200` audio files per delta ZIP, looping until caught up) so individual `POST /api/v1/delta` requests never hit `HTTP 413` (`> 250 MB`).

---

## 2. `Telephony.Mms.DATE` Seconds vs. Milliseconds Trap

- In Android's `Telephony` provider:
  - `Telephony.Sms.DATE` and `CallLog.Calls.DATE` are stored in **milliseconds** (`13-digit` epoch, e.g., `1766750400000`).
  - `Telephony.Mms.DATE` is stored by Android AOSP in **seconds** (`10-digit` epoch, e.g., `1766750400`)!
- Look at `MmsExtractionEngine.kt` line 55: it normalizes emitted `MmsMessage.date` to milliseconds in Kotlin (`if (date < 10000000000L) date * 1000L else date`), **but SQL `WHERE` clauses against `content://mms` compare against the raw SQLite column (seconds)!**
- **Mandatory Guard:** When querying `content://mms` with a watermark, query securely against both scales or pass seconds (`WHERE date > ?` using `mmsWatermarkSec - 300`), and cover this exact unit boundary with unit tests!

---

## 3. Background `WorkManager`, `ROLE_SMS`, and Restricted RCS (`READ_RESTRICTED_MESSAGES`)

- **Background `WorkManager` Runs Without `ROLE_SMS`:**
  - Google Messages remains the user's daily Default SMS App. Background `WorkManager` executes using standard `READ_SMS` + `READ_CALL_LOG` runtime permissions.
  - Standard SMS, MMS (including customer job photos/videos), and Call Logs extract silently in the background.
- **Android 13+ Sideloaded "Restricted Settings" One-Time Step:**
  - When sideloading `aim-mobile-backup.apk` on Android 13/14/15, the user may need to visit **Settings -> Apps -> A.I.M. Mobile Backup -> ⋮ -> Allow restricted settings** once so `READ_SMS` and `READ_CALL_LOG` runtime grants succeed cleanly.
- **Encrypted Google Messages RCS (`READ_RESTRICTED_MESSAGES` — Empirically Proven `2026-12-26`!):**
  - Contrary to earlier assumptions, Google Messages **does** mirror 1-on-1 encrypted RCS chats into Android's shared database (`content://mms`), **but** Android 14/15+ flags them as `RESTRICTED`, silently hiding them from standard `READ_SMS`.
  - **Solution A (Gold Standard — Silent Background Sync, Zero Root):** Run once over USB or Wireless ADB:
    ```bash
    adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow
    ```
    Verified live on Brian's Samsung Galaxy S23 (`SM_S911U`) on `2026-12-26`: flipped `rejectTime=+19m45s` to `allow`, immediately unlocking 17 incoming & outgoing 1-on-1 RCS texts from today while keeping Google Messages default and RCS ON!
  - **Solution B (No-PC Fallback — Optional Manual `ROLE_SMS` Switch):** Exposed cleanly in Settings → Streams (*Option A · Temporary Default SMS Switch*), backed by minimal no-op `RcsRoleStubs.kt` + an automatic amber Dashboard banner reminding the user to restore Google Messages in 1 tap.

---

## 4. Critical Platform & Networking Gotchas (Empirically Caught `2026-12-26`)

- **AndroidX Fragment 16-Bit `requestCode` Crash (`biometric:1.1.0` Trap):**
  - `androidx.biometric:biometric:1.1.0` pulls transitive `androidx.fragment:fragment:1.2.5`, whose `FragmentActivity.checkForValidRequestCode` crashes every Compose `rememberLauncherForActivityResult` (`activity-compose:1.13.0` uses 32-bit request codes) with `IllegalArgumentException: Can only use lower 16 bits for requestCode`.
  - **Permanent Fix (`9d6a4a6`):** Explicitly pin `androidx.fragment:fragment-ktx:1.8.6` in `gradle/libs.versions.toml` and `app/build.gradle.kts`.
- **Day-1 `1.3 GB` MMS Flood & Cloudflare `100 MB` Cap:**
  - Initial full-history MMS media easily exceeds `aim-calendar`'s `250 MB` (`HTTP 413`) guard and Cloudflare Free/Pro's `100 MB` edge upload cap.
  - **Permanent Fix (`19c39ff`):** `DeltaBundleBuilder` enforces per-ZIP `maxMmsMediaBatchBytes` (default `80 MB`; `40 MB` recommended for Cloudflare Tunnel) with sequential oldest-first catch-up plus an optional `Messages Cutoff (YYYY-MM-DD)`.
- **WSL2 Mirrored Networking Hyper-V Firewall (Windows 11):**
  - Even with `networkingMode=mirrored` in `%USERPROFILE%\.wslconfig`, Windows Hyper-V Firewall drops inbound LAN traffic to WSL2 `:8765` until an elevated `New-NetFirewallHyperVRule` with `-VMCreatorId '{40E0AC32-46A5-438A-A0B2-2B479E8F2E90}' -Profile Any -LocalPorts 8765 -Action Allow` is added.
- **Kotlin Nested Block Comment Gotcha:**
  - Kotlin parses nested `/*` inside KDoc (`/** ... .props/*.json ... */` opens a nested comment!). Never write `/*` inside KDoc comments.

---

## 5. Windows Host Gradle & Worktree SDK Note (`ANDROID_HOME`)

- On Windows 10/11 hosts, the standard Android SDK resides at `$env:LOCALAPPDATA\Android\Sdk`, configured in the root gitignored `local.properties`.
- **Worktree Tip:** Because `git worktree add workspace/issue-<id>` checks out tracked files only (excluding gitignored `local.properties`), always set `$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"` in your PowerShell command before invoking `.\gradlew.bat` inside a `workspace/issue-*` worktree, and run `.\gradlew.bat --stop` before `..\..\aim.ps1 promote` so Windows doesn't lock the worktree directory!

---

## 6. Windows PowerShell Kotlin Editing Trap (CRITICAL)

- In September 2026, a previous session corrupted `RestoreOrchestrator.kt` and `DashboardScreen.kt` by writing Kotlin code through PowerShell double-quoted here-strings (`@" ... "@`), which evaluated Kotlin string templates like `"${address}-${date}"` into literal `"-"`.
- **Rule:** NEVER write or modify `.kt` / `.kts` files via PowerShell double-quoted strings. Always use native file tools (`write_file` / `edit_file`) or single-quoted PowerShell literals (`'@ ... @'`).

See also: [architecture_and_origin.md](architecture_and_origin.md) and [aim_calendar_wire_contract_v1.md](aim_calendar_wire_contract_v1.md).
