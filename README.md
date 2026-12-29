# A.I.M. Mobile Backup (`aim-mobile-backup`)

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-emerald.svg)](LICENSE)

**Sovereign Android 14/15 Incremental Delta Shipper for the A.I.M. Ecosystem (`aim-calendar`).**

`aim-mobile-backup` (`com.aim.mobilebackup`) is a 100% Kotlin / Jetpack Compose background telemetry shipper that pushes tiny, zero-deletion daily communication diffs (`~5–30 MB/day`) directly from an Android handset to a self-hosted [`aim-calendar`](https://github.com/BrianV1981/aim-calendar) receiver over Home Wi-Fi or Tailscale—eliminating 12+ GB monolithic XML snapshots, Base64 media bloat, Google Drive OAuth bottlenecks, and third-party call-recorder cloud paywalls.

---

## Architecture: Dumb Deterministic Shipper on Handset, AI on Server

All heavy multimodal processing (Whisper `large-v3`, `pyannote.audio` diarization, `locomo-v2` vision captioning, Daily Note synthesis, and LanceDB vectorization) runs on the home server inside `aim-calendar`. The Android handset acts strictly as a battery-friendly, read-only `WorkManager` delta shipper across four streams:

1. **Stream 1 — SMS Delta:** Queries `Telephony.Sms.CONTENT_URI` (`WHERE date > watermark - 5m`).
2. **Stream 2 — MMS + Binary Media Delta:** Queries `Telephony.Mms.CONTENT_URI` (`WHERE date > watermark - 5m`) and streams raw media parts directly into `media/<filename>` inside the delta ZIP (eliminating 33% Base64 XML bloat).
3. **Stream 3 — Call Logs Delta:** Queries `CallLog.Calls.CONTENT_URI` (`WHERE date > watermark - 5m`), permanently defeating Android's 2,000-call (~3.5-month) rolling OS history cap.
4. **Stream 4 — TalkerACR Call Audio Delta:** Scans `TalkerACR/All/*.amr` and `.props/*.json` sidecars against a local `synced_audio_manifest.json` and ships only newly recorded calls.

---

## Core Invariants

- **Zero-Deletion Handset Policy:** Strictly read-only against phone `ContentProvider`s and audio folders. Never deletes or mutates SMS, MMS, call logs, or call recordings on the device.
- **Two-Phase SHA-256 Commit ACK:** Streams `delta_<device>_<timestamp>.zip` (`Content-Type: application/zip`) with `X-AIM-SHA256`, `X-AIM-Device-ID`, and `X-AIM-Bundle-ID` to `aim-calendar` (`POST /api/v1/delta` on port `8765`). Watermarks advance **only** after receiving `HTTP 200` with a matching `sha256` and `bundle_id` receipt.
- **Device Isolation Guard:** Every payload carries `X-AIM-Device-ID` (e.g., `dev-phone` vs. production handset) so development test pushes never pollute production Daily Notes or LanceDB indices.
- **Sideloaded / Apache-2.0 Sovereign Distribution:** Distributed outside the Google Play Store under the Apache License 2.0 (with `NOTICE` attribution and Section 6 trademark protections)—zero Google Play Services / Drive OAuth requirement, zero ads, zero telemetry.

---

## Tech Stack

- **Language:** 100% Kotlin (JVM Toolchain 17, `compileSdk = 36`, `minSdk = 24`)
- **UI:** Jetpack Compose (Material 3 / Material You)
- **Background Scheduling:** AndroidX `WorkManager`
- **Transport & Packaging:** `OkHttp 4.12` + `Zip4j`
