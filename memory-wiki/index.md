# aim-mobile-backup — Memory Wiki Index

Welcome to the persistent memory wiki for **A.I.M. Mobile Backup** (`com.aim.mobilebackup`), the sovereign Android incremental delta shipper for [`aim-calendar`](https://github.com/BrianV1981/aim-calendar).

## Core Architecture & Strategy
- [Architecture, Origin & Inherited Codebase Audit](pages/architecture_and_origin.md) — Why `aim-mobile-backup` split from `Ad-Free SMS Backup & Restore` (MIT vs. GPLv3 Play Store bifurcation), what exists in the seeded Kotlin codebase, and what legacy consumer bloat/bugs to prune.
- [A.I.M. Calendar Wire Contract v1 (`POST /api/v1/delta`)](pages/aim_calendar_wire_contract_v1.md) — Canonical HTTP/Tailscale wire specification negotiated with `aim-calendar` over A-Mail (`thr_df59dce21ea7`): port `8765`, headers, delta ZIP schema, binary MMS references, and two-phase SHA-256 ACK handshake.
- [Android 14/15 Storage, Permissions & Tooling Constraints](pages/android_storage_and_os_constraints.md) — Scoped Storage solutions for `TalkerACR/All` (`.amr` + `.props/*.json`), `READ_RESTRICTED_MESSAGES` RCS breakthrough, Fragment 1.8.6 fix, WSL2 Hyper-V firewall, and Windows PowerShell traps.
- [Sovereign Roadmap, Emerald Matrix UI v2 & Empirical Verification](pages/sovereign_roadmap_and_ui_v2.md) — Live S23 `dev-phone` verification (`v0.1.0 → v0.2.1`), `aim-connect` V4 4-theme design system, and full execution of Issues #2 (`v0.3.0`), #5 (`v0.3.1`), #3 (`v0.4.0`), and #4 (`v0.5.0` — `49/49` unit tests green, pluggable `SyncDestination` + PKCE cloud connectors + `AIMENC1` AES-256-GCM encryption).
- [Device Onboarding SOP — Multi-Phone Isolation & Wireless ADB Setup](pages/device_onboarding_sop.md) — Repeatable multi-phone (`X-AIM-Device-ID`) workspace isolation guide, Samsung Developer options / TalkBack `"Node tree debugging"` / Auto Blocker unlock gotchas, Wireless ADB pairing, and automated handset provisioning steps.
