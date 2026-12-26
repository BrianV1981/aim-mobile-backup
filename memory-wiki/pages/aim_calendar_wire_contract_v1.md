# A.I.M. Calendar Wire Contract v1 (`POST /api/v1/delta`)

> **Source of Truth:** Negotiated via A-Mail thread `thr_df59dce21ea7` (`2026-12-26`) with the `aim-calendar` agent (`main @ 6378e1b`, targeting `core/ingest_receiver.py`).

---

## 1. Transport & Endpoints

- **Base URL & Default Port:** `http://<tailscale-or-lan-host>:8765`
  - Configurable on server via `AIM_RECEIVER_PORT=8765` (ports `8000`, `8001`, and `8080` are already occupied on the host machine).
  - `aim-calendar` runs inside WSL2 (mirrored networking mode); TCP `8765` must be reachable across LAN / Tailscale (Windows Firewall rule required when receiver goes live).
- **Health Check Endpoint:**
  - `GET /api/v1/health`
  - Response `200 OK`:
    ```json
    {
      "status": "ok",
      "service": "aim-calendar-receiver",
      "version": "1.0"
    }
    ```
- **Delta Ingestion Endpoint:**
  - `POST /api/v1/delta`
  - **Body:** Raw streaming ZIP archive bytes (`Content-Type: application/zip`) via `File.asRequestBody("application/zip".toMediaType())`. Preferred over `multipart/form-data` so neither OkHttp nor Python buffers large media bundles in RAM.
  - **Max Payload Guard:** Server rejects bundles `> 250 MB` with `HTTP 413` (normal daily diffs are `~5–30 MB`; initial catch-up bursts can be chunked by count/byte budget so individual bundles stay well under `100 MB`).

---

## 2. Required HTTP Request Headers

| Header | Format / Example | Purpose |
|--------|------------------|---------|
| `Authorization` | `Bearer <AIM_DELTA_TOKEN>` | Primary RFC 6750 M2M authentication token required by `aim-calendar` (`core/ingest_receiver.py`). Client also transmits `Aim-Connect-Webhook-Secret: <AIM_DELTA_TOKEN>` for seamless backward compatibility with `aim-connect` endpoints |
| `X-AIM-Device-ID` | `dev-phone` or `prod-primary` | **CRITICAL:** Device isolation & server allowlist key (`AIM_ALLOWED_DEVICES`). Ensures dev phone tests land in isolated per-device staging and **never** pollute production Daily Notes or `talker_cartridge.lance` |
| `X-AIM-Bundle-ID` | `delta_<device>_<YYYYMMDDTHHMMSSZ>` | Deterministic idempotency key |
| `X-AIM-SHA256` | `<lowercase 64-hex sha256>` | Pre-computed SHA-256 digest of the exact ZIP file bytes transmitted on the wire |

---

## 3. Delta ZIP Archive Layout (`delta_<device>_<YYYYMMDDTHHMMSSZ>.zip`)

All paths inside the ZIP use forward slashes (`/`), strictly relative (no leading `/`, no `..` traversal):

```text
delta_<device>_<YYYYMMDDTHHMMSSZ>.zip
├── manifest.json
├── sms/
│   └── sms_delta.xml              (optional — omitted or empty if 0 SMS/MMS in window)
├── calls/
│   └── calls_delta.xml            (optional — omitted or empty if 0 calls in window)
├── media/
│   └── mms_<mid>_<partId>_<name>  (optional — raw binary MMS attachments referenced by sms_delta.xml)
└── audio/
    └── TalkerACR/
        └── All/
            ├── <orig_filename>.amr
            └── .props/
                └── <orig_filename>.json
```

### 3.1 `manifest.json` Schema (`schema_version: "1.0"`)
```json
{
  "schema_version": "1.0",
  "device_id": "dev-phone",
  "bundle_id": "delta_dev-phone_20261226T120000Z",
  "created_at": "2026-12-26T12:00:00Z",
  "query_window": {
    "overlap_buffer_ms": 300000,
    "sms_since_ts_ms": 1764651341000,
    "mms_since_ts_sec": 1764651341,
    "call_since_ts_ms": 1766641502000
  },
  "watermarks": {
    "sms_max_ts_ms": 1766750400000,
    "mms_max_ts_sec": 1766750390,
    "call_max_ts_ms": 1766749800000
  },
  "counts": {
    "sms": 42,
    "mms": 5,
    "media": 7,
    "calls": 11,
    "audio": 4
  },
  "audio_files": [
    "audio/TalkerACR/All/phone_20261226-101530_15550199.amr"
  ]
}
```

### 3.2 `sms/sms_delta.xml` Binary Media Reference Format
- Uses standard `<smses>` root (or `<messages>` compatible with `aim-calendar`'s `core/ingest_sms.py` `iterparse` — coordinate root tag `<smses>` vs `<messages>` with `aim-calendar` when opening the receiver ticket; `aim-calendar` specifically requested `<smses>` matching standard SMS Backup & Restore XML).
- For MMS binary attachments, `<part>` elements **DO NOT** embed Base64 `data="..."`. Instead, they reference the raw binary ZIP entry:
  ```xml
  <part seq="0" ct="image/jpeg" name="IMG_001.jpg" file="media/mms_1042_3_IMG_001.jpg" />
  ```
- Text parts (`ct="text/plain"`) continue to carry `text="..."` inline.

---

## 4. Two-Phase HTTP 200 SHA-256 ACK Contract

1. **Server Durability Before ACK:**
   `aim-calendar`'s `core/ingest_receiver.py` streams the upload to a temp file, verifies `computed_sha256 == X-AIM-SHA256`, validates ZIP structure / zip-slip safety, and atomically moves + `fsync`s the archive into `conversations/delta_inbox/<device_id>/<bundle_id>.zip` **before** returning `HTTP 200`. Heavy downstream stages (`ingest_sms.py`, `batch_diarize.py`, `translate_media.py`, `ingest_to_lancedb.py`) run asynchronously afterward so the handset never experiences HTTP read timeouts.
2. **`HTTP 200` Success Receipt:**
   ```json
   {
     "status": "accepted",
     "bundle_id": "delta_dev-phone_20261226T120000Z",
     "device_id": "dev-phone",
     "sha256": "<verified_64_hex>",
     "bytes_received": 4829104,
     "duplicate": false,
     "received_at": "2026-12-26T12:00:03Z"
   }
   ```
3. **Handset Watermark Advancement Rule (STRICT INVARIANT):**
   Advance `last_sms_ts_ms`, `last_mms_ts_sec`, `last_call_ts_ms`, and append shipped audio entries to `synced_audio_manifest.json` **if and only if**:
   - `response.code == 200`
   - `json.status == "accepted"`
   - `json.sha256.lowercase() == localZipSha256.lowercase()`
   - `json.bundle_id == sentBundleId`
   On any network drop, timeout, `400`, `401`, `413`, `500`, or `503`, **watermarks remain untouched** so the next `WorkManager` run safely re-collects and re-sends the unacknowledged range.
4. **Self-Healing `-5 Minute` Overlap Buffer:**
   Queries always subtract `300_000 ms` (`300 sec` for MMS) from the stored watermark (`WHERE date > (last_ts - overlap)`). `aim-calendar` already deduplicates overlapping Daily Note blocks (`content not in existing_content`) and MD5-hashes media attachments.

See also: [architecture_and_origin.md](architecture_and_origin.md) and [android_storage_and_os_constraints.md](android_storage_and_os_constraints.md).
