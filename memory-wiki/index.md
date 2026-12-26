# aim-mobile-backup — Memory Wiki Index

Welcome to the persistent memory wiki for **A.I.M. Mobile Backup** (`com.aim.mobilebackup`), the sovereign Android incremental delta shipper for [`aim-calendar`](https://github.com/BrianV1981/aim-calendar).

## Core Architecture & Strategy
- [Architecture, Origin & Inherited Codebase Audit](pages/architecture_and_origin.md) — Why `aim-mobile-backup` split from `Ad-Free SMS Backup & Restore` (MIT vs. GPLv3 Play Store bifurcation), what exists in the seeded Kotlin codebase, and what legacy consumer bloat/bugs to prune.
- [A.I.M. Calendar Wire Contract v1 (`POST /api/v1/delta`)](pages/aim_calendar_wire_contract_v1.md) — Canonical HTTP/Tailscale wire specification negotiated with `aim-calendar` over A-Mail (`thr_df59dce21ea7`): port `8765`, headers, delta ZIP schema, binary MMS references, and two-phase SHA-256 ACK handshake.
- [Android 14/15 Storage, Permissions & Tooling Constraints](pages/android_storage_and_os_constraints.md) — Scoped Storage solutions for `TalkerACR/All` (`.amr` + `.props/*.json`), `WorkManager` vs. `ROLE_SMS` / `bugle_db` RCS visibility, and Windows PowerShell Kotlin-editing traps.
