# Sovereign Roadmap, Emerald Matrix UI v2 & Empirical Verification (`v0.1.0 → v0.2.1`)

> **Updated:** 2026-12-26 (Session `566f27cc`)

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

See also: [architecture_and_origin.md](architecture_and_origin.md), [aim_calendar_wire_contract_v1.md](aim_calendar_wire_contract_v1.md), and [android_storage_and_os_constraints.md](android_storage_and_os_constraints.md).
