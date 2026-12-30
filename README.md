# A.I.M. Mobile Backup (`com.aim.mobilebackup`) — `v0.8.0`

<p align="center">
  <img src="./docs/assets/aim-mobile-backup-hero.png" alt="A.I.M. Mobile Backup v0.8.0 — Sovereign Android 14/15 4-Stream Incremental Delta Shipper & Server/Cloud Restore Engine" width="100%" />
</p>

<p align="center">
  <a href="./LICENSE"><img src="https://img.shields.io/badge/License-Apache_2.0-00FFA3?style=flat-square&labelColor=0D1110" alt="License: Apache-2.0" /></a>
  <a href="https://github.com/BrianV1981/aim-mobile-backup/actions/workflows/ci.yml"><img src="https://github.com/BrianV1981/aim-mobile-backup/actions/workflows/ci.yml/badge.svg" alt="Android CI" /></a>
  <a href="https://github.com/BrianV1981/aim-mobile-backup/releases/latest"><img src="https://img.shields.io/github/v/release/BrianV1981/aim-mobile-backup?style=flat-square&labelColor=0D1110&color=00B8FF" alt="Latest Release" /></a>
  <img src="https://img.shields.io/badge/Kotlin-100%25_Compose-00FFA3?style=flat-square&labelColor=0D1110" alt="100% Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/Play_Services-ZERO-38BDF8?style=flat-square&labelColor=0D1110" alt="Zero Google Play Services" />
  <img src="https://img.shields.io/badge/Android-7.0_%E2%86%92_15_(API_24--36)-00FFA3?style=flat-square&labelColor=0D1110" alt="Android API 24-36" />
</p>

> **Own your stack. Don't rent a seat.**
> Free, **Apache-2.0-licensed**, 100% native Kotlin / Jetpack Compose **4-Stream Incremental Delta Shipper & Server/Cloud Chronological Restore Engine** for Android 14/15. Ships compact, SHA-256-verified daily diffs (`~5–30 MB/day`) of **SMS**, **raw binary MMS & encrypted 1-on-1 RCS**, **Call Logs**, and **multi-recorder Call & Voice Audio** directly to a self-hosted [`aim-calendar`](https://github.com/BrianV1981/aim-calendar) receiver (`:8765`), **WebDAV**, **S3 / Cloudflare R2 (SigV4)**, or **Play-Services-free OAuth 2.0 PKCE clouds** (**Google Drive**, **Dropbox**, **OneDrive**) with optional streaming **`AIMENC1` AES-256-GCM** client-side encryption. Zero ads, zero tracking SDKs, zero cloud paywalls.

<p align="center">
  <a href="#install--quickstart"><strong>Install &amp; Quickstart</strong></a> ·
  <a href="#visual-tour--live-handset-gallery"><strong>Visual Tour</strong></a> ·
  <a href="#why-aim-mobile-backup-exists"><strong>Why It Exists</strong></a> ·
  <a href="#interactive-walkthrough-scenarios"><strong>Walkthrough Scenarios</strong></a> ·
  <a href="#system-architecture"><strong>Architecture</strong></a> ·
  <a href="./docs/USER_GUIDE.md"><strong>Complete User Guide</strong></a> ·
  <a href="https://github.com/BrianV1981/aim-mobile-backup/releases"><strong>GitHub Releases</strong></a>
</p>

![A.I.M. Mobile Backup v0.7.2 Live Walkthrough](./docs/assets/aim-mobile-backup-demo.gif)

---

## Why A.I.M. Mobile Backup Exists

Consumer Android backup apps dump **12–36+ GB monolithic XML snapshots** stuffed with 33%-bloated Base64 photos onto your internal storage every night, break on Android 14/15 **Restricted 1-on-1 RCS** messages, couple background jobs to Google Play Services, and ignore call recordings—while Play Store call recorders charge `$10–$240/yr` to sync narrowband `8 kHz .amr` files to proprietary clouds. **A.I.M. Mobile Backup replaces both with deterministic, cryptographic open infrastructure:**

| Capability | A.I.M. Mobile Backup `v0.8.0` (Apache-2.0) | Legacy XML Backup Apps (Play Store) | Paid Recorder Cloud SaaS |
|---|---|---|---|
| **Daily Backup Footprint** | **`~5–30 MB/day` incremental Delta ZIPs** (`0 B` transmitted when idle; reclaimed **`36.80 GB`** on a production Galaxy S23) | `10–36+ GB` repeated full XML + Base64 media dumps | Audio only (`$10–$240/yr` storage tiers) |
| **Binary MMS & Video Handling** | **Raw binary `media/*` streaming** (`has_base64=False`, `O(1)` heap, `80 MB` automatic ZIP chunking) | Base64 inside giant XML (OOM crashes & `33%` size inflation) | None |
| **Android 14/15 Encrypted 1-on-1 RCS** | **Background capture unlocked** via 1-time ADB `READ_RESTRICTED_MESSAGES` (Google Messages stays default & RCS stays ON) + 1-tap temp `ROLE_SMS` fallback | Silently misses encrypted 1-on-1 RCS chats | None |
| **Call & Voice Audio Hub (Stream 4)** | **7-Source `AudioSourceRegistry`:** [A.I.M. Recorder](https://github.com/BrianV1981/aim-recorder) (`.m4a`/`.ogg`/`.flac` + Schema v2.1 `.props` & photos + instant IPC), Talker ACR, Cube ACR, Samsung Call, ACR Phone, Voice Recorder & Custom SAF | None | Locked to single vendor's proprietary cloud |
| **Destinations & Failover** | **6 Pluggable Targets:** A.I.M. HTTP (`4s` LAN → Tailscale/Cloudflare failover + `CF-Access`), WebDAV, AWS SigV4 S3/R2, plus **pure-REST OAuth 2.0 PKCE** Drive/Dropbox/OneDrive | Google Play Services Drive SDK or manual local folders | Vendor lock-in only |
| **Commit Safety & Handset Policy** | **Two-Phase `HTTP 200` SHA-256 ACK** (watermarks never advance on partial/failed uploads) + **Zero-Deletion Handset Policy** | Blind overwrite / partial XML corruption risk | Opaque background upload |
| **Client & At-Rest Cryptography** | Streaming **`AIMENC1` AES-256-GCM** (`210k` PBKDF2, 39B AAD) + hardware **`AndroidKeyStore` 256-bit AES-GCM (`aimks1:`)** token wrapping | Weak/proprietary ZIP passwords; plaintext prefs | Server-held keys |
| **Sovereign Restore Engine** | **1-Tap Server & Cloud Chronological Multi-Bundle Pull** (`oldest → newest`, `O(1)` 1-bundle temp cache) + Offline USB `.zip`/`.aimenc`, strictly additive & duplicate-safe | Monolithic local XML parse; high duplicate/OOM risk | Manual per-file download |
| **Ads, Trackers & Play Services** | **Zero** (`0` ads, `0` trackers, `0` Play Services — GrapheneOS / de-Googled / Obtainium ready) | Ad SDKs, analytics & `com.google.android.gms` coupling | Subscription paywalls |

---

## Visual Tour & Live Handset Gallery

<table>
  <tr>
    <td width="50%" valign="top">
      <strong>1. 4-Stream Telemetry Cockpit &amp; Two-Phase ACK</strong><br />
      <img src="./docs/assets/01-dashboard-cockpit.png" alt="A.I.M. Mobile Backup Dashboard Cockpit — 4-Stream Watermark Horizons and Two-Phase SHA-256 Receipt Console" /><br />
      <sub>Live receiver latency pill, color-coded <code>X-AIM-Device-ID</code> isolation badge (<code>dev-phone</code> cyan vs. <code>prod-primary</code> emerald), 2×2 stream horizon grid, SHA-256 receipt console &amp; sticky 1-tap sync bar.</sub>
    </td>
    <td width="50%" valign="top">
      <strong>2. Server &amp; Cloud Chronological Restore Engine</strong><br />
      <img src="./docs/assets/02-sovereign-restore.png" alt="Sovereign Restore Engine — Server and Cloud Multi-Bundle Chronological Pull" /><br />
      <sub>Lists and replays historical delta bundles (<code>oldest → newest</code>) across all 6 destinations using a bounded 1-bundle temp cache, on-device <code>AIMENC1</code> decryption, and duplicate-safe additive inserts.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <strong>3. 6 Pluggable Destinations &amp; Automatic Failover</strong><br />
      <img src="./docs/assets/03-destinations-failover.png" alt="Pluggable Sync Destinations — A.I.M. HTTP, WebDAV, S3/R2 SigV4, and Pure-REST OAuth 2.0 PKCE Clouds" /><br />
      <sub>4-second Home LAN → Tailscale / Cloudflare Tunnel failover, Cloudflare Access Zero Trust headers, pure-OkHttp WebDAV &amp; S3 SigV4, and Play-Services-free OAuth 2.0 PKCE for Google Drive, Dropbox &amp; OneDrive.</sub>
    </td>
    <td width="50%" valign="top">
      <strong>4. Encrypted 1-on-1 RCS &amp; Universal Audio Hub</strong><br />
      <img src="./docs/assets/04-audio-hub-rcs.png" alt="Restricted Android RCS Unlock and Universal 7-Source Call Audio Hub" /><br />
      <sub>1-tap copyable ADB <code>READ_RESTRICTED_MESSAGES</code> unlock, configurable <code>40 / 80 / 120 MB</code> raw MMS media chunking, baseline cutoff dates, and multi-recorder discovery across 7 built-in profiles.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <strong>5. 200-Run Cryptographic Sync History Ledger</strong><br />
      <img src="./docs/assets/05-sync-history-ledger.png" alt="Atomic 200-Run Sync History Audit Ledger" /><br />
      <sub>Atomic <code>sync_history.json</code> ring buffer logging every <code>INSTANT</code>, <code>SCHEDULED</code>, and <code>MANUAL</code> run with verified SHA-256 prefixes, per-stream item deltas, durations, and <code>0 B</code> idle proofs.</sub>
    </td>
    <td width="50%" valign="top">
      <strong>6. Unified 6-Theme Emerald Matrix Design System</strong><br />
      <img src="./docs/assets/06-six-themes-showcase.png" alt="6 Canonical aim-grammar Color Schemes — Emerald Matrix, Pure OLED Black, Daylight Crisp, Classic AIM Navy, Cyber Amethyst, and Tactical Amber" /><br />
      <sub>All 6 canonical <code>aim-grammar</code> themes with bundled offline <code>Inter</code> &amp; <code>JetBrains Mono</code> typography and tactile press-any-button Matrix glyph scramble.</sub>
    </td>
  </tr>
</table>

---

## Interactive Walkthrough Scenarios

<details open>
<summary><strong>Scenario 1 — Reclaiming 36.8 GB from Legacy XML Backup Apps (Day-1 Catch-Up &amp; 80 MB Chunking)</strong></summary>

1. **The Problem:** Legacy SMS backup apps re-serialize your entire MMS photo/video history into Base64 text inside multi-gigabyte XML files on every scheduled run—consuming **`36.80 GB`** of local flash on a real production Galaxy S23 (`prod-primary`) and tripping `HTTP 413 Payload Too Large` limits over tunnels.
2. **The Sovereign Fix:**
   - Set an optional **Messages / Audio Baseline Cutoff Date (`YYYY-MM-DD`)** in **Settings → Streams** to skip years already archived elsewhere, or leave blank for a full catch-up.
   - `DeltaBundleBuilder` streams raw binary attachments straight from `ContentResolver` into `media/mms_<id>_<part>_<name>.jpg` with `O(1)` RAM (`32 KB` buffer) and automatically splits large histories at **`80 MB` per Delta ZIP** (`40 MB` recommended for Cloudflare Free/Pro `100 MB` tunnels).
   - Once each chunk receives a verified `HTTP 200` matching `sha256` + `bundle_id`, scratch files in `cacheDir/aim_delta_staging/` are wiped in `finally` blocks—leaving **`~2 KB`** on the handset and **`0 B`** network traffic on idle runs.

</details>

<details>
<summary><strong>Scenario 2 — Unlocking Encrypted 1-on-1 Android 14/15 RCS Without Losing Google Messages</strong></summary>

Android 14/15 flags 1-on-1 Google Messages RCS chats as `Restricted`, hiding them from standard `READ_SMS` apps unless unlocked once over USB or Wireless ADB:

```bash
adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow
```

- **Google Messages remains your Default SMS app permanently** and RCS chat features stay enabled.
- Both OS-backed `ContentUriTrigger` instant syncs (`30s` debounce after any text/call) and periodic `WorkManager` runs silently capture incoming and outgoing 1-on-1 RCS messages alongside standard SMS/MMS. *(No PC nearby? Toggle **Option A · Temporary Default SMS Switch** in Settings → Streams for manual runs.)*

</details>

<details>
<summary><strong>Scenario 3 — Zero-Paywall Call Diarization Pipeline (<code>aim-recorder</code> → <code>aim-mobile-backup</code> → <code>aim-calendar</code>)</strong></summary>

Pair with sibling **[`aim-recorder`](https://github.com/BrianV1981/aim-recorder)** (or migrate seamlessly from Talker ACR / Cube ACR without losing or re-uploading a single historical call):

```text
[Call / Field Memo Ends on Handset]
  1. aim-recorder finalizes AAC-LC .m4a / Opus .ogg / lossless .flac
     + Schema v2.1 .props/<stem>.json & .props/media/*.jpg bookmark photos
     ──► broadcasts com.aim.recorder.ACTION_RECORDING_FINALIZED
  2. aim-mobile-backup verifies OS sender package (API 34+ sentFromPackage) + RSA-4096 X.509 certificate SHA-256 pinning (API 24-36)
     ──► packages unsynced audio + SMS/MMS/Call deltas into delta_<device>_<UTC>.zip
     ──► ships POST /api/v1/delta (LAN :8765 or 4s failover to Tailscale/Cloudflare)
  3. aim-calendar verifies SHA-256, unpacks conversations/delta_inbox/<device_id>/,
     and runs local GPU Whisper large-v3 + pyannote speaker diarization into Daily Notes!
```

</details>

<details>
<summary><strong>Scenario 4 — Zero-Play-Services Encrypted Cloud Backup (<code>AIMENC1</code>) &amp; New-Phone Restore</strong></summary>

Don't run a home server yet? Ship zero-knowledge encrypted deltas directly to **Cloudflare R2**, **Backblaze B2**, **MinIO**, **Nextcloud WebDAV**, **Google Drive**, **Dropbox**, or **OneDrive**:

1. Select your destination in **Settings → Receiver** (cloud sign-in uses RFC 7636 OAuth 2.0 PKCE in your system browser via `com.aim.mobilebackup://oauth2redirect`—zero `play-services-auth` libraries).
2. Enable **Encrypt Uploads Before Shipping (`AIMENC1`)** with a passphrase (`PBKDF2-HMAC-SHA256` `210,000` iterations + `AES-256-GCM` authenticated 39-byte AAD header → `<bundle_id>.zip.aimenc`).
3. On a new or replacement phone, open **Sovereign Restore Engine → Server / Cloud Pull**, enter your `Source Device ID` and passphrase, and tap **Restore**: all historical bundles stream and decrypt chronologically (`oldest → newest`), downloading one bundle at a time and skipping duplicates automatically.

</details>

---

## System Architecture

```mermaid
flowchart LR
  subgraph Handset["Android 14/15 Handset (com.aim.mobilebackup · Zero-Deletion)"]
    S1["Stream 1: SMS\nTelephony.Sms (-5m overlap)"]
    S2["Stream 2: MMS + 1-on-1 RCS\nRaw Binary media/* (80 MB cap)"]
    S3["Stream 3: Call Logs\nDefeats 2,000-call OS cap"]
    S4["Stream 4: Universal Audio Hub\nA.I.M. Recorder · Talker · Cube · SAF\n.m4a / .ogg / .flac / .amr + .props"]
    Builder["DeltaBundleBuilder\nO(1) java.util.zip + SHA-256"]
    Crypto["Optional BundleEncryptor\nAIMENC1 · PBKDF2 210k · AES-256-GCM"]
    WM["WorkManager Orchestrator\nContentUriTrigger (30s) · Periodic (>=15m)\nRecorder IPC Handshake · Keystore Vault"]
    Restore["Sovereign Restore Engine\n1-Bundle Temp Cache · Additive Dedup"]
  end

  subgraph Targets["6 Pluggable SyncDestinations (X-AIM-Device-ID Isolated)"]
    AIM["A.I.M. Calendar Receiver (:8765)\n4s LAN -> Tailscale / Cloudflare Failover\nWhisper large-v3 + Pyannote + LanceDB"]
    SelfHost["Self-Hosted Storage\nWebDAV (MKCOL/PUT)\nS3 / R2 / MinIO (AWS SigV4)"]
    Clouds["Pure-REST OAuth 2.0 PKCE Clouds\nGoogle Drive v3 · Dropbox v2 · OneDrive\n(Zero Google Play Services)"]
  end

  S1 & S2 & S3 & S4 --> Builder --> Crypto --> WM
  WM -- "POST /api/v1/delta or PUT\nTwo-Phase SHA-256 ACK" --> AIM & SelfHost & Clouds
  AIM & SelfHost & Clouds -- "GET /api/v1/bundles\nOldest -> Newest Pull" --> Restore
```

---

## Open Wire & Cryptographic Envelope Specification

Every archive uses transparent, vendor-neutral formats you can inspect or decrypt with 20 lines of standard Python or OpenSSL—even 20 years from now without the app:

### 1. Delta ZIP v1 Layout (`delta_<device_id>_<YYYYMMDDTHHMMSSZ>.zip`)
```text
delta_prod-primary_20261228T223012Z.zip
├── manifest.json                                   # Schema 1.0 counts, query window, candidate watermarks
├── sms/sms_delta.xml                               # Standard <smses> XML; MMS parts link file="media/..." (0% Base64)
├── media/mms_1042_3_IMG_20261228.jpg               # Raw binary MMS / RCS attachments
├── calls/calls_delta.xml                           # Standard <calls> XML
└── audio/TalkerACR/All/                            # Wire-compatible audio + Schema v2.1 metadata prefix
    ├── call_20261228_143200.m4a
    └── .props/
        ├── call_20261228_143200.json               # Bookmarks, notes, GPS opt-in, SHA-256 provenance
        └── media/call_20261228_143200_12400.jpg    # Timestamped field-evidence photos
```

### 2. `AIMENC1` Streaming AES-256-GCM Binary Envelope (`.zip.aimenc`)
| Byte Offset | Length | Field | Description |
|---|---|---|---|
| `0..7` | `8 B` | `magic` | ASCII `"AIMENC1\0"` (`41 49 4D 45 4E 43 31 00`) |
| `8` | `1 B` | `version` | `0x01` |
| `9..12` | `4 B` | `iterations` | Big-endian `uint32` PBKDF2-HMAC-SHA256 count (default `210,000`) |
| `13..28` | `16 B` | `salt` | `SecureRandom` 128-bit PBKDF2 salt |
| `29..40` | `12 B` | `iv` | `SecureRandom` 96-bit AES-GCM nonce *(bytes `0..40` bound via GCM `updateAAD`)* |
| `41..N` | Variable | `ciphertext + tag` | Streaming `AES-256-GCM` payload + 128-bit authentication tag |

---

## Install & Quickstart

### Option A — GitHub Releases & Obtainium (Recommended)
1. Download `aim-mobile-backup-v0.8.0-release.apk` from **[GitHub Releases](https://github.com/BrianV1981/aim-mobile-backup/releases)** and verify both its `SHA256SUMS.txt` digest and its **RSA-4096 APK Signing Certificate SHA-256 Fingerprint**:
   - **Signing Cert SHA-256:** `C7:B5:2C:DC:26:A0:67:50:B8:8C:D4:7C:E5:26:1C:B6:92:A9:B6:6E:E5:10:D9:7C:DB:2E:E1:5A:D7:B6:10:93`
   ```bash
   sha256sum -c SHA256SUMS.txt
   apksigner verify --print-certs aim-mobile-backup-v0.8.0-release.apk
   ```
2. **Automatic Updates via [Obtainium](https://github.com/ImranR98/Obtainium):** Import **[`distribution/obtainium-aim-mobile-backup.json`](./distribution/obtainium-aim-mobile-backup.json)** (or point Obtainium to `https://github.com/BrianV1981/aim-mobile-backup` with APK filter regex `^aim-mobile-backup-v(?!.*unsigned).*\.apk$`).
3. **Optional One-Time ADB Guardrails (Encrypted RCS + Samsung One UI Background Reliability):**
   ```bash
   adb install -r aim-mobile-backup-v0.8.0-release.apk
   adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow
   adb shell appops set com.aim.mobilebackup MANAGE_EXTERNAL_STORAGE allow
   adb shell dumpsys deviceidle whitelist +com.aim.mobilebackup
   ```

### Option B — Build & Verify From Source (JDK 17)
```bash
# Run all 100 pure-JVM + headless Robolectric SDK 34 tests (29 suites), compile AndroidTest, and assemble APKs
./gradlew testDebugUnitTest :app:compileDebugAndroidTestKotlin assembleDebug assembleRelease --console=plain
```

---

## Documentation & Ecosystem

- **[Complete Sovereign User Guide (`docs/USER_GUIDE.md`)](./docs/USER_GUIDE.md)** — LAN / WSL2 Hyper-V firewall setup, Tailscale, Cloudflare Tunnel `100 MB` batch tuning, WebDAV/S3/PKCE setup, Restricted RCS unlock, Universal Audio Hub, and Server/Cloud Restore. *(Also embedded offline inside the app under **Settings → System → Sovereign User Guide**.)*
- **[A.I.M. Recorder (`com.aim.recorder`)](https://github.com/BrianV1981/aim-recorder)** — Companion Apache-2.0 Whisper-first Android Call, VoIP, Pre-Roll Dashcam & Wear OS Recorder with instant broadcast handshake.
- **[A.I.M. Calendar](https://github.com/BrianV1981/aim-calendar)** — Self-hosted multimodal receiver running local Whisper `large-v3`, `pyannote.audio` speaker diarization, Daily Note synthesis, and LanceDB hybrid memory.
- **[A.I.M. Ecosystem](https://github.com/BrianV1981/aim-ecosystem)** — Parent sovereign personal infrastructure umbrella.

---

<!-- AIM_COFFEE_START -->
## ☕ Built by One Person — Not a SaaS

> **Own your stack. Don’t rent a seat.**

I’m a solo developer — no corporate budget, no VC runway, no product team. I build and ship the **A.I.M. Ecosystem** in the open so more of us can own our stack instead of renting every layer until the terms change.

| Principle | What It Means Here |
| :--- | :--- |
| **Own your stack. Don’t rent a seat.** | Local, open-source infrastructure beats another meter, seat fee, or feature gate. |
| **Ask, don’t thrash.** | Agents should consult the Operator, their tools, and shared memory instead of blindly thrashing a repo until something sticks. |

**Why this stays open source:**

- **Paywall fatigue & rug-pulls are real.** Too many of us have built a daily workflow only to watch the good parts get metered, gated, or deprecated because someone else’s roadmap shifted. When a tool you rely on stops being *yours*, you rebuild — locally and portably.
- **“Just $X/seat/month” adds up fast.** Multiply that across every CLI, model host, browser, and dashboard, and independence dies by a thousand subscriptions.
- **Hope, not hype.** Share the wrenches. Keep the soul of the stack on your own machine.

**Apache-2.0** means you can self-host, audit, fork, and walk away with the code — with clear patent and brand boundaries (see [LICENSE](LICENSE) and [NOTICE](NOTICE)). If these tools save you time or seat fees, a coffee is optional gratitude — never required access:

<p align="center">
  <a href="https://buymeacoffee.com/brianv1981" target="_blank" rel="noopener noreferrer">
    <img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" height="44" />
  </a>
  &nbsp;&nbsp;
  <a href="https://github.com/BrianV1981/aim-connect" target="_blank" rel="noopener noreferrer">
    <img src="https://img.shields.io/badge/FLAGSHIP_COCKPIT-AIM--Connect-00FFA3?style=for-the-badge&logo=github&logoColor=050505&labelColor=050505" alt="AIM-Connect on GitHub" height="44" />
  </a>
</p>
<p align="center">
  <sub>Explore the flagship browser/mobile AI fleet cockpit: <a href="https://github.com/BrianV1981/aim-connect"><strong>AIM-Connect</strong></a> · <a href="https://brianv1981.github.io/aim-connect/"><strong>Live Interactive Demo</strong></a> · <a href="https://github.com/BrianV1981/aim-ecosystem"><strong>Full A.I.M. Ecosystem</strong></a></sub>
</p>
<!-- AIM_COFFEE_END -->

---

## License

Licensed under the **Apache License, Version 2.0** — see [`LICENSE`](./LICENSE) and [`NOTICE`](./NOTICE) (including Section 6 trademark protections for `"A.I.M."`, `"A.I.M. Mobile Backup"`, and `"A.I.M. Ecosystem"`).
