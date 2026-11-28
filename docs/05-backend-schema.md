# Grab'em — Data, Local Storage & Integration Schema

> **Document ID:** `05-backend-schema`  
> **Status:** Locked Data & Boundary Contract (Pre-Implementation Plan Gate)  
> **Upstream Specs:** [`docs/02-prd.md`](file:///Users/thebass/Projects/grabem/docs/02-prd.md) · [`docs/03-app-flow.md`](file:///Users/thebass/Projects/grabem/docs/03-app-flow.md) · [`docs/04-trd.md`](file:///Users/thebass/Projects/grabem/docs/04-trd.md)

---

## 1. Local SQLite / Room Database Schema (`GrabemDatabase`)

- **Database Name:** `grabem_core.db` (Version `1`, `exportSchema = true` -> `core/data/schemas/`)
- **Concurrency & Journaling:** SQLite WAL (`JournalMode.WRITE_AHEAD_LOGGING`) enabled so background `WorkManager` download progress writes never block Vault reads on the UI thread.
- **Timestamps:** All timestamps stored as `INTEGER` (`Long` UTC epoch milliseconds) for index-friendly sorting and timezone independence.

### 1.1 Entity-Relationship Diagram (ERD)

```mermaid
erDiagram
    download_batches ||--|{ download_items : "1 batch owns N items"
    download_items ||--o| vault_entries : "0..1 indexed on completion"

    download_batches {
        TEXT batch_id PK
        TEXT source_url
        TEXT platform
        TEXT title
        TEXT author
        TEXT thumbnail_url
        INTEGER total_items
        INTEGER completed_items
        TEXT status
        INTEGER created_at
        INTEGER updated_at
    }

    download_items {
        TEXT item_id PK
        TEXT batch_id FK
        TEXT media_type
        TEXT engine_used
        TEXT format_id
        TEXT quality_label
        TEXT mime_type
        INTEGER file_size_bytes
        INTEGER downloaded_bytes
        REAL progress_percent
        TEXT status
        TEXT error_code
        TEXT error_message
        TEXT work_manager_id
        TEXT mediastore_uri
        TEXT local_filename
        INTEGER retry_count
        INTEGER created_at
        INTEGER completed_at
    }

    vault_entries {
        TEXT entry_id PK
        TEXT item_id FK
        TEXT platform
        TEXT media_type
        TEXT title
        TEXT author
        TEXT tags_json
        INTEGER is_favorite
        INTEGER duration_ms
        TEXT resolution_label
        INTEGER file_size_bytes
        TEXT mime_type
        TEXT mediastore_uri
        TEXT local_filename
        INTEGER is_missing_on_disk
        INTEGER is_deleted
        INTEGER created_at
    }

    platform_sessions {
        TEXT platform PK
        TEXT domain
        INTEGER is_authenticated
        INTEGER last_synced_at
        TEXT encrypted_cookie_filename
        TEXT cookie_status
    }

    extractor_versions {
        TEXT package_name PK
        TEXT bundled_version
        TEXT ota_version
        TEXT sha256_hash
        TEXT install_path
        INTEGER last_checked_at
        INTEGER is_active
    }
```

### 1.2 Shared Domain Enums (Room `TypeConverter` as `TEXT`)

- **`Platform`:** `YOUTUBE`, `INSTAGRAM`, `THREADS`, `X`, `TIKTOK`, `REDDIT`, `BLUESKY`, `DISCORD`, `LINE`, `GENERIC`
- **`MediaType`:** `VIDEO`, `AUDIO`, `IMAGE`
- **`EngineUsed`:** `YT_DLP`, `GALLERY_DL`, `WEBVIEW`, `DIRECT`, `COBALT`
- **`BatchStatus`:** `QUEUED`, `RUNNING`, `COMPLETED`, `PARTIAL_FAILURE`, `FAILED`, `PAUSED`, `CANCELLED`
- **`ItemStatus`:** `QUEUED`, `RESOLVING`, `DOWNLOADING`, `MUXING`, `PAUSED`, `COMPLETED`, `FAILED`, `CANCELLED`
- **`CookieStatus`:** `PUBLIC_ONLY`, `ACTIVE`, `EXPIRING_SOON`, `EXPIRED`

### 1.3 Table Definitions, Keys, Foreign Keys & Indexes

#### Table 1: `download_batches`
Parent entity representing either a single-item grab or a multi-item carousel/Photo-Mode batch.

| Column | SQL Type | Kotlin Type | Constraints & Indexes | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `batch_id` | `TEXT` | `String` | `PRIMARY KEY NOT NULL` | UUIDv4 generated on enqueue. |
| `source_url` | `TEXT` | `String` | `NOT NULL` | Normalized canonical post URL (or `share://direct-media` for Flow C). |
| `platform` | `TEXT` | `Platform` | `NOT NULL` | `INDEX idx_batches_platform_status (platform, status)` |
| `title` | `TEXT` | `String` | `NOT NULL` | Sanitized post caption / title (fallback: platform + timestamp). |
| `author` | `TEXT` | `String?` | `NULL` | `@handle` or channel name when available. |
| `thumbnail_url` | `TEXT` | `String?` | `NULL` | Cover thumbnail URL for Queue card Coil preview. |
| `total_items` | `INTEGER` | `Int` | `NOT NULL DEFAULT 1` | Total child items selected in Picker. |
| `completed_items` | `INTEGER` | `Int` | `NOT NULL DEFAULT 0` | Atomically recalculated from `download_items`. |
| `status` | `TEXT` | `BatchStatus` | `NOT NULL` | Aggregate state (`PARTIAL_FAILURE` when `0 < completed < total` & rest failed). |
| `created_at` | `INTEGER` | `Long` | `NOT NULL` | `INDEX idx_batches_created_at (created_at DESC)` |
| `updated_at` | `INTEGER` | `Long` | `NOT NULL` | Updated on every child status transition. |

#### Table 2: `download_items`
Child media units linked to `download_batches`. Persists canonical metadata so workers can re-resolve expiring CDN URLs right before transfer (`docs/04-trd.md` §3.2).

| Column | SQL Type | Kotlin Type | Constraints & Indexes | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `item_id` | `TEXT` | `String` | `PRIMARY KEY NOT NULL` | UUIDv4 per child file. |
| `batch_id` | `TEXT` | `String` | `NOT NULL`, `FK -> download_batches(batch_id) ON DELETE CASCADE` | `INDEX idx_items_batch_id (batch_id)` |
| `media_type` | `TEXT` | `MediaType` | `NOT NULL` | `VIDEO`, `AUDIO`, or `IMAGE`. |
| `engine_used` | `TEXT` | `EngineUsed` | `NOT NULL` | `YT_DLP`, `GALLERY_DL`, `WEBVIEW`, `DIRECT`, or `COBALT`. |
| `format_id` | `TEXT` | `String?` | `NULL` | Engine format selector (e.g., `137+140`, `bestvideo+bestaudio`, `orig`, `slide_02`). |
| `quality_label` | `TEXT` | `String` | `NOT NULL` | Display chip label (e.g., `1080p MP4`, `320k MP3`, `ORIG JPG`). |
| `mime_type` | `TEXT` | `String` | `NOT NULL` | Target output MIME (`video/mp4`, `audio/mpeg`, `image/jpeg`). |
| `file_size_bytes` | `INTEGER` | `Long` | `NOT NULL DEFAULT 0` | Known or estimated total bytes (`0` if unknown pre-transfer). |
| `downloaded_bytes` | `INTEGER` | `Long` | `NOT NULL DEFAULT 0` | Current bytes written to `.part` file for Range resume. |
| `progress_percent` | `REAL` | `Float` | `NOT NULL DEFAULT 0f` | `0.0f` to `100.0f`. |
| `status` | `TEXT` | `ItemStatus` | `NOT NULL` | `INDEX idx_items_status (status)` |
| `error_code` | `TEXT` | `String?` | `NULL` | Standardized code (`AUTH_REQUIRED`, `EXPIRED_CDN`, `DRM_PROTECTED`, etc.). |
| `error_message` | `TEXT` | `String?` | `NULL` | Human-readable recovery message (never raw stack trace). |
| `work_manager_id` | `TEXT` | `String?` | `NULL` | `WorkRequest.id.toString()` for cancellation/observation. |
| `mediastore_uri` | `TEXT` | `String?` | `NULL` | Populated only after atomic `MediaStore`/`SAF` publish. |
| `local_filename` | `TEXT` | `String` | `NOT NULL` | Collision-safe sanitized filename (e.g., `ig_creator_20261128_01.mp4`). |
| `retry_count` | `INTEGER` | `Int` | `NOT NULL DEFAULT 0` | Transient retry counter (max `3`). |
| `created_at` | `INTEGER` | `Long` | `NOT NULL` | UTC epoch ms. |
| `completed_at` | `INTEGER` | `Long?` | `NULL` | UTC epoch ms on `COMPLETED`. |

#### Table 3: `vault_entries`
Dedicated read-optimized gallery index for **The Vault** (`60fps` search, platform filtering, favorites, and disk-sync integrity without scanning `download_items` history).

| Column | SQL Type | Kotlin Type | Constraints & Indexes | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `entry_id` | `TEXT` | `String` | `PRIMARY KEY NOT NULL` | UUIDv4. |
| `item_id` | `TEXT` | `String?` | `NULL`, `FK -> download_items(item_id) ON DELETE SET NULL` | `UNIQUE INDEX idx_vault_item_id (item_id)` |
| `platform` | `TEXT` | `Platform` | `NOT NULL` | `INDEX idx_vault_filter (is_deleted, platform, media_type, created_at DESC)` |
| `media_type` | `TEXT` | `MediaType` | `NOT NULL` | `VIDEO`, `AUDIO`, or `IMAGE`. |
| `title` | `TEXT` | `String` | `NOT NULL` | Indexed for `LIKE '%query%'` / FTS search. |
| `author` | `TEXT` | `String?` | `NULL` | Searchable creator handle. |
| `tags_json` | `TEXT` | `String` | `NOT NULL DEFAULT '[]'` | JSON array of user/auto tags (e.g., `["carousel","line-chat"]`). |
| `is_favorite` | `INTEGER` | `Boolean` | `NOT NULL DEFAULT 0` | `INDEX idx_vault_favorite (is_favorite, created_at DESC)` |
| `duration_ms` | `INTEGER` | `Long?` | `NULL` | Media duration for `VIDEO`/`AUDIO` badge overlay (`02:14`). |
| `resolution_label` | `TEXT` | `String?` | `NULL` | e.g., `1080×1920`, `4K`, `320kbps`. |
| `file_size_bytes` | `INTEGER` | `Long` | `NOT NULL` | Exact finalized disk size. |
| `mime_type` | `TEXT` | `String` | `NOT NULL` | Exact MediaStore MIME type. |
| `mediastore_uri` | `TEXT` | `String` | `NOT NULL UNIQUE` | `content://media/external/...` or SAF document URI. |
| `local_filename` | `TEXT` | `String` | `NOT NULL` | Display filename. |
| `is_missing_on_disk` | `INTEGER` | `Boolean` | `NOT NULL DEFAULT 0` | Flagged `1` if `ContentResolver.openAssetFileDescriptor` fails during Vault sync. |
| `is_deleted` | `INTEGER` | `Boolean` | `NOT NULL DEFAULT 0` | Soft-delete flag (cleared on `"Remove Entry"` or confirmed disk delete). |
| `created_at` | `INTEGER` | `Long` | `NOT NULL` | UTC epoch ms (`DESC` sort default). |

#### Table 4: `platform_sessions`
Stores **metadata only**—never plaintext cookies, tokens, or credentials.

| Column | SQL Type | Kotlin Type | Constraints & Indexes | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `platform` | `TEXT` | `Platform` | `PRIMARY KEY NOT NULL` | One row per supported platform (`INSTAGRAM`, `X`, `YOUTUBE`, etc.). |
| `domain` | `TEXT` | `String` | `NOT NULL` | Canonical cookie scope (e.g., `.instagram.com`, `.x.com`). |
| `is_authenticated` | `INTEGER` | `Boolean` | `NOT NULL DEFAULT 0` | `true` when encrypted cookie file holds valid auth keys. |
| `last_synced_at` | `INTEGER` | `Long?` | `NULL` | UTC epoch ms of last WebView or `cookies.txt` sync. |
| `encrypted_cookie_filename` | `TEXT` | `String?` | `NULL` | Relative filename inside `filesDir/cookie_vault/` (e.g., `instagram.cookies.enc`). |
| `cookie_status` | `TEXT` | `CookieStatus` | `NOT NULL DEFAULT 'PUBLIC_ONLY'` | Drives Platform Cookie Status Badges (`ACTIVE`, `EXPIRING_SOON`, `EXPIRED`, `PUBLIC_ONLY`). |

#### Table 5: `extractor_versions`
Tracks bundled APK baseline vs. OTA-installed pure-Python wheels in `filesDir/py_updates/`.

| Column | SQL Type | Kotlin Type | Constraints & Indexes | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `package_name` | `TEXT` | `String` | `PRIMARY KEY NOT NULL` | `"yt-dlp"` or `"gallery-dl"`. |
| `bundled_version` | `TEXT` | `String` | `NOT NULL` | Version compiled into APK via Chaquopy `pip`. |
| `ota_version` | `TEXT` | `String?` | `NULL` | Currently promoted OTA version (`null` if running bundled). |
| `sha256_hash` | `TEXT` | `String?` | `NULL` | Verified SHA-256 hex digest of promoted `.whl`. |
| `install_path` | `TEXT` | `String?` | `NULL` | Path under `filesDir/py_updates/active/<pkg>/`. |
| `last_checked_at` | `INTEGER` | `Long?` | `NULL` | UTC epoch ms of last manifest query. |
| `is_active` | `INTEGER` | `Boolean` | `NOT NULL DEFAULT 0` | `true` if `ota_version` passed smoke-test and is prepended to `sys.path`. |

### 1.4 Room Migration Strategy

- **No `fallbackToDestructiveMigration()` in Release:** User Vault indexes and queue history must survive all app upgrades.
- **Schema Export:** `ksp { arg("room.schemaLocation", "$projectDir/schemas") }` commits every version's JSON schema to VCS.
- **Forward-Only Rules:** Additive nullable/defaulted columns use Room `@AutoMigration(from = X, to = Y)`; table splits or index changes (e.g., FTS4/FTS5 `vault_entries_fts` virtual table in v2) use explicit tested `Migration(from, to)` classes validated via `MigrationTestHelper` in instrumentation tests.

---

## 2. Preferences Schema (Jetpack DataStore)

Stored via Jetpack **Preferences DataStore** (`grabem_user_prefs.preferences_pb` in `filesDir/datastore/`). Sensitive credentials are **never** placed in DataStore.

| Preference Key | DataStore Type | Default Value | Allowed Values / Bounds | Purpose |
| :--- | :--- | :--- | :--- | :--- |
| `default_video_resolution` | `stringPreferencesKey` | `"1080p"` | `"best"`, `"2160p"`, `"1080p"`, `"720p"`, `"480p"` | Pre-selected chip in Format & Carousel Picker. |
| `preferred_audio_format` | `stringPreferencesKey` | `"m4a"` | `"m4a"`, `"mp3"`, `"opus"` | Default target container for Audio-Only / TikTok slideshows. |
| `wifi_only_downloads` | `booleanPreferencesKey` | `true` | `true` / `false` | Maps to `WorkManager` `NetworkType.UNMETERED` constraint. |
| `max_concurrent_downloads` | `intPreferencesKey` | `2` | `1..4` (clamped; per-host capped at `2`) | Controls `WorkManager` / active worker semaphore. |
| `sleep_interval_min_sec` | `floatPreferencesKey` | `1.0f` | `0.8f..5.0f` (locked `>= 0.8f` when authenticated) | Lower bound for `--sleep-interval` anti-ban jitter. |
| `sleep_interval_max_sec` | `floatPreferencesKey` | `3.0f` | `1.5f..10.0f` (`>= min + 0.5f`) | Upper bound for `--max-sleep-interval` jitter. |
| `clipboard_auto_detect` | `booleanPreferencesKey` | `true` | `true` / `false` | Enables foreground `ClipboardManager` URL pill check. |
| `saf_output_tree_uri` | `stringPreferencesKey` | `""` | Empty (`MediaStore` default) or persisted `content://` tree URI | Custom user download folder override. |
| `cobalt_enabled` | `booleanPreferencesKey` | `false` | `true` / `false` | **Off by default.** Enables optional Cobalt fallback CTA. |
| `cobalt_base_url` | `stringPreferencesKey` | `""` | Validated `https://...` (or user-confirmed LAN `http://`) | Self-hosted Cobalt v10 instance URL. |
| `ota_auto_update_channel` | `stringPreferencesKey` | `"stable"` | `"stable"`, `"nightly"`, `"manual_only"` | Controls automatic Wi-Fi OTA `.whl` checks (`yt-dlp`/`gallery-dl`). |

---

## 3. Kotlin <-> Python JSON Contract Schemas (`v1.0`)

All communication across the Chaquopy bridge (`grabem_bridge.py`) uses UTF-8 JSON strings serialized via `kotlinx.serialization` (Kotlin) and `json.dumps` / `json.loads` (Python 3.13). Every response envelope carries `schema_version: "1.0"` and `ok: boolean`.

### 3.1 Standardized Error Envelope & Error Codes

```json
{
  "schema_version": "1.0",
  "ok": false,
  "error": {
    "code": "AUTH_REQUIRED",
    "message": "Instagram requires an authenticated session to view this Story.",
    "platform": "INSTAGRAM",
    "retryable": false,
    "http_status": 401
  }
}
```

| `error.code` | Retryable | Trigger Condition | Downstream App Flow / UI Action |
| :--- | :---: | :--- | :--- |
| `AUTH_REQUIRED` | `false` | `401`/`403`, login wall redirect, IG Stories/private post | Triggers **Flow D** (`Sign In` WebView -> Cookie Vault -> retry). |
| `RATE_LIMITED` | `true` | `HTTP 429`, `"Please wait a few minutes"`, `checkpoint_required` | Triggers per-host exponential backoff (`30s -> 120s`) + warning banner. |
| `UNSUPPORTED_URL` | `false` | Unknown domain, text-only post, no media streams found | Triggers **Flow E** (`Open in Grab'em Browser` sniffer / optional Cobalt). |
| `EXPIRED_CDN` | `false` | `403`/`404`/`410` on signed asset or Discord `ex=` elapsed | Prompts user to re-share or re-probe original post URL. |
| `GEO_BLOCKED` | `false` | Region/country restriction reported by platform extractor | Displays clear region-lock message; no infinite retry. |
| `DRM_PROTECTED` | `false` | Widevine/PlayReady/ClearKey PSSH or `SAMPLE-AES` DRM manifest | Hard stop; displays *"DRM-protected stream cannot be grabbed."* |
| `NETWORK_ERROR` | `true` | Socket timeout, DNS failure, TLS reset, connection drop | Auto-retries (max `3`) or pauses until connectivity returns. |

### 3.2 `probe_url(request_json)` — Metadata & Format Discovery

**Kotlin -> Python Request:**
```json
{
  "schema_version": "1.0",
  "job_id": "probe-7f3a9c",
  "url": "https://www.instagram.com/p/Cx9Example/",
  "engine_hint": "AUTO",
  "cookies_path": "/data/user/0/com.grabem.app/cache/ephemeral_cookies/abc.txt",
  "sleep_min_sec": 1.0,
  "sleep_max_sec": 3.0,
  "timeout_sec": 20
}
```
*(Note: `cookies_path` is `null` if no session exists for the domain.)*

**Python -> Kotlin Success Response (`ok: true`):**
```json
{
  "schema_version": "1.0",
  "ok": true,
  "platform": "INSTAGRAM",
  "engine_used": "GALLERY_DL",
  "canonical_url": "https://www.instagram.com/p/Cx9Example/",
  "title": "Weekend Studio Set",
  "author": "@creator_handle",
  "thumbnail_url": "https://scontent.../cover.jpg",
  "is_carousel": true,
  "items": [
    {
      "item_index": 0,
      "media_type": "IMAGE",
      "thumbnail_url": "https://scontent.../slide1.jpg",
      "duration_ms": null,
      "formats": [
        {
          "format_id": "orig",
          "quality_label": "Original (1440×1800)",
          "ext": "jpg",
          "mime_type": "image/jpeg",
          "width": 1440,
          "height": 1800,
          "estimated_bytes": 842100,
          "requires_muxing": false
        }
      ]
    },
    {
      "item_index": 1,
      "media_type": "VIDEO",
      "thumbnail_url": "https://scontent.../slide2_thumb.jpg",
      "duration_ms": 18400,
      "formats": [
        {
          "format_id": "best_1080p",
          "quality_label": "1080p MP4",
          "ext": "mp4",
          "mime_type": "video/mp4",
          "width": 1080,
          "height": 1920,
          "estimated_bytes": 12450000,
          "requires_muxing": false
        }
      ]
    }
  ],
  "slideshow_audio": null
}
```
*(For TikTok Photo-Mode, `slideshow_audio` carries `{ "format_id": "audio_mp3", "quality_label": "Slideshow Audio (MP3)", "ext": "mp3", "mime_type": "audio/mpeg", "estimated_bytes": 1420000 }`.)*

### 3.3 `resolve_direct_urls(request_json)` — Just-in-Time Worker Resolution

Called **inside `WorkManager` immediately prior to downloading** to defeat expiring CDN signatures (`docs/04-trd.md` §3.2).

**Kotlin -> Python Request:**
```json
{
  "schema_version": "1.0",
  "job_id": "item-92b1e4",
  "canonical_url": "https://www.reddit.com/r/androiddev/comments/xyz/",
  "engine_used": "YT_DLP",
  "item_index": 0,
  "format_id": "137+140",
  "cookies_path": null
}
```

**Python -> Kotlin Response (`ok: true`):**
```json
{
  "schema_version": "1.0",
  "ok": true,
  "streams": [
    {
      "role": "VIDEO",
      "url": "https://v.redd.it/xyz/DASH_1080.mp4",
      "mime_type": "video/mp4",
      "headers": {
        "User-Agent": "Mozilla/5.0 ...",
        "Referer": "https://www.reddit.com/"
      },
      "expires_at_epoch_ms": null
    },
    {
      "role": "AUDIO",
      "url": "https://v.redd.it/xyz/DASH_AUDIO_128.mp4",
      "mime_type": "audio/mp4",
      "headers": { "User-Agent": "Mozilla/5.0 ..." },
      "expires_at_epoch_ms": null
    }
  ],
  "requires_muxing": true,
  "target_ext": "mp4"
}
```
*(Roles: `SINGLE`, `VIDEO`, `AUDIO`, `HLS_PLAYLIST`. When `streams` returns `VIDEO` + `AUDIO`, Kotlin downloads both via OkHttp with Range resume and merges them locally via Tier-1 Media3 `Transformer`.)*

### 3.4 `download_media(request_json, progress_callback)` — Python-Driven Transfer Hook

Used when protocol handling (e.g., `yt-dlp` fragment/HLS downloader or authenticated `gallery-dl` session) executes directly inside Python.

**Kotlin -> Python Request:**
```json
{
  "schema_version": "1.0",
  "job_id": "item-44c0a1",
  "canonical_url": "https://www.tiktok.com/@user/video/7400000",
  "format_id": "download_no_watermark",
  "output_part_path": "/data/user/0/com.grabem.app/cache/partial_downloads/item-44c0a1.part",
  "cookies_path": null,
  "sleep_min_sec": 1.0,
  "sleep_max_sec": 3.0
}
```

**Python -> Kotlin `PyProgressCallback.onProgress(json_str)` Payload (throttled `>= 250ms`):**
```json
{
  "schema_version": "1.0",
  "job_id": "item-44c0a1",
  "status": "DOWNLOADING",
  "downloaded_bytes": 6420100,
  "total_bytes": 12840200,
  "speed_bytes_per_sec": 4210000.0,
  "eta_seconds": 2
}
```
- **Cancellation Return:** If Kotlin's `ActiveBridgeRegistry.isCancelled(job_id)` flips `true`, the hook raises `GrabCancelledError`, returning `{ "ok": false, "error": { "code": "CANCELLED", "retryable": false } }`.

---

## 4. Optional Self-Hosted Cobalt API v10 Fallback Contract

Disabled by default (`cobalt_enabled = false`). Activated **only** when headless local extraction + browser fallback are bypassed or chosen by the user, and **never** receives `CookieVault` credentials.

### 4.1 Request Specification (`POST {cobalt_base_url}/`)

**Headers:**
```http
Accept: application/json
Content-Type: application/json
User-Agent: Grabem-Android/1.0
```
*(Optional `Authorization: Api-Key <user_key>` only if the user's self-hosted Cobalt instance enforces key auth.)*

**Request Payload:**
```json
{
  "url": "https://www.threads.net/@user/post/Cx123",
  "videoQuality": "1080",
  "audioFormat": "mp3",
  "downloadMode": "auto",
  "filenameStyle": "basic",
  "disableMetadata": false
}
```
- `downloadMode`: `"auto"` (default) or `"audio"` (when user toggled `Audio-Only` in Picker).
- `videoQuality`: Mapped from DataStore (`"max"`, `"2160"`, `"1080"`, `"720"`, `"480"`).

### 4.2 Polymorphic Response Parsing (`status` Discriminator)

1. **`tunnel` or `redirect` (Single Media):**
   ```json
   {
     "status": "tunnel",
     "url": "https://cobalt.myhost.local/tunnel?id=...",
     "filename": "threads_cx123.mp4"
   }
   ```
   -> Maps to a single `StreamDescriptor(role = SINGLE, url = response.url)` downloaded by OkHttp directly to `.part` -> `MediaStore`.

2. **`picker` (Carousels & TikTok Photo-Mode):**
   ```json
   {
     "status": "picker",
     "audio": "https://cobalt.myhost.local/tunnel?id=audio1",
     "audioFilename": "tiktok_sound.mp3",
     "picker": [
       { "type": "photo", "url": "https://...", "thumb": "https://..." },
       { "type": "video", "url": "https://...", "thumb": "https://..." }
     ]
   }
   ```
   -> Maps `picker[]` entries into selectable Carousel Picker tiles (`photo` -> `IMAGE`, `video`/`gif` -> `VIDEO`) plus optional `audio` track (`AUDIO`).

3. **`local-processing` (Cobalt v10 Client-Side Merge Hint):**
   ```json
   {
     "status": "local-processing",
     "type": "merge",
     "tunnel": ["https://.../video.mp4", "https://.../audio.m4a"],
     "output": { "type": "video/mp4", "filename": "output.mp4" }
   }
   ```
   -> Maps `tunnel[0]` (`VIDEO`) and `tunnel[1]` (`AUDIO`) directly into Grab'em's **Tier-1 Media3 `Transformer` muxer** (`docs/04-trd.md` §4).

4. **`error`:**
   ```json
   {
     "status": "error",
     "error": { "code": "error.api.content.post.private" }
   }
   ```
   -> Normalized via `CobaltErrorMapper` to standardized Grab'em error codes (`*.private` -> `AUTH_REQUIRED`, `*.rate_limit` -> `RATE_LIMITED`, `*.unsupported` -> `UNSUPPORTED_URL`).

### 4.3 Timeout & Retry Policy

- **Timeouts:** `connectTimeout = 10s`, `readTimeout = 25s`, `writeTimeout = 10s` on `POST /`. Tunnel byte transfers use streaming `readTimeout = 45s` with `Range` resume support where upstream allows.
- **Retries:** Maximum **`2` retries** with jittered backoff (`1.5s`, `3.5s`) **only** on `IOException` / HTTP `502`/`503`/`504`. Never auto-retry `4xx` or `status == "error"` responses (except surfacing `RATE_LIMITED` cooldown).
