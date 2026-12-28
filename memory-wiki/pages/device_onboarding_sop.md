# Device Onboarding SOP — Multi-Phone Isolation & Wireless ADB Setup

> **Updated:** 2026-12-27
> **Scope:** Repeatable onboarding checklist for provisioning additional Android 14/15 handsets (up to N isolated devices) onto **A.I.M. Mobile Backup (`com.aim.mobilebackup`)** + **Talker ACR** + **`aim-calendar`**.

---

## 1. Multi-Phone Isolation Architecture (N Devices, Zero Cross-Contamination)

Every onboarded handset receives its own immutable **`X-AIM-Device-ID`** slug (validated by `DeviceIdValidator`, e.g., `dev-phone`, `prod-primary`, `crew-1`, `office-2`, `sales-3`):

| Layer | Isolation Boundary |
|-------|--------------------|
| **Handset State** | Each phone tracks its own local `delta_watermarks.json`, `synced_audio_manifest.json`, and `sync_history.json`. |
| **`aim-calendar` Receiver** | Every upload is authenticated and routed strictly into `conversations/delta_inbox/<device_id>/delta_<device_id>_<ts>.zip`. Unknown slugs are rejected fail-closed (`HTTP 403`) unless listed in `AIM_ALLOWED_DEVICES`. |
| **WebDAV / S3 / R2 / Cloud PKCE** | Every connector isolates bundles under `<base_or_folder>/<device_id>/delta_<device_id>_<ts>.zip[.aimenc]`. |
| **Staging vs. Production Guard** | `AIM_PROD_DEVICES` on `aim-calendar` separates live production workspaces (e.g., `prod-primary`) from staging/dev phones (`dev-phone`). When adding phones #3–#6+, append each slug to `AIM_ALLOWED_DEVICES` (and map each slug to its own isolated workspace/DB namespace on `aim-calendar`). |

---

## 2. Unlocking Android / Samsung Wireless Debugging (Gotchas Codified)

> **⚠️ COMMON TRAP — "Node tree debugging":** Searching `"debugging"` in Android Settings on a fresh phone only shows **Node tree debugging** (which lives inside TalkBack's Accessibility menu). That means system-level **Developer options** has NOT been unlocked yet!

### Exact Unlock Steps (Samsung One UI / Android 14–15)
1. Open **Settings** → scroll all the way down → tap **About phone**.
2. Tap **Software information**.
3. Tap **Build number** **7 times rapidly** and enter your lock-screen PIN/pattern when prompted (*"Developer mode has been turned on"* banner appears).
4. Go back to the main **Settings** screen → scroll to the very bottom → open **Developer options** (now directly below *About phone*).
5. Scroll to the **Debugging** section and toggle **Wireless debugging** ON.
6. **⚠️ SAMSUNG AUTO BLOCKER TRAP:** If **Wireless debugging** is greyed out or refuses to toggle ON:
   - Confirm the phone is connected to the same Wi-Fi LAN as the workstation.
   - Disable **Auto Blocker** under **Settings → Security and privacy → Auto Blocker** (temporarily during ADB onboarding; note that Auto Blocker also blocks sideloaded APKs and ADB commands).

---

## 3. Pairing & Automated Provisioning Over Wireless ADB

1. On the phone, tap into **Wireless debugging** → tap **Pair device with pairing code**.
2. Note the **IP address & Port** (e.g., `192.168.4.XX:37123`) and the **6-digit Wi-Fi pairing code**.
3. On Windows workstation (PowerShell, inside a single command so the ADB daemon stays alive):
   ```powershell
   $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
   & $adb pair <IP>:<PAIR_PORT> <6_DIGIT_CODE>
   Start-Sleep -Seconds 1
   & $adb devices -l
   ```
   *(mDNS TLS auto-connects the device as `adb-<serial>-..._adb-tls-connect._tcp` immediately after pairing; otherwise run `& $adb connect <IP>:<MAIN_PORT>` using the port shown on the main Wireless debugging screen.)*
4. **Provisioning Sequence (Zero-Deletion Handset Policy):**
   - Sideload latest APK: `& $adb -s <dev> install -r app\build\outputs\apk\debug\aim-mobile-backup-v<X.Y.Z>-debug.apk`
   - Unlock background encrypted RCS reading (Google Messages stays default & RCS stays ON):
     ```powershell
     & $adb -s <dev> shell "appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow"
     ```
   - Grant read-only telemetry permissions (`READ_SMS`, `READ_CALL_LOG`, `READ_CONTACTS`, `POST_NOTIFICATIONS`), `MANAGE_EXTERNAL_STORAGE` (`appops set com.aim.mobilebackup MANAGE_EXTERNAL_STORAGE allow`), and Doze battery exemption (`dumpsys deviceidle whitelist +com.aim.mobilebackup`).
   - Verify **Talker ACR** + **Talker ACR Helper** (`com.talker.acr.helper`) + `AnyCallListenerService` Accessibility Service if call audio is desired (modern Android 14/15 saves to `/sdcard/Documents/TalkerACR/All`; legacy saves to `/sdcard/TalkerACR/All` — `v0.5.3+` auto-detects both!).
   - Configure **Receiver URL**, **Auth Token**, **unique `X-AIM-Device-ID` slug**, **Baseline Cutoff Dates** (critical on phones with `15,000+` historical `.amr` files so old already-diarized recordings are skipped), **Schedule / Instant Auto-Upload**, and verify **Test Health → `200 OK`**.

See also: [android_storage_and_os_constraints.md](android_storage_and_os_constraints.md) and [aim_calendar_wire_contract_v1.md](aim_calendar_wire_contract_v1.md).
