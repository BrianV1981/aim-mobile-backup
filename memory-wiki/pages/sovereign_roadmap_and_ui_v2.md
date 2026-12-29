# Sovereign Roadmap, Emerald Matrix UI & Empirical Verification (`v0.1.0 → v0.7.2`)

> **Updated:** 2026-12-28 (Session `565638c0`)

---

## 1. Live End-to-End Verification on Samsung Galaxy S23 (`dev-phone`)

On **2026-12-26**, `aim-mobile-backup` (`v0.1.0 → v0.2.1`, `ce63f78`, `23/23` unit tests green, 0 Kotlin warnings) was verified live over Home Wi-Fi against `aim-calendar`'s live systemd receiver (`aim-receiver.service` on `192.168.4.20:8765`, `f6c2a54`, `65/65` pytest green):

- **Health Check:** `GET http://192.168.4.20:8765/api/v1/health` → `200 OK` (`aim-calendar-receiver v1.0`, `20 ms` latency).
- **Large History Chunking (`v0.1.3`):** First sync discovered `1.30 GB` of real handset MMS media (which tripped the receiver's `250 MB` `HTTP 413` guard as designed, keeping watermarks untouched). Adding `80 MB` per-ZIP MMS media chunking + `Messages & Calls Cutoff Date` cleanly streamed **16 chronological bundles (`1.3 GB`)** carrying `397` SMS, `10,684` MMS, `1,398` raw binary `media/` attachments (`has_base64=False`, validated via Python `xml.etree.ElementTree.fromstring`), and `2,002` Call Logs with zero OOMs and zero `prod-primary` pollution.
- **Zero-Byte Idle Steady-State (`v0.1.4`):** Confirmed via rapid spam-tap stress test — when nothing is newer than stored watermarks and no new audio exists, the app deletes staging temps locally, sends **0 bytes / 0 server files**, and displays **"All 4 streams are up to date."**
- **Temp File Cleanup:** Every scratch XML part and staging `.zip` inside `cacheDir/aim_delta_staging/` is deleted immediately inside `finally` blocks regardless of success/failure (~`2 KB` net app state left on device).
- **Encrypted RCS Unlock Breakthrough (`v0.2.0`):** Granting `adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow` (paired over Wireless ADB at `Wireless-ADB`) flipped Android's previously rejected restricted-message app-op (`rejectTime=+19m45s`) to `allow`, immediately pulling **36 encrypted RCS/MMS messages (including 17 1-on-1 incoming & outgoing RCS texts with `5550109999` from `2026-12-26`)** into Batch #25 (`380.6 KB`) while keeping Google Messages as default and RCS enabled!

---

## 2. `aim-connect` V4 Emerald Matrix UI Design System (`v0.2.0 → v0.2.1`)

Ported directly from `~/aim-connect/frontend/src/App.css` (`v0.2.0` / `v0.2.1`, `ce63f78`):
- **4 Switchable Semantic Themes (`ui/theme/Theme.kt`):**
  - **Emerald** (default): `#050505` onyx canvas, `#0D1110` hairline cards, `#00FFA3` neon mint primary CTA (`#030705` text), `#00B8FF` cyber cyan secondary, 40dp architectural grid + top radial aurora.
  - **OLED Black:** `#000000` pure black + `#00FFA3`.
  - **Clinical Light:** `#F8FAFC` slate + `#047857` forest.
  - **Tactical Navy:** `#050A14` navy + `#FF5722` ember + `#38BDF8` sky.
- **Offline Typography:** Bundled `Inter` and `JetBrains Mono` variable `.ttf` fonts under `app/src/main/res/font/` (zero Google Play Services dependency).
- **Layout Architecture:**
  - **Dashboard Cockpit:** Sticky dark-glass bottom `Sync Delta Now` bar (`navigationBarsPadding()`), pulsing LED status pill, color-coded `Device ID` pill (`dev-phone` cyan vs `prod-primary` emerald), 2×2 stream horizon grid, recessed SHA-256 integrity console, and automatic amber safety banner if temporary `ROLE_SMS` is active.
  - **4-Tab Settings Rail:** `Receiver | Streams | Schedule | System` with 2×2 visual theme swatch grid (`AimThemeSwatchGrid`) and dual Restricted RCS unlock options (Option A temporary `ROLE_SMS` prompt + Option B 1-tap copyable ADB command).

---

## 3. Locked Product Vision & Phased GitHub Roadmap (2026-12-26)

Operator Brian locked in the following strategic direction — **no feature slap-on; clean, modular, phased execution**:

1. **Explicitly Deferred (Scope Creep Guard):**
   - **"Ask A.I.M." RAG chat tab** is dropped from `aim-mobile-backup` (`aim-connect` already owns the mobile AI terminal/RAG UI).
2. **Do-It-All Open-Source Juggernaut via Pluggable `SyncDestination` (Zero Play Services Bloat):**
   - Support BOTH self-hosted endpoints (LAN, Tailscale, Cloudflare Tunnel, WebDAV, S3) AND consumer clouds (**Google Drive, Dropbox, OneDrive**) behind one clean `SyncDestination` abstraction using **pure OkHttp REST + OAuth 2.0 PKCE** (zero `play-services-auth` / `google-api-services-drive` jars; works on de-Googled / GrapheneOS devices!).
3. **Cloudflare Tunnel Guidance (`100 MB` Cap):**
   - App already works over `https://` with any custom domain behind Cloudflare Tunnel. Because Cloudflare Free/Pro enforces a `100 MB` max upload body (`HTTP 413`), users should set `Max MMS Media = 40 MB` and `Max Audio Batch = 25–50 MB` (documented in Issue #2's User Guide + `ⓘ` info bubbles).
4. **Phased Issue Queue — ALL COMPLETED (`v0.3.0 → v0.5.0`, `49/49` unit tests green, `0` warnings):**
   - **Issue #2 (`v0.3.0`, `58897dc` — Clarity, Auditability & Reliability):** Atomic 200-entry `SyncHistoryStore` (`sync_history.json`) + `SyncHistoryScreen`, `docs/USER_GUIDE.md` + offline `UserGuideScreen` + contextual `AimInfoBubble` `ⓘ` popups, failure-only local alerts (`SyncNotificationHelper`, `POST_NOTIFICATIONS`), and 1-tap `PowerManager` battery optimization exemption check (`BatteryOptimizationHelper`).
   - **Issue #5 (`v0.3.1`, `ed0e0a8` — Custom Schedule & Instant Event-Driven Auto-Sync):** Operator-requested arbitrary custom periodic intervals (`≥ 15 min` up to 7 days) + optional 24h `HH:mm` preferred start time (`ScheduleDelayCalculator`) AND OS-backed `WorkManager` `ContentUriTrigger` watching `Telephony.Sms`, `Telephony.Mms`, and `CallLog.Calls` with configurable `15s`/`30s`/`60s` settle debounce (letting TalkerACR finalize `.amr`/`.props`), self-re-arming `BackupWorker`, `SyncExecutionLock` mutex, and `INSTANT` ledger badge.
   - **Issue #3 (`v0.4.0`, `46b678e` — Pluggable Destinations Core):** `SyncDestination` interface + `SyncDestinationFactory`, `AimHttpDestination` (4s LAN connect timeout → automatic Tailscale/Cloudflare failover + `CF-Access-Client-Id`/`Secret` headers), pure-OkHttp `WebDavDestination` (`OPTIONS`/`PROPFIND` + `MKCOL` + `PUT`), and pure-OkHttp `S3CompatibleDestination` + `AwsSigV4Signer` (`AWS4-HMAC-SHA256` with exact `x-amz-content-sha256`).
   - **Issue #4 (`v0.5.0`, `6e328f6` — Pure-REST Cloud PKCE Connectors + Optional Encryption):** Zero-Play-Services RFC 7636 OAuth 2.0 PKCE engine (`OAuthPkceEngine`, `OAuthTokenStore`, `OAuthCallbackHandler`, deep link `com.aim.mobilebackup://oauth2redirect`), pure-OkHttp `GoogleDriveDestination` (Drive v3 resumable), `DropboxDestination` (v2 single + chunked `upload_session`), `OneDriveDestination` (Graph AppFolder `createUploadSession`), and optional streaming `BundleEncryptor` (`AIMENC1`, PBKDF2-HMAC-SHA256 210k + AES-256-GCM `.zip.aimenc`).

---

## 4. Universal Audio Source Hub, Brand Unification, Tactile Matrix UI & CI (`v0.5.4 → v0.5.8`)

All completed, promoted, and live-verified on Brian's S23 (`dev-phone`) with `61/61` pure-JVM unit tests passing (`0` Kotlin warnings) and GitHub Actions CI green:

- **Issue #10 (`v0.5.4`, `9e34b6c` — A.I.M. Recorder Integration):** Added `Documents/AIMRecorder/All` discovery, byte-for-byte Schema v2 `.props/<stem>.json` sidecar preservation, and exported `AimRecorderBroadcastReceiver` (`com.aim.recorder.ACTION_RECORDING_FINALIZED` → 3s-debounced `WorkManager` `aim_delta_sync_recorder_handshake`). Verified `aim-calendar/core/ingest_receiver.py:341` unpacks `audio/TalkerACR/All` verbatim (`shutil.copy2`), so kept `ZIP_AUDIO_PREFIX = "audio/TalkerACR/All"` for zero-downtime Delta ZIP v1 compatibility (noting `aim-calendar`'s `batch_diarize.py`/`batch_ingest.py` still filter `.amr` only for future follow-up). Live-verified on `dev-phone`: `delta_dev-phone_20261228T174857Z.zip` (`1.31 MB`) captured all 4 `.m4a` + v2 `.props` files alongside TalkerACR `.amr` recordings, and a live handshake broadcast confirmed 0-byte deduplication.
- **Issue #11 (`v0.5.5`, `a000674` — Universal Audio Source Hub):** Replaced the hardcoded TalkerACR scanner with pure-JVM `AudioSourceRegistry` supporting **A.I.M. Recorder**, **Talker ACR**, **Cube ACR**, **Samsung Call Recorder**, **ACR Phone (NLL)**, **Stock / Voice Recorder**, and **Custom SAF** with per-recorder ON/OFF toggles, live file-count detection rows, collapsed `"More Supported Recorders"` drawer, dynamic Dashboard Stream 4 title (`A.I.M. RECORDER`, `TALKER ACR`, `2 RECORDERS`), and `aim_recorder`-gated broadcast handshake. Seamless migration via shared `synced_audio_manifest.json`.
- **Issue #12 (`v0.5.6`, `13151c3` — A.I.M. Brand Adaptive Icon):** Replaced inherited legacy `Ad-Free` bitmaps with a cohesive A.I.M. Emerald Matrix adaptive icon (`mipmap-anydpi-v26/ic_launcher*.xml`, Obsidian `#050505` matrix grid + `#00FFA3` Sovereign Vault Shield & delta arrow + `#00B8FF` flanking stream bars matching `A.I.M. Recorder`, plus monochrome & all `mipmap-*` WebP densities).
- **Issue #13 (`v0.5.7`, `abc7ac5` — `aim-grammar` 6-Theme & Brand Unification):** Ported all **6 canonical `aim-grammar` color schemes** (`Emerald Matrix`, `Pure OLED Black`, `Daylight Crisp`, `Classic AIM Navy`, `Cyber Amethyst`, `Tactical Amber`), exact `AimMatrixScramble.kt` (`01ABCDEF/>_#$%&*+=?AIM`, `22ms` tick, `0.62f` step), `"Own your stack. Don't rent a seat."` Sovereign Hero Banner (`AimSovereignHeroCard`), and golden `#FBBF24` **Buy Me a Coffee** (`buymeacoffee.com/brianv1981`) + `[ GITHUB ]` + `[ ECOSYSTEM ]` support card (`AimCoffeeSupportCard`). Synced via A-Mail (`thr_ce104e4ca090`) to `aim-recorder` (`v0.3.1` @ `d27723f`).
- **Issue #14 (`1299d0f` — GitHub Actions CI for `aim-ecosystem#5`):** Added `.github/workflows/ci.yml` (JDK 17, Gradle 9.1.0 cache, `./gradlew testDebugUnitTest assembleDebug`) + `gradlew` `100755` bit; verified green on `main` (Run `52357190776`, `4m10s`) and closed loop with `aim-joshua` (`thr_4b9887593ab6`).
- **Issue #15 (`v0.5.8`, `6632236` — Press-Any-Button Matrix Scramble & No-Wrap Controls):** Adopted `aim-recorder`'s tactile Matrix UI overhaul (`thr_d594b315b367`): `BUTTON_STEP = 1.05f`, root `LocalMatrixScramblePulse` + `LocalMatrixScrambleTick` in `MainActivity.kt`, reusable `AimMatrixButton`, `AimMatrixOutlinedButton`, and `AimMatrixChip` (`softWrap = false`, `maxLines = 1`, explicit `PaddingValues`) wired across every screen so every button/chip/tab/switch/swatch scrambles on press and ripples the TopAppBar wordmark in sync.
- **Production Cutover (`prod-primary`) & Ecosystem Consolidation:**
  - Primary production Galaxy S23 (`prod-primary`) cleared `36.80 GB` of legacy `com.riteshsahu.SMSBackupRestore` bloat, installed `aim-mobile-backup`, and is actively shipping isolated production deltas into `~/aim-calendar/conversations/delta_inbox/prod-primary/`.
  - Cross-linked consolidation roadmap: `BrianV1981/aim-mobile-backup#9` (`v0.6.0` Sovereign Restore Engine) ↔ `BrianV1981/Ad-Free-SMS-Backup-Restore#25` (retire legacy repo once Restore lands).
  - Scaffolded sibling workspaces `../aim-recorder` (`AAC-LC .m4a @ 48 kbps`, now live & unified on `dev-phone`) and `../aim-vault` (harness-agnostic Zero-Trust Agentic Secret Broker).

---

## 5. Sovereign Restore Engine (`v0.6.0`, Issue #9 Closed) & `.m4a` Pipeline Verification

- **Issue #9 (`v0.6.0`, `d7d39ab`, `65/65` unit tests green across 18 suites, `0` warnings):**
  - Built pure-JVM streaming **`DeltaBundleReader`** (`AIMENC1` AES-256-GCM magic detection + streaming decryption, hardened SAX parsing for `sms_delta.xml` / `calls_delta.xml`, zip-slip path rejection, manifest-less fallback) and **`RestoreDeduplicationPolicy`** (normalized E.164/local phone matching + dual-scale sec/ms MMS fingerprinting) + **`RestoreEngine`**.
  - Built strictly additive **`AndroidHandsetRestoreTarget`** (Zero-Deletion Handset Policy: duplicate-safe SMS/MMS/Call Log insertion, streaming raw binary MMS parts directly into `ContentResolver.openOutputStream`, and non-destructive audio extraction into `Documents/AIMRestoredAudio/<bundle_id>/`).
  - Built 6-theme unified **`RestoreScreen`** & **`RestoreViewModel`** (1-tap SAF `.zip`/`.aimenc` picker, passphrase unlock + `"Use Saved Key"`, 4-stream toggles, temporary `ROLE_SMS` & `WRITE_CALL_LOG` guards with post-restore Default Messenger banner, live progress + receipt console), accessible from Dashboard and Settings → System, plus updated `docs/USER_GUIDE.md` and `UserGuideScreen.kt`.
  - Installed `aim-mobile-backup-v0.6.0-debug.apk` (`versionCode=20`) on Brian's S23 (`dev-phone` over Wireless ADB).
- **`aim-calendar` `.m4a`/`.ogg` Ingestion Already Live:** Verified empirically that `aim-calendar` shipped `ecc019d` (`Closes #44`) with `SUPPORTED_AUDIO_EXTENSIONS = (".amr", ".m4a", ".ogg")` + Schema v2 `.props` bookmarks/notes across `core/ingest_receiver.py`, `core/batch_diarize.py`, and `core/batch_ingest.py`, and `aim-receiver.service` is live and serving `200 OK` on `/api/v1/health`.
- **`prod-primary` (`Wireless-ADB`) Upgrade:** Ready to push `v0.7.0` as soon as the primary production S23 reconnects to Home Wi-Fi with Wireless Debugging active (was offline on LAN during the rollout).
- **Issue #16 (`v0.6.1`, `b1f573d`, `66/66` unit tests green, `0` warnings):** Added `aim-recorder v0.5.0` Schema v2.1 support — lossless `.flac` audio discovery and paired `.props/media/<stem>_<offset_ms>.jpg` bookmark photo attachments across both Native Fast Path and SAF `DocumentsContract`, streamed into `audio/TalkerACR/All/.props/media/` and extracted non-destructively by `DeltaBundleReader`.
- **Issue #17 (`v0.7.0`, `a1d659a`, `68/68` unit tests green across 19 suites, `0` warnings):** Upgraded Sovereign Restore to **Server & Cloud-First Chronological Multi-Bundle Pull** across all 6 `SyncDestination`s (`AimHttpDestination` LAN→Remote failover, `WebDavDestination`, `S3CompatibleDestination`, `GoogleDriveDestination`, `DropboxDestination`, `OneDriveDestination`) + `RemoteRestoreCoordinator` (streams oldest→newest 1 bundle at a time, verifies SHA-256, deletes temp file immediately, deduplicates across overlapping deltas, keeps Offline Local File as secondary fallback). Coordinated Wire Contract v1.1 (`GET /api/v1/bundles?device_id=<slug>` & `GET /api/v1/bundles/<device_id>/<file_name>`) with `aim-calendar` via A-Mail (`thr_b416c8fc9e55`, landed at `8571d57` and live on `:8765`). Sideloaded `v0.7.0` (`versionCode=22`) onto `dev-phone`.
- **Sibling Workspace `../aim-md` (`a1508dd`):** Scaffolded clean non-contributor J.O.S.H.U.A. OS (`v1.8.0`), Apache-2.0 `LICENSE` + `NOTICE`, `AGENTS.md`, `memory-wiki/` (including complete phased blueprint + `12,353`-plugin Obsidian demand matrix), `HANDOFF.md`, LanceDB (`83` fragments), and A-Mail (`aim-md`).
- **Issue #18 (`v0.7.1`, `4c938d4`, CI Run `52427118409` green in `1m31s`, `68/68` unit tests green):** Relicensed `aim-mobile-backup` (alongside local workspaces `aim-md` `a1508dd` and `aim-vault` `e112fbb`) from MIT to **Apache License 2.0** + root `NOTICE` (explicit Section 6 trademark protections + Section 3 patent grant/retaliation; GitHub Licensee verified `apache-2.0`), updated in-app `SettingsScreen` badge, and sideloaded `v0.7.1` (`versionCode=23`) onto `dev-phone`. Also fixed `BrianV1981/aim-google` MIT dual copyright + upstream `steipete/gogcli` credit on `origin/main` (`4776905`).

---

## 6. End-to-End `aim-audit`, Keystore Secret-at-Rest Wrapping & `v0.7.2` Automated Releases (`#19–#21` Closed)

Executed a full baseline + delta `aim-audit` (`artifacts/AUDIT_AIM_MOBILE_BACKUP.md`) and resolved all 7 findings (`AMB-001` through `AMB-007`) across three atomic GitOps issues:

- **Issue #19 (`426f75c`, CI Run `52437504686` green — `AMB-005`, `AMB-006`):**
  - Added zero-dependency Android Keystore 256-bit `AES/GCM/NoPadding` at-rest secret wrapping (`AtRestSecretCodec` + `AndroidKeystoreSecretCipher`, `aimks1:` envelope) across `SyncConfigStore` (`authToken`, `cfAccessClientSecret`, `webDavPassword`, `s3SecretAccessKey`, `encryptionPassphrase`) and `OAuthTokenStore` (`oauth_tokens.json` & `oauth_pending_pkce.json`) with transparent in-place upgrade migration (empirically verified live on `dev-phone` Galaxy S23: `KEYSTORE_MIGRATED=True`, zero manual token re-entry).
  - Hardened `AimRecorderBroadcastReceiver` & `AimRecorderHandshakePolicy` with Android 14+ (`API 34+`) OS `BroadcastReceiver.sentFromPackage` verification (`com.aim.recorder`, `com.aim.mobilebackup`, `com.android.shell`) and a 10-second cooldown throttle without breaking sibling `aim-recorder v1.1.0`.
- **Issue #21 (`d31c172`, CI Run `52437832991` green — `AMB-002`, `AMB-003`):**
  - Pruned dead template seed files (`MainScreenTest.kt`, `MainScreenViewModel.kt`, `MainScreenViewModelTest.kt`, `DataRepository.kt`, unused `ContactsExtractionEngine.kt`, `ic_launcher-playstore.png`, unused `nav3Core` catalog entries), replaced `androidTest` with compiling `AimMobileBackupInstrumentedTest.kt`, and added `:app:compileDebugAndroidTestKotlin` to `.github/workflows/ci.yml`.
  - Added single-source `AimBuildInfo` (`DiagnosticLogAndBuildInfoTest` enforces parity with `app/build.gradle.kts`) and fixed `DiagnosticLog.buildReport()` to emit dynamic `App Version` and active Universal Audio Source Hub summary while keeping all 5 secret fields redacted.
- **Issue #20 (`v0.7.2`, `f9a64d5`, `73/73` unit tests green across `20` suites — `AMB-001`, `AMB-004`, `AMB-007`):**
  - Rewrote public `README.md` (and fixed `AGENTS.md` §1b `Zip4j` claim to JDK `java.util.zip` + `javax.crypto` + `AndroidKeyStore`), updated `docs/USER_GUIDE.md` & `UserGuideScreen.kt` (removing deleted `v0.5.1` TopAppBar clock-icon reference and documenting Universal Audio Source Hub + Keystore secret wrapping), added F-Droid `dependenciesInfo` + `AIM_KEYSTORE_PATH` release signing to `app/build.gradle.kts`, added tag-triggered `.github/workflows/release.yml` (`.apk` + `SHA256SUMS.txt`), tagged `v0.7.2`, and sideloaded `aim-mobile-backup-v0.7.2-debug.apk` (`versionCode=24`) onto `dev-phone`.
- **Issues #27 & #28 (`de37401`, `21d7657`, CI Run `52467173849` green) & Live `prod-primary` S23 Cutover (`2026-12-29`):**
  - Shipped flagship visual `README.md` overhaul (`docs/assets/` 3-phone hero mockup, animated 6-step `aim-mobile-backup-demo.gif`, 6 framed Android 15 Compose screenshots + 6-theme showcase, competitive matrix, interactive scenarios, Mermaid diagram, and canonical `Built by One Person — Not a SaaS` + Buy Me a Coffee / `AIM-Connect` banner) and opened S-Tier Roadmap Issues `#22–#26`.
  - Upgraded primary production Galaxy S23 (`prod-primary`, `adb-redacted._adb-tls-connect._tcp` @ `Wireless-ADB`) in-place from `v0.5.3` (`versionCode=14`) → **`aim-mobile-backup v0.7.2` (`versionCode=24`)** alongside **`aim-recorder v1.1.0` (`versionCode=13`)**, pre-granted all runtime permissions, `READ_RESTRICTED_MESSAGES: allow`, `ACCESS_RESTRICTED_SETTINGS: allow`, `MANAGE_EXTERNAL_STORAGE: allow`, and Doze exemptions, and verified `KEYSTORE_MIGRATED=True` with `delta_watermarks.json`, `sync_history.json` (`60 KB`), and `synced_audio_manifest.json` (`274 KB`) 100% preserved.

See also: [architecture_and_origin.md](architecture_and_origin.md), [aim_calendar_wire_contract_v1.md](aim_calendar_wire_contract_v1.md), [android_storage_and_os_constraints.md](android_storage_and_os_constraints.md), and [device_onboarding_sop.md](device_onboarding_sop.md).
