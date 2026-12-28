# aim-mobile-backup — Memory Wiki Log

## [2026-12-26] ingest | Project Genesis, Codebase Seed & aim-calendar v1 Wire Contract
- Bootstrapped `aim-mobile-backup` with J.O.S.H.U.A. v1.8.0 (clean non-contributor mode) and seeded the Android Kotlin/Compose base from `Ad-Free SMS Backup & Restore` under `applicationId = "com.aim.mobilebackup"` and MIT `LICENSE`.
- Recorded the strategic product split in `pages/architecture_and_origin.md` alongside a full forensic audit of inherited files and consumer-app bugs to prune.
- Documented the canonical v1 HTTP/Tailscale Delta Sync wire contract negotiated with `aim-calendar` via A-Mail (`thr_df59dce21ea7`) in `pages/aim_calendar_wire_contract_v1.md` (including dual `Authorization: Bearer` + `Aim-Connect-Webhook-Secret` headers).
- Documented the dual-mode `TalkerACR` storage strategy (`MANAGE_EXTERNAL_STORAGE` auto-detect fast path + optional SAF custom-folder override), `Telephony.Mms.DATE` seconds-vs-ms rules, and Windows PowerShell `${var}` traps in `pages/android_storage_and_os_constraints.md`.

## [2026-12-26] ingest | v0.1.0 → v0.2.1 Shipped, Live S23 Verification, RCS Unlock Breakthrough & Phased Roadmap (#2–#4)
- Completed and promoted Issue #1 (`6ec590c`) plus iterative field-tested releases through `v0.2.1` (`ce63f78`, `23/23` unit tests green, 0 compiler warnings): 4-stream incremental delta shipper, 80 MB MMS chunking + telemetry cutoff date (`19c39ff`), 0-byte idle short-circuit (`ca8baab`), `aim-connect` V4 Emerald Matrix 4-theme UI (`f082425` / `ce63f78`), and dual Restricted RCS unlock options.
- Verified live end-to-end against `aim-calendar`'s systemd `aim-receiver.service` (`192.168.4.20:8765`, `f6c2a54`) from Brian's Samsung Galaxy S23 (`dev-phone`): 25 verified delta bundles (`1.3 GB` historical catch-up + 17 encrypted 1-on-1 RCS messages unlocked via `adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow`) with zero `prod-primary` pollution and zero leftover temp files on handset.
- Created `pages/sovereign_roadmap_and_ui_v2.md` and updated `pages/android_storage_and_os_constraints.md` + `index.md` with Fragment `1.8.6` `requestCode` fix, WSL2 Hyper-V firewall rule, Cloudflare `100 MB` guidance, and Operator-approved phased Roadmap Issues #2 (`v0.3.0`), #3 (`v0.4.0`), and #4 (`v0.5.0`) (dropping "Ask A.I.M." scope creep; adding pluggable pure-OkHttp `SyncDestination` architecture).

## [2026-12-26] ingest | Full Roadmap Shipped (`v0.3.0 → v0.5.0`, Issues #2, #5, #3, #4 Closed, 49/49 Tests Green)
- Promoted Issue #2 (`v0.3.0`, `58897dc`): atomic 200-entry `SyncHistoryStore` + `SyncHistoryScreen`, `docs/USER_GUIDE.md` + offline `UserGuideScreen` + `AimInfoBubble` `ⓘ` popups, failure-only `SyncNotificationHelper`, and 1-tap `BatteryOptimizationHelper`.
- Promoted Issue #5 (`v0.3.1`, `ed0e0a8`): arbitrary custom periodic intervals (`≥ 15m`) + optional 24h `HH:mm` clock alignment (`ScheduleDelayCalculator`) and OS-backed `WorkManager` `ContentUriTrigger` instant call/text auto-upload (`15s`/`30s`/`60s` debounce, auto-re-arming, `SyncExecutionLock` mutex).
- Promoted Issue #3 (`v0.4.0`, `46b678e`): pluggable `SyncDestination` core (`SyncDestinationFactory`), `AimHttpDestination` (4s LAN → Tailscale/Cloudflare failover + `CF-Access-*` headers), pure-OkHttp `WebDavDestination`, and `S3CompatibleDestination` + `AwsSigV4Signer`.
- Promoted Issue #4 (`v0.5.0`, `6e328f6`): Play-Services-free RFC 7636 OAuth 2.0 PKCE engine (`com.aim.mobilebackup://oauth2redirect`), pure-OkHttp `GoogleDriveDestination`, `DropboxDestination`, and `OneDriveDestination` connectors, plus optional streaming `AIMENC1` AES-256-GCM envelope encryption (`BundleEncryptor`). Updated `pages/sovereign_roadmap_and_ui_v2.md` and `index.md`.

## [2026-12-27] ingest | Device Onboarding SOP, Samsung Wireless Debugging Gotchas & v0.5.3 Dual TalkerACR Path
- Promoted UI polish (`v0.5.1` `871edd1`, `v0.5.2` `7dbac25`) and dual TalkerACR path auto-detection (`v0.5.3` `3bdac72`, `51/51` unit tests green: auto-scans both `Documents/TalkerACR/All` and legacy `TalkerACR/All`).
- Created `pages/device_onboarding_sop.md` codifying multi-phone `X-AIM-Device-ID` isolation, Samsung Developer Options unlock (`Build number x7`, TalkBack `"Node tree debugging"` search trap, and `Auto Blocker` trap), Wireless ADB pairing, and automated provisioning steps.
