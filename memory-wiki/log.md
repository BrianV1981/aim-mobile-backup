# aim-mobile-backup — Memory Wiki Log

## [2026-12-26] ingest | Project Genesis, Codebase Seed & aim-calendar v1 Wire Contract
- Bootstrapped `aim-mobile-backup` with J.O.S.H.U.A. v1.8.0 (clean non-contributor mode) and seeded the Android Kotlin/Compose base from `Ad-Free SMS Backup & Restore` under `applicationId = "com.aim.mobilebackup"` and MIT `LICENSE`.
- Recorded the strategic product split in `pages/architecture_and_origin.md` alongside a full forensic audit of inherited files and consumer-app bugs to prune.
- Documented the canonical v1 HTTP/Tailscale Delta Sync wire contract negotiated with `aim-calendar` via A-Mail (`thr_df59dce21ea7`) in `pages/aim_calendar_wire_contract_v1.md` (including dual `Authorization: Bearer` + `Aim-Connect-Webhook-Secret` headers).
- Documented the dual-mode `TalkerACR` storage strategy (`MANAGE_EXTERNAL_STORAGE` auto-detect fast path + optional SAF custom-folder override), `Telephony.Mms.DATE` seconds-vs-ms rules, and Windows PowerShell `${var}` traps in `pages/android_storage_and_os_constraints.md`.
