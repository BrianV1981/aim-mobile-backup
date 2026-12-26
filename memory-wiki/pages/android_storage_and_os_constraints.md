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

## 3. Background `WorkManager`, `ROLE_SMS`, and RCS (`bugle_db`)

- **Background `WorkManager` Runs Without `ROLE_SMS`:**
  - Google Messages remains the user's daily Default SMS App. Background `WorkManager` executes using standard `READ_SMS` + `READ_CALL_LOG` runtime permissions.
  - Standard SMS, MMS (including customer job photos/videos), and Call Logs extract silently in the background.
- **Android 13+ Sideloaded "Restricted Settings" One-Time Step:**
  - When sideloading `aim-mobile-backup.apk` on Android 13/14/15, the user may need to visit **Settings -> Apps -> A.I.M. Mobile Backup -> ⋮ -> Allow restricted settings** once so `READ_SMS` and `READ_CALL_LOG` runtime grants succeed cleanly.
- **RCS (`bugle_db`) Reality:**
  - Modern E2EE RCS ("blue bubble") messages that Google Messages does not mirror into `content://mms` reside inside `/data/data/com.google.android.apps.messaging/databases/bugle_db`, which is inaccessible on unrooted Android. Mirrored legacy RCS/MMS entries in `content://mms` are captured automatically by `MmsExtractionEngine`.

---

## 4. Windows Host Gradle & Worktree SDK Note (`ANDROID_HOME`)

- On Windows 10/11 hosts, the standard Android SDK resides at `$env:LOCALAPPDATA\Android\Sdk`, configured in the root gitignored `local.properties`.
- **Worktree Tip:** Because `git worktree add workspace/issue-<id>` checks out tracked files only (excluding gitignored `local.properties`), always set `$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"` in your PowerShell command before invoking `.\gradlew.bat` inside a `workspace/issue-*` worktree!

---

## 5. Windows PowerShell Kotlin Editing Trap (CRITICAL)

- In September 2026, a previous session corrupted `RestoreOrchestrator.kt` and `DashboardScreen.kt` by writing Kotlin code through PowerShell double-quoted here-strings (`@" ... "@`), which evaluated Kotlin string templates like `"${address}-${date}"` into literal `"-"`.
- **Rule:** NEVER write or modify `.kt` / `.kts` files via PowerShell double-quoted strings. Always use native file tools (`write_file` / `edit_file`) or single-quoted PowerShell literals (`'@ ... @'`).

See also: [architecture_and_origin.md](architecture_and_origin.md) and [aim_calendar_wire_contract_v1.md](aim_calendar_wire_contract_v1.md).
