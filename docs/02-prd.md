# Grab'em — Product Requirements Document (PRD)

> **Document ID:** `02-prd`  
> **Status:** Locked Product Specification (Pre-App-Flow Gate)  
> **UI/UX Contract:** [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md)  
> **Target Deliverable:** Native Android APK (Android 8.0 / API 26+, Edge-to-Edge Jetpack Compose, True OLED Dark Mode)

---

## 1. Executive Summary

### 1.1 Problem Statement
Mobile users routinely encounter videos, photo carousels, audio clips, and chat media across fragmented social and messaging apps (Instagram, Threads, X, TikTok, Reddit, Bluesky, Discord, LINE, YouTube) that either block native saving, inject intrusive watermarks, split video/audio streams (DASH/HLS), or rely on short-lived signed CDN URLs. Existing Android downloaders are predominantly ad-bloated, rely on remote scraping servers that compromise user privacy, lack multi-photo carousel selection, or fail on authenticated content.

### 1.2 Proposed Solution
**Grab'em** is a local-first, Snaptube-style native Android media downloader and offline vault engineered with **Real / True OLED Dark Mode** ([`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md)). It resolves, muxes, and saves videos, audio tracks, single images, and multi-photo carousels directly to the device Gallery (`MediaStore` / SAF) via direct URL paste, native Android Share-sheet intake (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`), and an embedded Chromium browser with silent stream sniffing and encrypted local Cookie Vault authentication.

### 1.3 Success Criteria (Measurable KPIs)

| Metric | Target | Verification Method |
| :--- | :--- | :--- |
| **Extraction Resolution Latency** | `≤ 3.0s` median time from URL submission to Format Picker display on standard broadband (`≥ 25 Mbps`) for supported public URLs. | Automated integration timing harness across fixture URLs. |
| **Core Extraction Success Rate (P0)** | `≥ 95%` pass rate across public test fixtures for YouTube, TikTok, Instagram, X, and Reddit on latest OTA extractor bundle. | Regression suite against live/mocked extractor fixtures. |
| **Local-First Privacy Compliance** | `0` outbound telemetry/analytics packets and `0` third-party URL relays when optional self-hosted Cobalt fallback is disabled (default). | Packet/proxy inspection (`mitmproxy` / OkHttp interceptor audit). |
| **Background Queue Reliability** | `100%` of interrupted downloads resume or recover cleanly across process death / network drop without corrupting finalized Gallery files. | WorkManager instrumentation & network-toggle fault injection tests. |
| **UI & Accessibility Compliance** | `100%` adherence to [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md) (`#050505` canvas, `48dp` min touch targets, WCAG 2.2 AA contrast). | Compose UI tests + `android layout` / Accessibility Scanner audit. |

### 1.4 Scope & Non-Goals

**In Scope:**
- Native Android APK targeting API 26–35+ (`minSdk = 26`, `targetSdk = 35`).
- Local metadata resolution, DASH/HLS muxing, gallery export, offline Vault playback, encrypted Cookie Vault, embedded Chromium browser tab, and OTA extractor engine updates.

**Explicit Non-Goals (Out of Scope):**
- **No DRM Circumvention:** Widevine, FairPlay, ClearKey, or encrypted subscription streams (Netflix, Spotify, paid PPV) will **never** be bypassed; Grab'em detects DRM manifests and surfaces a clear unsupported error.
- **No Cloud Hosting / Remote Relay SaaS:** Grab'em operates no first-party backend proxy for scraping or storing user media.
- **No iOS / Desktop Client:** Android native APK only in v1.x.
- **No Built-In Video Editor / Transcoder Studio:** Stream remuxing (e.g., Reddit DASH video+audio -> `.mp4`, audio extraction -> `.mp3`/`.m4a`) is supported; non-linear timeline editing, filters, or AI upscaling are excluded.
- **No Automated Unattended Scraping / Bot Farms:** Grab'em only acts on explicit user-initiated URLs, Share-sheet intents, or active browser sessions.

---

## 2. Domain Glossary & User Personas

### 2.1 Canonical Domain Terms
- **Grab:** User action of submitting a URL, Share-sheet item, or sniffed stream to extract and save media.
- **Active Queue:** Background download pipeline (`WorkManager` foreground service) displaying live progress via the **Claw-Grip Progress Bar**.
- **Format & Carousel Picker:** Modal bottom sheet presenting resolved media streams, quality/audio options, and multi-item carousel/gallery tile selection.
- **The Vault:** Grab'em's indexed local media library backed by device Gallery (`MediaStore` / SAF) with search, platform filtering, and an integrated OLED Media3 player.
- **Cookie Vault:** Android Keystore / EncryptedSharedPreferences-backed local store holding user-authenticated WebView session cookies per platform.
- **OTA Extractor Engine:** Updatable local extraction runtime/definitions (e.g., `yt-dlp` / platform parser scripts) checkable via GitHub/manifest release without requiring a full APK reinstall.

### 2.2 Target User Personas
1. **The Cross-Platform Archivist:** Saves Reels, Threads clips, `:orig` X art sets, and TikTok photo slideshows into organized device albums without watermarks or compression.
2. **The Chat & Community Collector:** Receives videos, memes, and CDN attachments in LINE private chats or Discord channels and needs one-tap Share-sheet capture before Discord CDN signatures expire.
3. **The Commuter / Offline Listener:** Extracts clean audio tracks from YouTube essays, X Spaces, or TikTok slideshow soundtracks for offline playback in **The Vault**.

---

## 3. Supported Platforms & Media Types Matrix

| Platform | Priority | Supported Media Types | Auth / Session Mechanism | Technical Handling & Edge Rules |
| :--- | :---: | :--- | :--- | :--- |
| **YouTube** | **P0** | Adaptive video+audio streams (`2160p`–`360p`), Shorts, audio-only extraction (`.m4a` / `.mp3` / `.opus`) | Optional Cookie Vault (age-gated / member-accessible via WebView) | Auto-mux separate adaptive video + audio tracks locally into `.mp4`; extract pure audio track when audio-only is toggled. |
| **Instagram** | **P0** | Reels, feed videos, single photos, multi-photo/video carousels, Stories | Cookie Vault recommended/required for Stories & private followed accounts | Parse carousel media arrays (`edge_sidecar_to_children` / API equivalent) so user can pick individual slides or **Download All**. |
| **TikTok** | **P0** | Watermark-free `.mp4` videos, Photo-Mode slideshows (all slide images + accompanying `.mp3` audio track) | Optional Cookie Vault for region/age-restricted feeds | Request no-watermark playback stream; for Photo-Mode posts, bundle slides + background `.mp3` in Format Picker with individual/all selection. |
| **X (Twitter)** | **P0** | Videos (`.mp4`), GIFs (looping `.mp4`), multi-photo posts at `:orig` quality, **X Spaces** audio (P1) | Optional Cookie Vault for NSFW / logged-in-only posts | Rewrite image URLs to `?name=orig` (or highest raw resolution) automatically; Spaces `.m3u8` -> `.m4a`/`.mp3` audio capture in P1. |
| **Reddit** | **P0** | Split DASH video + audio (`v.redd.it` `.mpd` / HLS), multi-image galleries (`i.redd.it` / `gallery`), single images/GIFs | Optional Cookie Vault for quarantined/NSFW posts | Auto-fetch video stream + `DASH_AUDIO_*` track and locally mux into a single playable `.mp4`; resolve gallery JSON into carousel picker tiles. |
| **Threads** | **P1** | Video posts, single images, multi-item image/video carousels | Optional Cookie Vault (shared Meta session or standalone WebView login) | Normalize `threads.net` / `threads.com` share URLs and extract carousel items into the unified Carousel Picker. |
| **Bluesky** | **P1** | HLS `.m3u8` video posts, single & multi-image attachments | Public ATProto / AppView endpoints; optional session token | Download and remux `.m3u8` HLS segments locally into standard `.mp4` compatible with Android Gallery; preserve full-res image blobs. |
| **Discord** | **P1** | Direct CDN video/image attachments (`cdn.discordapp.com` / `media.discordapp.net`), Android Share-sheet intake | N/A for public CDN links; WebView/Share intake for in-app attachments | **Expiring Signature Rule:** Parse `ex=` (hex expiry timestamp) on intake; execute immediate prioritized fetch or persist direct file immediately via Share-sheet before signature expires; display explicit `"CDN signature expired — Re-share from Discord"` error if `ex` has elapsed. |
| **LINE** | **P1** | Direct images/videos shared from private LINE chats via Android Share sheet (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`); public **LINE VOOM** video/image links | Private chats via OS Share sheet (zero chat scraping); public VOOM via URL / WebView | **Direct File Intake:** Copy `content://` URI streams shared from LINE directly into Grab'em Vault/Gallery with platform tag `LINE` and optional batch grouping—no network call required. Public `linevoom.line.me` links resolved via extractor/browser sniffer. |

---

## 4. Core User Features & User Stories

### 4.1 URL Paste & Clipboard Quick-Detect (P0)
- **User Story:** *As a user, I want to paste a link—or tap a one-tap detected clipboard banner—so that I can resolve downloadable formats in under 3 seconds.*
- **Requirements:**
  - App foregrounding inspects Android `ClipboardManager` (respecting Android 12+ clipboard access toast behavior by scanning only on explicit user focus or single non-intrusive foreground check with an inline dismissible `"Grab copied link?"` chip).
  - Supports `Paste` chip inside the URL Grabber bar (`docs/01-ui-ux-design.md` Section 7.1), URL normalization (stripping tracking query params like `igsh`, `si`, `utm_*`, `s=20` while preserving required tokens like Discord `ex`/`is`/`hm` and YouTube `v`/`list`), and immediate Scraping border animation.

### 4.2 Android Share-Sheet Intake (P0)
- **User Story:** *As a user browsing Instagram, TikTok, Discord, or LINE, I want to tap Android's native Share button and pick Grab'em so that I can grab links or direct media files without switching apps manually.*
- **Requirements:**
  - Declare `<intent-filter>` handlers for:
    - `ACTION_SEND` with `text/plain` (URL extraction -> opens translucent `#050505` `@ 75%` scrim overlay hosting the **Format & Carousel Picker Bottom Sheet**).
    - `ACTION_SEND` and `ACTION_SEND_MULTIPLE` with `image/*` and `video/*` (direct local media intake for LINE private chats, Discord, or gallery re-housing -> immediately validates, deduplicates/copies into Grab'em Vault / `MediaStore`, and confirms with Electric Amber toast/notification).

### 4.3 Smart Format & Carousel Picker Bottom Sheet (P0)
- **User Story:** *As a user grabbing a post with multiple slides or resolutions, I want to preview thumbnails, select specific carousel items or "Download All", and choose resolution or audio-only before downloading.*
- **Requirements:**
  - Displays Coil thumbnail preview, source platform badge, author/title, and duration.
  - **Carousel / Multi-Item Mode:** Appears automatically whenever `items.size > 1` (Instagram sidecar, TikTok Photo-Mode, Reddit gallery, X multi-photo). Supports individual tile toggles, `Select All` / `Deselect All`, and a single **`Grab Selected (N)`** / **`Download All`** CTA.
  - **Format Mode:** Segmented `Video | Audio | Images` switch; quality chips showing resolution/bitrate, container (`MP4`, `M4A`, `MP3`, `JPG/PNG/WEBP`), and estimated byte size; persistent toggles for `Audio-only`, `Include TikTok Slideshow Audio (.mp3)`, and `Embed Subtitles` (when available).

### 4.4 Built-In Chromium Browser Tab & Silent Stream Sniffer (P1)
- **User Story:** *As a user encountering a login-walled Story, private post, or embedded video page, I want an in-app browser that silently detects playable media streams and captures authenticated cookies locally.*
- **Requirements:**
  - Dedicated in-app `WebView` (Android System WebView / Chromium) accessible from the `Grab` bar browser shortcut or `Platforms` Cookie login flow.
  - **Silent Stream Sniffer:** Intercepts network resource requests (`shouldInterceptRequest`) for `.mp4`, `.m3u8`, `.mpd`, `.mp3`, `.m4a`, and high-res image responses, surfacing a non-intrusive floating `#FF5E13` badge (`"3 Media Found"` with downward claw icon) that opens the Format Picker on tap.
  - **Account Login Sync:** Logging into Instagram, X, YouTube, Threads, or TikTok inside the browser prompts to save session cookies into the encrypted **Cookie Vault** and immediately updates the **Platform Cookie Status Badge**.

### 4.5 Background Download Queue (P0)
- **User Story:** *As a user downloading large 4K videos or 10-photo carousels, I want downloads to continue reliably in the background with pause, resume, cancel, retry, and grouped batch progress.*
- **Requirements:**
  - Backed by Android `WorkManager` (`ForegroundInfo` notification with `DATA_SYNC` foreground service type on API 34+) showing live progress, speed, and Pause/Cancel notification actions.
  - **Grouped Batch Progress:** Multi-item carousels or TikTok Photo-Mode (`N slides + 1 .mp3`) appear either as an expandable grouped parent card (`"Carousel • 3/5 items • 60%"`) or cleanly linked batch items so the queue stays scannable.
  - Supports HTTP `Range` byte-resume on pause/network reconnect, automatic transient retry (up to 3 attempts with backoff), manual `Retry`, and partial `.part` temp file cleanup on `Cancel`.
  - Finalized media is atomically moved/written into public `MediaStore` collections (`Movies/Grabem`, `Pictures/Grabem`, `Music/Grabem`) or user-selected SAF directory so files appear immediately in the device Gallery.

### 4.6 The Vault — Local Gallery & OLED Media Player (P0 Core / P1 Filters)
- **User Story:** *As a user, I want a dedicated OLED gallery of everything I've grabbed so I can search, filter by platform, watch/listen offline, share, or delete files.*
- **Requirements:**
  - **P0:** Responsive media grid displaying locally grabbed videos, audio, and images; tap-to-preview image viewer & **Media3/ExoPlayer OLED playback** (`#050505` viewport, scrubber, play/pause, ±10s, playback speed); single-item Share (`FileProvider` / `MediaStore` URI) and Delete (removing both Vault DB record and underlying `MediaStore` entry with confirmation).
  - **P1:** Full-text title/author search bar, platform filter chips (`Instagram`, `TikTok`, `X`, `YouTube`, `Reddit`, `LINE`, etc.), media-type filter pills (`All`, `Videos`, `Audio`, `Images`), and multi-select batch Share / Delete.

### 4.7 Settings, Cookie Vault & OTA Extractor Updates (P0 Core / P1 OTA & Power Tuning)
- **User Story:** *As a power user, I want to configure default quality, Wi-Fi-only transfers, concurrency, manage platform cookies, and update extractors without waiting for a full APK release.*
- **Requirements:**
  - **Download Preferences (P0):** Default video resolution (`Best`, `1080p`, `720p`, `480p`), default audio format (`M4A`, `MP3`), Wi-Fi-only download toggle (with immediate "Download now on cellular" override dialog), max concurrent downloads (`1`–`4`, default `2`), and custom SAF storage folder picker.
  - **Cookie Vault Management (P0/P1):** Per-platform status cards (`Active`, `Expiring Soon`, `Expired`, `Public Only`), one-tap WebView sign-in/refresh, Netscape `cookies.txt` import/export (encrypted at rest, zero plain-text leaks), and one-tap `Clear Cookies` per platform or global wipe.
  - **OTA Extractor Engine Updates (P1):** Displays installed extractor engine version (e.g., `yt-dlp core + custom parsers vYYYY.MM.DD`), `Check for Updates` manual trigger, optional Wi-Fi auto-check toggle, SHA-256 signature verification before hot-swapping/updating extractor modules, and rollback to bundled baseline if an update fails self-check.

---

## 5. Safety, Privacy & Edge-Case Requirements

### 5.1 Local-First Architecture & Optional Cobalt Fallback Boundary
- **Strict Local Default:** All URL parsing, cookie storage, stream downloading, DASH/HLS muxing, and Vault indexing execute **100% on-device**. Grab'em does not bundle analytics SDKs, crash telemetry uploading URLs, or ad networks.
- **Optional Self-Hosted Cobalt Fallback (P1, Off by Default):** Advanced users may explicitly enable a Cobalt API fallback in Settings by entering their own self-hosted Cobalt instance URL (or explicitly acknowledging a community endpoint's privacy notice). Even when enabled, **authenticated cookies are never transmitted** to any Cobalt endpoint.

### 5.2 Account Safety, Rate-Limiting & Bulk Download Warnings
- **Automated Rate-Limiting Safeguards:**
  - Per-platform minimum request spacing (`jittered 800ms–2000ms` delay between paginated metadata/slide requests).
  - Per-host active HTTP connection cap (`≤ 2` concurrent media streams per platform host) to mimic normal client playback.
  - Automatic pause & exponential backoff (`30s → 120s → manual pause`) on `HTTP 429 Too Many Requests` or challenge redirects (`checkpoint_required`).
- **Explicit Personal-Account Bulk Warning Banner:**
  - Whenever a user initiates a batch/carousel exceeding `10` items or triggers a multi-post profile/story/playlist grab **while an active Cookie Vault session is attached** for that platform, Grab'em **MUST** display an explicit `#FF9F0A` Warning Banner inside the picker sheet:
    > *"Logged-in bulk warning: Rapidly downloading many items while signed in can trigger temporary rate limits or account restrictions on [Platform]. Grab'em paces requests automatically—proceed with caution or limit batch size."*
  - Requires explicit user acknowledgment (`Continue Batch` vs `Cancel`) before enqueueing.

### 5.3 Mandatory Error States & Recovery Matrix

Every error state must follow [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md) (`#FF453A` / `#FF9F0A` with icon + actionable recovery, never silent failures or raw stack traces):

| Edge Case | Detection Signal | Required User-Facing Behavior & Recovery CTA |
| :--- | :--- | :--- |
| **Private / Auth-Gated Content** | HTTP `401`/`403`, login-wall redirect, or `"Private account"` metadata flag | Show clear badge: *"Private or login-required content. Sign in to [Platform] in Cookie Vault if you follow this account."* + **`Open Platform Login`** CTA. |
| **Expired Link / Discord CDN Signature** | HTTP `403`/`404`/`410`, or Discord `ex=` hex timestamp `< now()` | Show: *"This media link has expired (Discord/CDN signature timed out). Re-share the post or file directly from the source app."* + **`Remove`** / **`Open Source URL`** CTA. |
| **DRM-Protected Stream** | Widevine/PlayReady/ClearKey PSSH box or `#EXT-X-KEY` DRM URI detected in `.mpd`/`.m3u8` | Immediately abort extraction; display: *"DRM-protected stream cannot be grabbed. Grab'em does not bypass copy protection."* (No retry button). |
| **Offline / Wi-Fi-Only Blocked** | `ConnectivityManager` reports no validated internet, or metered cellular while `Wi-Fi Only` is enabled | **Offline:** Queue stays in `Paused (Waiting for Network)` and auto-resumes when online. **Wi-Fi Only:** Show status `"Waiting for Wi-Fi"` with **`Grab on Cellular Once`** override action. |
| **Insufficient Device Storage** | `StatFs` available bytes `< estimatedSize + 150 MB` safety buffer | Block download start before allocating `.part` file; show `"Not enough storage (Need X MB)"` + **`Free Space / Change Folder`** CTA. |
| **Unsupported URL / Extractor Drift** | Unrecognized host or HTML parser mismatch after platform layout change | Show concise reason + **`Try In-App Browser Sniffer`** CTA (P1) and **`Check Extractor Updates`** shortcut. |

---

## 6. Prioritized Functional & Acceptance Criteria (P0 vs. P1)

### 6.1 P0 — MVP Core (Release Gate)

| ID | Requirement | Testable Acceptance Criteria (Pass/Fail) |
| :--- | :--- | :--- |
| **FR-P0-01** | **URL Paste & Validation** | Pasting or tapping `Paste` on a supported URL triggers extraction within `≤ 3.0s` on broadband; invalid strings show inline `#FF453A` validation without crashing. |
| **FR-P0-02** | **Share-Sheet URL & Media Intake** | Sharing `text/plain` URL from another app opens the translucent Picker Sheet directly; sharing `image/*` or `video/*` via `ACTION_SEND` / `ACTION_SEND_MULTIPLE` saves files to Gallery/Vault offline. |
| **FR-P0-03** | **Core 5 Platform Extractors** | YouTube (video + audio-only), Instagram (Reels/video/photo/carousel/Stories w/ cookie), TikTok (no-watermark `.mp4` + Photo-Mode slides + `.mp3`), X (video/GIF/`:orig` multi-photo), and Reddit (auto-muxed DASH + `i.redd.it` galleries) all resolve and save playable files. |
| **FR-P0-04** | **Format & Carousel Picker** | Multi-item posts render selectable thumbnail grid with individual toggles and `Download All`; single/multi posts allow resolution selection and `Audio-Only` toggle before enqueueing. |
| **FR-P0-05** | **Background Queue & Muxing** | Enqueued jobs run via `WorkManager` foreground service with notification progress, survive app backgrounding, support Pause/Resume/Cancel/Retry, clean up `.part` files on cancel, and export atomically to `MediaStore`. |
| **FR-P0-06** | **Vault Core & OLED Player** | Saved items appear in **The Vault** grid within `≤ 500ms` of completion; tapping opens full-screen image viewer or Media3 `#050505` video/audio player; Share and Delete actions work cleanly. |
| **FR-P0-07** | **Essential Settings & Cookie Auth** | Users can set default quality, toggle Wi-Fi-only, set concurrency (`1`–`4`), pick SAF output folder, and store/clear encrypted WebView cookies for authenticated Instagram/X/YouTube/Reddit grabs. |
| **FR-P0-08** | **Safety, Privacy & Errors** | `0` third-party analytics/URL uploads occur by default; DRM, offline, expired link, low-storage, and private-account states all display distinct icon+text error cards; bulk logged-in warning banner triggers at `> 10` items. |

### 6.2 P1 — Power Features (Post-MVP / v1.1 Target)

| ID | Requirement | Testable Acceptance Criteria (Pass/Fail) |
| :--- | :--- | :--- |
| **FR-P1-01** | **Expanded Platform Suite** | Threads (video + carousel), Bluesky (HLS `.m3u8` remux + images), Discord (CDN expiry check + Share intake), LINE VOOM links, and X Spaces audio extraction pass end-to-end fixture tests. |
| **FR-P1-02** | **In-App Chromium Browser & Sniffer** | Embedded WebView loads pages on `#050505` chrome, intercepts `.mp4`/`.m3u8`/`.mpd`/`.mp3`/`.m4a` requests into a live `"N Media Found"` floating chip, and syncs authenticated session cookies directly to Cookie Vault. |
| **FR-P1-03** | **Vault Search, Filters & Batch Ops** | Real-time keyword search, platform filter chips, media-type tabs, and multi-select batch Share / Delete operate at `60fps` on `1,000+` Vault entries. |
| **FR-P1-04** | **OTA Extractor Engine Updates** | Settings displays current extractor version, checks manifest on demand (or Wi-Fi schedule), verifies SHA-256 hash before applying update, and rolls back automatically if smoke-test fails. |
| **FR-P1-05** | **Optional Self-Hosted Cobalt Fallback** | Disabled by default; when user configures a custom Cobalt URL and toggles it on, failed local extractions can offer `"Retry via Cobalt"` without ever sending Cookie Vault credentials. |
| **FR-P1-06** | **Cookie Vault `cookies.txt` Import/Export** | Users can import Netscape-format `cookies.txt` per platform and view per-platform expiry countdown badges (`Active • 14d`, `Refresh soon`, `Expired`). |

---

## 7. Technical Architecture & Integration Boundaries

### 7.1 Clean Architecture Module Layout (Aligned with Android Clean Architecture)
- `:app` — Entry point, DI graph, `ShareReceiverActivity`, `WorkManager` worker bindings, notification channels.
- `:core:design-system` — True OLED tokens, `GrabemTheme`, `ClawGripProgressBar`, `UrlGrabberBar`, reusable cards (`docs/01-ui-ux-design.md`).
- `:core:domain` — Pure Kotlin models (`MediaItem`, `FormatOption`, `DownloadTask`, `VaultEntry`, `CookieSession`, `Platform`), repository interfaces, UseCases.
- `:core:data` — Room database (queue + Vault index), encrypted Cookie Vault (`EncryptedSharedPreferences` / Android Keystore), `MediaStore` / SAF storage repository, OkHttp client with per-host rate limiter.
- `:core:extractor` — Platform resolvers (`yt-dlp` / Chaquopy or native Kotlin/JS engine + custom social parsers), HLS/DASH manifest parser, FFmpeg/Media3 local muxer, OTA bundle loader & verifier.
- `:feature:grab` — Home URL Grabber, Clipboard detector, Format & Carousel Picker sheet, Active Queue UI.
- `:feature:browser` — Embedded Chromium WebView tab + silent stream sniffer + cookie capture bridge.
- `:feature:vault` — Media grid, search/filter engine, Media3 OLED video/audio player, image lightbox.
- `:feature:platforms` — Cookie Vault dashboard, Settings, SAF folder picker, OTA updater UI.

### 7.2 Security & Storage Commitments
- **Cookie & Credential Encryption:** All session cookies are encrypted at rest using AES-256-GCM keys backed by Android Keystore (`MasterKey`); cookies are injected *only* into OkHttp requests matching the exact domain scope (`SameSite` / host allowlist).
- **Scoped Storage (API 29+):** Writes directly via `MediaStore.Video`, `MediaStore.Images`, `MediaStore.Audio` (`RELATIVE_PATH = Movies/Grabem`, etc.) or user-granted `DocumentFile` SAF tree URI—requiring **zero** `MANAGE_EXTERNAL_STORAGE` invasive permissions.

---

## 8. Risks & Phased Roadmap

| Risk | Severity | Mitigation Strategy |
| :--- | :---: | :--- |
| **Social Platform DOM / API Breakage** | High | Decouple extractors into OTA-updatable modules (`FR-P1-04`) + offer Built-In Browser Stream Sniffer (`FR-P1-02`) as resilient fallback. |
| **User Account Temporary Locks on Bulk Grabs** | High | Enforce per-host request jitter/throttling, `429` backoff, and mandatory warning banner (`Section 5.2`) before logged-in batch downloads. |
| **APK Binary Bloat (FFmpeg + Python/Extractor Runtime)** | Medium | Build ABI-split APKs (`arm64-v8a`, `armeabi-v7a`) and minimal LGPL/custom-compiled FFmpeg muxer (`demux/remux` + `mp3` audio codecs only) or Media3 `Transformer` where supported. |
| **OEM Background Process Killing** | Medium | Use `WorkManager` expedited/long-running `ForegroundInfo` service + clear battery-optimization prompt only when user enables large queues. |

### Delivery Roadmap
- **Milestone 1 — P0 MVP (`v1.0.0`):** True OLED UI, URL Grabber, Share-Sheet URL & direct file intake, Core 5 platforms (YouTube, Instagram, TikTok, X, Reddit), Format & Carousel Picker, `WorkManager` Queue + local muxing, Vault + Media3 Player, Encrypted Cookie login.
- **Milestone 2 — P1 Power Release (`v1.1.0`):** Threads, Bluesky, Discord CDN expiry handling, LINE VOOM, In-App Chromium Sniffer, Vault search/platform filters/batch ops, OTA Extractor Updater, `cookies.txt` import/export, optional self-hosted Cobalt fallback.
- **Milestone 3 — P2 Polish (`v1.2.0`):** Scheduled playlist/watch-later sync (with strict rate caps), Android TV / tablet two-pane Vault layout, custom filename templates.
