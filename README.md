# A.I.M. Mobile Backup (`aim-mobile-backup`)

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-emerald.svg)](LICENSE)
[![Android CI](https://github.com/BrianV1981/aim-mobile-backup/actions/workflows/ci.yml/badge.svg)](https://github.com/BrianV1981/aim-mobile-backup/actions/workflows/ci.yml)

**Sovereign Android 14/15 4-Stream Incremental Delta Shipper & Server/Cloud Restore Engine (`v0.7.2`).**

`aim-mobile-backup` (`com.aim.mobilebackup`) is a 100% native Kotlin / Jetpack Compose backup and chronological restore engine built for the [A.I.M. Ecosystem](https://github.com/BrianV1981/aim-ecosystem) and self-hosted / open-cloud users. It replaces multi-gigabyte monolithic XML exports, Base64 MMS bloat, Google Play Services lock-in, and third-party recorder cloud paywalls with compact, SHA-256-verified daily delta bundles (`~5–30 MB/day`).

> **Full Operator & Handset Setup Guide:** See [`docs/USER_GUIDE.md`](docs/USER_GUIDE.md) (also bundled offline inside the app under **Settings → System → Sovereign User Guide**).

---

## Key Capabilities

### 1. Four-Stream Incremental Delta Shipper
- **Stream 1 — SMS Delta:** Queries `Telephony.Sms.CONTENT_URI` with a 5-minute overlap safety window (`date > watermark - 5m`).
- **Stream 2 — Binary MMS & Restricted 1-on-1 RCS Delta:** Streams raw MMS attachments directly into `media/<filename>` inside the delta ZIP (`has_base64=False`, `80 MB` automatic media batch chunking). Supports silent background capture of Android 14/15 encrypted 1-on-1 Google Messages RCS chats via a one-time ADB app-op (`READ_RESTRICTED_MESSAGES`) or optional 1-tap temporary `ROLE_SMS`.
- **Stream 3 — Call Logs Delta:** Queries `CallLog.Calls.CONTENT_URI`, permanently defeating Android's rolling 2,000-call OS history cap.
- **Stream 4 — Universal Audio Source Hub (`AudioSourceRegistry`):** Per-recorder toggles, live file detection, baseline cutoff dates (`YYYY-MM-DD`), and deduplicated `synced_audio_manifest.json` tracking across:
  - **[A.I.M. Recorder](https://github.com/BrianV1981/aim-recorder)** (`Documents/AIMRecorder/All` — `.m4a`, `.ogg`, `.flac`, Schema v2 `.props/<stem>.json` sidecars, Schema v2.1 `.props/media/*.jpg` bookmark photos, and instant `ACTION_RECORDING_FINALIZED` broadcast handshake)
  - **Talker ACR** (`Documents/TalkerACR/All` & legacy `TalkerACR/All` — `.amr` + `.props`)
  - **Cube ACR**, **Samsung Call Recorder**, **ACR Phone (NLL)**, **Stock / Voice Recorder**, and **Custom SAF Folder**

### 2. Six Pluggable Destinations + Optional `AIMENC1` Encryption
- **A.I.M. Calendar Receiver (`AIM_HTTP`):** Streams `POST /api/v1/delta` (`:8765`) with 4-second LAN → Tailscale / Cloudflare Tunnel automatic failover and optional Cloudflare Access Service Token headers (`CF-Access-Client-Id` / `CF-Access-Client-Secret`).
- **WebDAV (`WEBDAV`):** Pure-OkHttp `MKCOL` + `PUT` for Nextcloud, Synology NAS, and OwnCloud.
- **S3-Compatible (`S3`):** Pure-OkHttp AWS SigV4 (`AWS4-HMAC-SHA256` with exact precomputed `x-amz-content-sha256`) for Cloudflare R2, Backblaze B2, MinIO, Wasabi, and AWS S3.
- **Google Drive, Dropbox & OneDrive (Zero Play Services):** Pure-REST RFC 7636 OAuth 2.0 PKCE (`S256`) via system browser redirect (`com.aim.mobilebackup://oauth2redirect`) — works on standard Android, GrapheneOS, and de-Googled devices.
- **Streaming `AIMENC1` Client-Side Encryption:** Optional `PBKDF2-HMAC-SHA256` (`210,000` iterations) + `AES-256-GCM` authenticated envelope (`.zip.aimenc`, 39-byte AAD-bound header) before bundles leave the handset.

### 3. Sovereign Restore Engine (Server/Cloud Pull & Offline USB)
- **Server & Cloud Chronological Pull:** Lists and replays historical delta bundles (`oldest → newest`) directly from `aim-calendar` (`GET /api/v1/bundles`), WebDAV, S3/R2, Google Drive, Dropbox, or OneDrive — streaming one bundle at a time so multi-gigabyte archives never exhaust phone storage.
- **Offline Local File Mode:** Restores any `.zip` or encrypted `.zip.aimenc` bundle via Android's Storage Access Framework picker.
- **Strictly Additive & Duplicate-Safe:** Never calls `ContentResolver.delete` or overwrites existing files. Re-running restore across overlapping delta bundles automatically skips duplicate SMS, MMS, Call Logs, and audio (`Documents/AIMRestoredAudio/<bundle_id>/`).

---

## Core Operational & Security Invariants

- **Zero-Deletion Handset Policy:** Strictly read-only during backup; strictly additive during user-initiated restore. Scratch XML parts and staging ZIPs in `cacheDir/aim_delta_staging/` are wiped in `finally` blocks (`0` bytes transmitted when idle).
- **Two-Phase SHA-256 Commit ACK:** Watermarks (`delta_watermarks.json`) and `synced_audio_manifest.json` advance **only** after verified `HTTP 200` + matching `sha256` and `bundle_id` receipt.
- **Multi-Phone Isolation (`X-AIM-Device-ID`):** Every handset requires an explicit validated slug (e.g., `dev-phone`, `prod-primary`) isolating server/cloud paths under `<prefix>/<device_id>/`.
- **Hardware-Backed Secret Protection:** Persisted bearer tokens, S3/WebDAV/Cloudflare secrets, OAuth refresh tokens, and saved encryption passphrases are encrypted at rest via `AndroidKeyStore` 256-bit `AES/GCM/NoPadding` (`aimks1:` envelope with seamless plaintext upgrade migration) and `android:allowBackup="false"`.
- **Unified 6-Theme Emerald Matrix UX:** Includes all 6 canonical `aim-grammar` themes (`Emerald`, `OLED`, `Light`, `Navy`, `Cyber`, `Amber`), bundled offline `Inter` & `JetBrains Mono` fonts, 200-run atomic Sync History Ledger, OS `ContentUriTrigger` instant call/text sync, and biometric app-lock.

---

## Tech Stack

- **Language & SDK:** 100% Kotlin (JVM Toolchain 17, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 24`)
- **UI:** Jetpack Compose (Material 3)
- **Background Scheduling:** AndroidX `WorkManager` (`PeriodicWorkRequest` + `ContentUriTrigger` + sibling recorder broadcast receiver)
- **Transport, Serialization & Crypto:** `OkHttp 4.12`, `kotlinx.serialization`, JDK `java.util.zip` streaming (`O(1)` heap), `javax.crypto` (`AES/GCM/NoPadding`), and `AndroidKeyStore` — **zero Google Play Services, zero ads, zero tracking SDKs**

---

## Build, Test & Sideload

### 1. Run Pure-JVM Unit Tests, AndroidTest Compile Check & Assemble APK
```bash
./gradlew testDebugUnitTest :app:compileDebugAndroidTestKotlin assembleDebug --console=plain
```
 Output APK: `app/build/outputs/apk/debug/aim-mobile-backup-v0.7.2-debug.apk` (or download prebuilt `.apk` + `SHA256SUMS.txt` from [GitHub Releases](https://github.com/BrianV1981/aim-mobile-backup/releases), compatible with [Obtainium](https://github.com/ImranR98/Obtainium)).

### 2. Sideload & Unlock Background Encrypted RCS (Optional, One-Time ADB)
```bash
adb install -r app/build/outputs/apk/debug/aim-mobile-backup-v0.7.2-debug.apk
adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow
adb shell appops set com.aim.mobilebackup MANAGE_EXTERNAL_STORAGE allow
adb shell dumpsys deviceidle whitelist +com.aim.mobilebackup
```

---

## License

Licensed under the **Apache License, Version 2.0** — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE) (including Section 6 trademark protections for `"A.I.M."`, `"A.I.M. Mobile Backup"`, and `"A.I.M. Ecosystem"`).
