# A.I.M. Mobile Backup — Sovereign User Guide (`v0.8.0`)

**A.I.M. Mobile Backup** (`com.aim.mobilebackup`) is an Apache-2.0-licensed, sideloaded Android 14/15 4-stream incremental delta shipper and Server/Cloud Sovereign Restore Engine. It streams **SMS**, **raw binary MMS & unlocked 1-on-1 RCS media**, **Call Logs**, and **Call & Voice Audio** (`A.I.M. Recorder`, `Talker ACR`, `Cube ACR`, `Samsung Call`, `ACR Phone`, `Voice Recorder`, or `Custom SAF`) in small SHA-256-verified ZIP bundles without Google Play Services, cloud paywalls, or ever deleting handset data.

---

## 1. Quick Start & Device Isolation (`X-AIM-Device-ID`)

Every upload carries an explicit `X-AIM-Device-ID` header so multiple phones never collide inside `aim-calendar/conversations/delta_inbox/<device_id>/` or cloud folders:

- **Testing / Development:** Use `dev-phone` (cyan badge) so test pushes stay completely isolated from production Daily Notes and LanceDB tables.
- **Production Handset:** Use `prod-primary` (emerald badge) once validated.
- **Auth Token & Hardware Keystore Wrapping:** Enter your `aim-calendar` receiver M2M secret (transmitted as both `Authorization: Bearer <token>` and `Aim-Connect-Webhook-Secret: <token>`). All saved bearer tokens, cloud OAuth tokens, S3/WebDAV secrets, and encryption passphrases are automatically wrapped at rest using Android Keystore 256-bit `AES-GCM` (`aimks1:`).

---

## 2. Transport Setup: Home LAN, Tailscale, Cloudflare, WebDAV, S3 & PKCE Clouds

### Option A — Home Wi-Fi LAN (`http://192.168.x.x:8765`)
Fastest option for large initial catch-ups (1 GB+ MMS media or call audio).
- Set **Receiver Base URL** to your host LAN IP, e.g. `http://192.168.4.20:8765`.
- **Windows 11 + WSL2 Mirrored Networking Note:** Windows Defender / Hyper-V Firewall blocks inbound LAN port `8765` by default until explicitly opened in an **elevated PowerShell** window:
  ```powershell
  New-NetFirewallRule -DisplayName "AIMDeltaReceiver8765" -Direction Inbound -LocalPort 8765 -Protocol TCP -Action Allow -Profile Any
  ```

### Option B — Tailscale Mesh VPN (`http://100.x.y.z:8765`)
Works transparently from anywhere over cellular or remote Wi-Fi with zero open router ports.
- Set **Receiver Base URL** (or **Failover URL**) to your receiver's Tailscale IP (`http://100.x.y.z:8765`).
- In **Settings → Schedule**, turn **OFF** *Require Unmetered Wi-Fi* if you want scheduled syncs to run over cellular Tailscale.

### Option C — Cloudflare Tunnel (`https://backup.yourdomain.com`), Failover & Access Zero Trust
Ideal if you expose `aim-receiver` over HTTPS via `cloudflared` without running Tailscale on the phone.
- **Automatic LAN → Remote Failover:** Set **Primary Receiver URL** to your Home Wi-Fi LAN (`http://192.168.4.20:8765`) and **Failover URL** to your Tailscale or Cloudflare URL. When away from home, LAN times out in 4 seconds and automatically fails over to your remote URL.
- **CIDR Cleartext Guard & Optional TOFU TLS Pinning:** Public WAN `http://` URLs (and `https:// → http://` redirect downgrades) are rejected fail-closed before opening a socket, while RFC-1918 LAN and Tailscale `100.64.0.0/10` remain open. For self-signed HTTPS endpoints, use **Fetch & Pin Cert (TOFU)** in **Settings → Receiver** to pin the server's SPKI SHA-256 public key without installing custom root CAs.
- **Cloudflare Access Zero Trust:** If your tunnel is gated by a Cloudflare Access policy, enter your Service Token (`CF-Access-Client-Id` and `CF-Access-Client-Secret`) under **Settings → Receiver**.
- **CRITICAL (`100 MB` Cloudflare Edge Limit):** Cloudflare Free and Pro plans reject HTTP request bodies larger than **`100 MB`** with **`HTTP 413 Payload Too Large`**.
- **Recommended Cloudflare Settings (`Settings → Streams`):**
  - **Max MMS Media per Delta ZIP:** Set to **`40 MB`** (leaves safe headroom for XML + ZIP headers).
  - **Max Audio Batch Size per ZIP:** Set to **`25 MB`** or **`50 MB`** (never `100 MB`).
- Because A.I.M. Mobile Backup uses Two-Phase SHA-256 ACK, any `HTTP 413` leaves watermarks completely untouched so you can lower the batch cap and retry with zero data loss.

### Option D — Universal Self-Hosted WebDAV & S3-Compatible (R2 / B2 / MinIO / AWS)
Switch destination type at the top of **Settings → Receiver**:
- **WebDAV (Nextcloud, Synology NAS, OwnCloud):** Automatically ensures `<baseUrl>/<device_id>/` via `MKCOL` and streams ZIPs via `PUT` (Basic Auth with Username + App Password, or Bearer Auth when Username is blank).
- **S3 / R2 (Cloudflare R2, Backblaze B2, MinIO, Wasabi, AWS S3):** Pure-OkHttp AWS SigV4 (`AWS4-HMAC-SHA256`) signing using the exact precomputed `SHA-256` of each ZIP as `x-amz-content-sha256` for end-to-end cryptographic verification (use `Region = auto` for Cloudflare R2).

### Option E — Pure-REST OAuth 2.0 PKCE Clouds (Google Drive, Dropbox, OneDrive) & AES-256-GCM Encryption
- **Zero Google Play Services:** Uses RFC 7636 OAuth 2.0 PKCE (`S256`) via your system browser with redirect URI `com.aim.mobilebackup://oauth2redirect` — works on sideloaded Android and de-Googled / GrapheneOS phones.
- **Connectors:** Google Drive API v3 resumable uploads (`drive.file`), Dropbox API v2 single-shot + chunked `upload_session`, and OneDrive Microsoft Graph AppFolder `createUploadSession`.
- **Optional AES-256-GCM Client-Side Encryption (`AIMENC1`):** Enable **Encrypt Uploads Before Shipping** in **Settings → Receiver** to wrap delta ZIPs locally using `PBKDF2-HMAC-SHA256` (`210,000` iterations) + `AES-256-GCM` into `<bundle_id>.zip.aimenc` before leaving the device. Keep **OFF** for trusted self-hosted `aim-calendar` receivers so they can directly index and diarize bundles.

---

## 3. Unlocking Restricted Android-to-Android RCS Chats

Standard SMS, MMS, and Call Logs always sync with `READ_SMS` and `READ_CALL_LOG`. However, Android 14/15 marks encrypted 1-on-1 Google Messages RCS chats as **Restricted**, hiding them from non-default SMS apps unless unlocked via one of two options:

### Option A — Temporary Default SMS Switch (No PC Needed)
- Enable **Option A · Temporary Default SMS Switch** in **Settings → Streams**.
- When you tap **Sync Delta Now**, Android prompts to temporarily set A.I.M. Mobile Backup as the Default SMS app for that manual run.
- Immediately after syncing, tap the amber banner on the Dashboard to restore **Google Messages** as default.

### Option B — One-Time ADB Unlock (Recommended for Background Sync)
Run once from a PC over USB or Wireless Debugging:
```bash
adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow
```
- Google Messages stays your Default SMS app permanently and RCS remains enabled.
- Both manual and scheduled `WorkManager` background syncs capture encrypted 1-on-1 RCS chats silently.

---

## 4. Universal Audio Source Hub (`A.I.M. Recorder`, `Talker ACR` & Multi-Recorder Sync)

- **All Files Access (Recommended Fast Path):** Grant **All Files** in **Settings → Streams** to auto-detect and scan enabled recorders at native speed:
  - **A.I.M. Recorder (`com.aim.recorder`):** Scans `Documents/AIMRecorder/All` (`.m4a`, `.ogg`, `.flac`), preserves Schema v2 `.props/<stem>.json` sidecars and Schema v2.1 `.props/media/*.jpg` bookmark photos byte-for-byte, and receives instant `ACTION_RECORDING_FINALIZED` broadcasts (verified via OS sender package guard) as soon as a call or memo finishes.
  - **Talker ACR:** Automatically detects both Android 14/15 `Documents/TalkerACR/All` and legacy `TalkerACR/All` (`.amr` + `.props/*.json`).
  - **Additional Built-In Profiles:** Toggle **Cube ACR**, **Samsung Call Recorder**, **ACR Phone (NLL)**, or **Stock / Voice Recorder** individually; switching recorders never duplicates files thanks to `synced_audio_manifest.json`.
- **Custom SAF Folder Fallback:** If you prefer Scoped Storage or store audio in a custom folder, tap **Custom SAF** to grant read-only access to a single directory tree.
- **Baseline Cutoff Dates (`YYYY-MM-DD`):**
  - **Messages Cutoff:** Prevents re-uploading years of old SMS/MMS already archived elsewhere on first sync.
  - **Audio Cutoff:** Critical when migrating a device with `15,000+` historical `.amr` recordings already diarized on `aim-calendar`. Set this to the day before your gap (e.g. `2026-11-09`) so only un-synced recordings ship.

---

## 5. Instant Event-Driven Auto-Upload, Custom Schedule & Samsung Reliability

- **Instant Auto-Upload (New Call / Text / Recording Trigger):** Enable **Upload on New Call or Text** in **Settings → Schedule**. Uses Android's OS-backed `WorkManager` `ContentUriTrigger` watching `Telephony.Sms`, `Telephony.Mms` (including unlocked RCS), and `CallLog.Calls` with a configurable debounce (`15s` / `30s` / `60s`, default `30s` so call recorders finish writing audio/sidecars and rapid texts coalesce into one ZIP), paired with `A.I.M. Recorder`'s instant finalization handshake.
- **Self-Chaining Multi-Batch Catch-Up & Reboot Continuity (`v0.7.4`):** Large Day-1 or post-travel backlogs (`1 GB–10 GB+` MMS video or thousands of recordings) automatically split into 3-batch / 3-minute slices (`aim_delta_sync_continuation_drain`) so background jobs never hit Android 15's 10-minute `JobScheduler` timeout, while manual Dashboard syncs drain continuously with a live **Cancel** button. Schedules and instant watchers automatically re-arm on `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.
- **Custom Schedule:** Pick any preset (`15m`, `1h`, `3h`, `6h`, `24h`) or select **Custom** for any arbitrary interval (`>= 15 min` up to `7 days`), plus an optional 24-hour **Preferred Start Time (`HH:mm`)** to align WorkManager's initial run to a specific local clock time (e.g., `22:30`).
- **Samsung One UI Deep Sleep & Failure Alerts:**
  1. Open **Settings → Schedule → Background Reliability Guardrails**.
  2. Tap **Disable Battery Optimization** (1-tap system prompt) until the badge reads **`EXEMPT`**.
  3. On Android 13+, tap **Enable Failure Alert Notifications** (`POST_NOTIFICATIONS`) so A.I.M. Mobile Backup notifies you **only when a background sync fails** (e.g. receiver offline, `HTTP 401`, `HTTP 413`, or `HTTP 500`). Alerts automatically clear on the next successful sync.

---

## 6. Two-Phase SHA-256 ACK & Sync History Ledger

- **Zero-Deletion Handset Policy:** Handset SMS, MMS, Call Logs, and audio recordings are never edited or deleted. Temporary staging ZIPs inside `cacheDir/aim_delta_staging/` are deleted immediately after every upload attempt.
- **Zero-Byte Idle Steady-State:** When no items are newer than committed watermarks, `0` bytes are transmitted and `0` files are created on the receiver.
- **Audit Trail:** Open **Sync History** from the Dashboard **History** button or **Settings → System → Sync History Ledger** to inspect the last 200 manual, instant, and scheduled runs, including exact byte counts, duration, 4-stream deltas, verified `SHA-256` prefixes, and full error diagnostics.

---

## 7. Sovereign Restore Engine & Archive Integrity Verifier (`v0.7.5`)

A.I.M. Mobile Backup includes a built-in, zero-deletion **Sovereign Restore Engine** and **`restic check`-Style Archive Integrity Verifier** (accessible from the Dashboard **Restore** button or **Settings → System → Sovereign Restore Engine**):

- **Non-Destructive Archive Verifier (Zero Handset Writes):**
  - **Quick Audit (`< 2s`, 0 B downloaded):** Audits remote catalog continuity, bundle timestamps, and encryption posture.
  - **Deep Scrub (`O(1)` 1-bundle temp space):** Streams remote or local bundles one at a time, verifying outer `SHA-256`, `AIMENC1` `AES-256-GCM` authentication tags, `ZipInputStream` IEEE 802.3 CRC-32 checksums, hardened SAX XML syntax, referenced MMS `media/` blobs, and `manifest.json` count parity — emitting a copyable **Cryptographic Verification Receipt** with zero writes to handset providers.
- **Portable Encrypted `.aimprofile` Onboarding (`Settings → System`):** Export an `AIMENC1`-encrypted `.aimprofile` in **Fleet Template** mode (strips `Device ID` & watermarks by default so new phones can never collide with `prod-primary`) or **Same-Device Migration** mode (bundles `Device ID`, watermarks, `synced_audio_manifest.json`, and OAuth tokens for 15-second signing-key cutovers).

- **Server & Cloud Pull (Primary Mode):** Connects directly to your configured A.I.M. Receiver (`GET /api/v1/bundles` with automatic LAN → Tailscale/Cloudflare failover), WebDAV, S3/R2, Google Drive, Dropbox, or OneDrive. Pick a **Source Device ID** (e.g. `prod-primary` or `dev-phone`) to replay all historical delta bundles chronologically (`oldest → newest`), downloading one bundle at a time and wiping temp files immediately.
- **Offline Local File Fallback:** Switch to **Offline Local File** to import any `.zip` or AES-256-GCM encrypted `.zip.aimenc` bundle from Downloads or USB storage.
- **Strictly Additive & Duplicate-Safe:** Existing SMS, MMS, Call Logs, and audio files on the handset are **never** deleted or overwritten. Re-running restore on overlapping delta bundles skips duplicates automatically.
- **Temporary `ROLE_SMS` & `WRITE_CALL_LOG` Guards:** Grant the temporary SMS role in 1 tap before restoring SMS/MMS, then tap the amber **Switch Back to Default Messenger** banner right after.
- **Non-Destructive Audio Extraction:** Call recordings, `.props/*.json` sidecars, and Schema v2.1 `.props/media/*.jpg` bookmark photos extract into `Documents/AIMRestoredAudio/<bundle_id>/` without overwriting existing files.

---

## 8. Supply-Chain Verification, Obtainium Auto-Updates & Cryptographic Recorder IPC (`v0.8.0`)

- **Canonical APK Signing Certificate SHA-256 Fingerprint (`RSA-4096`):**
  Every official `aim-mobile-backup-v*-release.apk` published on GitHub Releases is signed with a persistent, offline-custodied `RSA-4096` (`SHA256withRSA`) certificate and stripped of Google Play encrypted `dependenciesInfo` metadata for reproducible F-Droid / Obtainium verification:
  - **Cert SHA-256 Fingerprint:** `C7:B5:2C:DC:26:A0:67:50:B8:8C:D4:7C:E5:26:1C:B6:92:A9:B6:6E:E5:10:D9:7C:DB:2E:E1:5A:D7:B6:10:93`
  - Verify locally before or after sideloading:
    ```bash
    sha256sum -c SHA256SUMS.txt
    apksigner verify --print-certs aim-mobile-backup-v0.8.0-release.apk
    ```
- **Obtainium Auto-Updates:** Import `distribution/obtainium-aim-mobile-backup.json` into Obtainium (`apkFilterRegEx`: `^aim-mobile-backup-v(?!.*unsigned).*\.apk$`). Because every release is signed with the identical `RSA-4096` certificate, all future upgrades install seamlessly in-place with zero `INSTALL_FAILED_UPDATE_INCOMPATIBLE` errors and full `AndroidKeyStore` (`aimks1:`) key continuity.
- **One-Time Debug → Release Cutover (`Same-Device Migration`):** If transitioning an existing phone from a local Android Studio debug build to the official release-signed APK, export an encrypted `.aimprofile` in **Same-Device Migration** mode (`Settings → System`) first, uninstall the debug APK, install `aim-mobile-backup-v0.8.0-release.apk`, and import the `.aimprofile` to restore `Device ID`, secrets, watermarks, and `synced_audio_manifest.json` in 15 seconds with zero duplicate uploads.
- **Cryptographic Cross-App `A.I.M. Recorder` IPC (`API 24–36`):** `AimRecorderBroadcastReceiver` verifies both Android 14+ OS `sentFromPackage` and `com.aim.recorder`'s installed `RSA-4096` X.509 signing certificate SHA-256 (`E2:FD:68:2E:6F:B2:07:FD:6F:BF:DB:FA:DE:41:5F:6F:C1:CB:01:5B:72:86:F9:85:3D:DA:1E:7B:45:DA:7A:3A`), blocking spoofed third-party broadcast wakeups across all supported Android versions.
