# Architecture, Origin & Inherited Codebase Audit

## 1. Why `aim-mobile-backup` Exists (The Product Split)

Originally, Issue #24 (*A.I.M. Delta Sync — Direct Tailscale/LAN Incremental Push*) was opened inside `BrianV1981/Ad-Free-SMS-Backup-Restore`. On **2026-12-26**, Operator Brian decided to split `aim-mobile-backup` into its own dedicated MIT-licensed A.I.M. Ecosystem repository seeded from that codebase:

1. **Google Play Store Policy Isolation:** `Ad-Free SMS Backup & Restore` (GPLv3) targets public Google Play Store release as a consumer SyncTech replacement. Google Play manually audits apps requesting `READ_SMS` and `READ_CALL_LOG` and rejects apps that bundle third-party call-recording exfiltration (`TalkerACR/*.amr`) or private RAG UIs (`"Ask A.I.M."`).
2. **Sovereign Freedom (`aim-mobile-backup`, MIT):** Because `aim-mobile-backup` (`com.aim.mobilebackup`) is sideloaded / GitHub-distributed and never submitted to Google Play:
   - It can freely access `TalkerACR/All/*.amr` and `.props/*.json` via Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`) or `MANAGE_EXTERNAL_STORAGE`.
   - It can strip out Google Play Services, Google Sign-In, Google Drive OAuth (`SHA-1` cert setup), and consumer SMS-restore complexity.
   - Its distinct `applicationId = "com.aim.mobilebackup"` allows side-by-side installation alongside `Ad-Free SMS Backup & Restore` on the same handset.

---

## 2. Live Bottleneck in `aim-calendar` Being Solved

As reported by the live `aim-calendar` agent over A-Mail (`thr_df59dce21ea7` on `2026-12-26`):
- **Call Logs:** Current through `2026-12-25` (~600 KB XML files still sync via Drive/`rclone`).
- **SMS & MMS:** **Stalled at `2026-12-02` (24+ days behind)** because cumulative monolithic XML exports (`11–12+ GB` with Base64 media) stall uploads and previously caused `204 GB` of raw server disk bloat (`CAL-012`).
- **TalkerACR Audio:** **Stalled at `2026-11-10` (46+ days behind)** because TalkerACR paywalls its built-in Google Drive sync (`gdrive:TalkerACR/All` does not exist on Drive). All `11,622` Golden calls up to Nov 10 are already diarized (`large-v3 + pyannote`) and vectorized in LanceDB (`talker_cartridge.lance`), waiting on new `.amr` files.

`aim-mobile-backup` solves all three permanently by shipping `< 5–30 MB/day` incremental binary-media ZIP bundles directly over LAN/Tailscale to `aim-calendar:8765` (see [aim_calendar_wire_contract_v1.md](aim_calendar_wire_contract_v1.md)).

---

## 3. Forensic Audit of the Seeded Kotlin Codebase

The codebase was seeded from `Ad-Free SMS Backup & Restore @ c5eb5b1` (`compileSdk = 36`, `minSdk = 24`, JVM 17, Compose Material 3).

### Reusable Modules (Keep & Evolve for Delta Sync)
- `data/extraction/SmsExtractionEngine.kt` — Streams `Telephony.Sms.CONTENT_URI` via Kotlin `Flow<SmsMessage>`. Currently queries full history (`selection = null`); needs watermark filtering (`date > ?`).
- `data/extraction/MmsExtractionEngine.kt` — Streams `Telephony.Mms.CONTENT_URI`, resolves `content://mms/<id>/addr` and `content://mms/part`, and normalizes second-vs-millisecond timestamps. Needs watermark filtering (`date > ?` in **seconds** on `Telephony.Mms.DATE` — verify unit normalization!) and raw binary attachment streaming instead of Base64 XML embedding.
- `data/extraction/CallLogExtractionEngine.kt` — Streams `CallLog.Calls.CONTENT_URI`. Needs watermark filtering (`date > ?` in ms).
- `data/extraction/ContactsExtractionEngine.kt` — Streams multi-vCard contacts (`contacts.vcf`). Optional periodic snapshot inclusion.
- `data/archiver/BackupArchiver.kt` & `BackupOrchestrator.kt` — Streaming `Zip4j` `ZipOutputStream` wrapper. Needs refactoring to emit the v1 Delta ZIP layout (`manifest.json`, `sms/sms_delta.xml`, `calls/calls_delta.xml`, `media/<filename>`, `audio/TalkerACR/All/...`).
- `data/sync/AimConnectSyncEngine.kt` — `OkHttp` client (`4.12.0`). Currently sends `MultipartBody` to `/api/upload?path=...` with `Aim-Connect-Webhook-Secret`. Needs upgrading to stream raw `application/zip` to `POST /api/v1/delta` with SHA-256 receipt verification.
- `worker/WorkManagerHelper.kt` — Enqueues periodic `WorkManager` jobs with `NetworkType.UNMETERED` / `CONNECTED` and `requiresCharging` constraints.

### Legacy Consumer Baggage & Inherited Bugs (Prune or Replace)
1. **Google Drive & Play Services Coupling:**
   - `app/build.gradle.kts` still pulls `play-services-auth`, `google-api-client-android`, and `google-api-services-drive`.
   - `worker/BackupWorker.kt` (lines 24–28) **immediately fails** (`Result.failure()`) if `GoogleSignIn.getLastSignedInAccount()` is `null`, and hardcodes `"default_password"` on line 48!
   - `ui/screens/SettingsScreen.kt` (line 244) disables the "Scheduled Backups" toggle unless `driveSyncEnabled == true`!
   - **Action:** Remove Google Drive / Google Sign-In dependencies and `DriveSyncEngine.kt` (or isolate completely) so `aim-mobile-backup` runs 100% standalone over LAN/Tailscale without Google Play Services auth.
2. **Broken Consumer Restore & Unwired Dialogs (Inherited from Sep 2026 PowerShell Bug):**
   - `data/archiver/RestoreOrchestrator.kt` (lines 80 & 103) has `val hash = "-"` hardcoded because an earlier agent used double-quoted PowerShell strings that stripped `${address}-${date}`. Since `aim-mobile-backup` is a **zero-deletion read-only shipper** (not an SMS restorer), `RestoreOrchestrator.kt`, the Restore bottom sheet, and the 4 `ROLE_SMS` dummy manifest components (`DummySmsReceiver`, `DummyMmsReceiver`, `DummySmsSendService`, `DummyComposeSmsActivity`) can be stripped cleanly unless the Operator explicitly wants an optional manual `ROLE_SMS` full-access trigger.
   - `ui/screens/DashboardScreen.kt` (lines 122 & 128) has stripped string interpolations (`"Ready to backup  messages..."`) and should be redesigned into a purpose-built **A.I.M. Delta Sync Telemetry Dashboard** showing connection health (`GET /api/v1/health`), per-stream watermark horizons, pending delta counts, last bundle SHA-256 receipt, and a `"Sync Delta Now"` trigger.
3. **Missing Unit Tests:**
   - `app/src/test/.../MainScreenViewModelTest.kt` is only an unused template stub. All new delta cursors, manifest builders, SHA-256 verifiers, and two-phase watermark state machines must have real JUnit + `kotlinx-coroutines-test` (+ `MockWebServer`) coverage per `AGENTS.md` §3.

See also: [android_storage_and_os_constraints.md](android_storage_and_os_constraints.md).
