# Grab'em — Technical Requirements Document (TRD)

> **Document ID:** `04-trd`  
> **Status:** Locked Architecture & Engineering Contract (Pre-Schema Gate)  
> **Upstream Specs:** [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md) · [`docs/02-prd.md`](file:///Users/thebass/Projects/grabem/docs/02-prd.md) · [`docs/03-app-flow.md`](file:///Users/thebass/Projects/grabem/docs/03-app-flow.md)

---

## 1. Android Platform, Core Stack & Modular Architecture

### 1.1 SDK Targets, Toolchain & 16 KB Page-Size Compliance

| Parameter | Specification | Engineering Notes & API Compatibility |
| :--- | :--- | :--- |
| **Language & Build** | Kotlin `2.1+`, Gradle Kotlin DSL (`AGP 8.7+`), JVM Toolchain `17` | Type-safe Compose Navigation (`kotlinx.serialization`), KSP for Hilt & Room. |
| **SDK Targets** | `minSdk = 24` (Android 7.0), `compileSdk = 35`, `targetSdk = 35` | Reconciles `minSdk = 24` broad device reach with API 26+ features via runtime guards: `mipmap-anydpi-v26` + legacy density PNG icons for API 24–25; `Build.VERSION.SDK_INT >= 26` guard for `NotificationChannel`; `Build.VERSION.SDK_INT >= 29` Scoped Storage `IS_PENDING` (`WRITE_EXTERNAL_STORAGE` `maxSdkVersion="28"`). |
| **UI Stack** | Jetpack Compose BOM (Material 3), Coil 3 (`coil-compose`, `coil-video`) | Strict True OLED Dark Theme (`tonalElevation = 0.dp`, `#050505` canvas, `#121212` surfaces, `1dp` `#262626` borders). |
| **Concurrency & State** | Kotlin Coroutines `1.10+`, `StateFlow` (`WhileSubscribed(5_000)`), `SharedFlow`, `WorkManager` | Unidirectional data flow; no `GlobalScope`; cooperative `CancellationException` propagation. |
| **Dependency Injection** | **Hilt** (`dagger.hilt.android`) + `androidx.hilt:hilt-work` | `@HiltWorker` + `HiltWorkerFactory` injects extractors, Cookie Vault, and Room DAOs directly into background workers. |
| **16 KB Page-Size Mandate** | **100% 16 KB (`16384 B`) ELF alignment** for all `.so` libraries | Required for Android 15+ devices & Play compliance. `packaging { jniLibs { useLegacyPackaging = false } }`. Verified in CI via `readelf -l` (`ALIGN 0x4000` on `LOAD` segments) across `arm64-v8a` and `armeabi-v7a`. |

### 1.2 Android 11+ Scoped Storage & Gallery Export Strategy

Grab'em **never** writes directly to raw `/sdcard/` paths and **never** requests `MANAGE_EXTERNAL_STORAGE`.

- **API 29+ (Android 10–15+):**
  - Videos -> `MediaStore.Video.Media.EXTERNAL_CONTENT_URI` (`RELATIVE_PATH = "Movies/Grabem"`, `IS_PENDING = 1` during write, flipped to `0` atomically on verification).
  - Images -> `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` (`RELATIVE_PATH = "Pictures/Grabem"`).
  - Audio -> `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` (`RELATIVE_PATH = "Music/Grabem"`).
- **Custom User Folder (SAF):** If user configures a custom Storage Access Framework directory (`Intent.ACTION_OPEN_DOCUMENT_TREE`), persist `takePersistableUriPermission` and write via `DocumentFile.fromTreeUri()` -> `ContentResolver.openOutputStream()`.
- **API 24–28 Fallback:** Write to `Environment.getExternalStoragePublicDirectory(DIRECTORY_MOVIES/PICTURES/MUSIC)/Grabem` + trigger `MediaScannerConnection.scanFile()`.

### 1.3 Modular Gradle Package Structure

Following Android Clean Architecture dependency rules (`domain` stays pure Kotlin with zero Android framework imports):

```text
grabem/
├── app/                         # Application, Hilt DI root, MainActivity, ShareReceiverActivity, Workers
├── core/
│   ├── common/                  # Dispatchers qualifiers, Result/AppError types, URL normalizer
│   ├── designsystem/            # True OLED tokens, GrabemTheme, ClawGripProgressBar, UrlGrabberBar
│   ├── domain/                  # Pure Kotlin models, Repository interfaces, UseCases (no Android imports)
│   ├── data/                    # Room DB, EncryptedFile CookieVault, OkHttp, MediaStore/SAF StorageRepo
│   ├── extractor/               # Chaquopy 17.2.0 bridge, SmartUrlRouter, ATProto/OG/Cobalt clients, OTA Updater
│   └── media/                   # Media3 Transformer muxer, ImageDecoder converter, 16KB FFmpeg fallback
└── feature/
    ├── grab/                    # Tab 1 (Home URL Grabber, Clipboard detector, Format & Carousel Picker)
    ├── browser/                 # Tab 2 (Embedded Chromium WebView, Stream Sniffer, Login Bridge)
    ├── queue/                   # Tab 3 (Active & Batch Queue UI, Claw-Grip telemetry, Notifications)
    ├── vault/                   # Tab 4 (Vault Gallery Grid, Search/Filters, Media3 OLED Player, Lightbox)
    └── settings/                # Tab 5 (Preferences, Cookie Vault Dashboard, OTA Updater, Cobalt settings)
```

---

## 2. Embedded Python Runtime (Chaquopy 17.2.0 + Python 3.13+)

### 2.1 Build & Wheel Configuration

Grab'em embeds **Chaquopy `17.2.0`** with **Python `3.13`** (required for modern NDK toolchain builds and 16 KB ELF page-size alignment of `libpython3.13.so` and Chaquopy JNI binaries):

```kotlin
// app/build.gradle.kts (specification blueprint)
plugins {
    id("com.chaquo.python") version "17.2.0"
}

android {
    ndkVersion = "27.2.12479018" // NDK r27+ 16KB page-size default alignment
    defaultConfig {
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a") // x86_64 included only in debug/emulator variant
        }
    }
    packaging {
        jniLibs { useLegacyPackaging = false }
    }
}

chaquopy {
    defaultConfig {
        version = "3.13"
        pip {
            // Pure-Python extractor stack; avoid unaligned native C-extension extras
            install("yt-dlp")
            install("gallery-dl")
            install("requests")
        }
    }
}
```

> [!IMPORTANT]
> **Pure-Python Dependency Rule:** Do not bundle native C-extension extras (such as `curl_cffi` or compiled `lxml` unless supplied as verified 16 KB Chaquopy wheels) inside OTA-updatable packages. Keep `yt-dlp`, `gallery-dl`, and `requests` strictly pure-Python so OTA `.whl` hot-reloading remains ABI-independent and 16 KB safe.

### 2.2 Kotlin-to-Python Bridge, Thread Isolation & Cancellation

```mermaid
flowchart LR
    K["Kotlin Caller (Probe / Worker)"] -->|"withContext(PythonDispatcher)"| B["ChaquopyBridge (Singleton)"]
    B -->|"Prepend py_updates/active to sys.path"| PY["Python 3.13 Runtime (Chaquopy)"]
    PY -->|"yt_dlp / gallery_dl"| CB["Python Progress Hook"]
    CB -->|"Check AtomicBoolean cancelFlag"| CCheck{"Cancelled?"}
    CCheck -->|"Yes"| Abort["Raise GrabCancelledError -> Clean unwind"]
    CCheck -->|"No"| Emit["Invoke Kotlin ProgressListener -> StateFlow / WorkManager"]
```

- **Thread Isolation (`@PythonDispatcher`):** Because CPython holds the Global Interpreter Lock (GIL) and `yt-dlp`/`gallery-dl` perform blocking socket/regex work, all Python calls execute on a dedicated bounded dispatcher: `Executors.newFixedThreadPool(2, DaemonThreadFactory("py-bridge")).asCoroutineDispatcher()`.
- **Initialization Order:** `Python.start(AndroidPlatform(context))` runs lazily on first extraction (or off-main-thread `AppStartup` initializer) after `OtaPathManager.prepareActivePaths()` resolves `context.filesDir/py_updates/active/`.
- **Progress Callback Hooks:** Kotlin passes a `PyProgressCallback` interface instance into `grabem_bridge.py`. Inside `yt-dlp`'s `progress_hooks` list, Python pushes `{status, downloaded_bytes, total_bytes, speed, eta, filename}` directly to Kotlin at a throttled `250ms` interval.
- **Cooperative Cancellation:** Every bridge invocation binds a `jobId -> AtomicBoolean(false)` entry in `ActiveBridgeRegistry`. When a Coroutine is cancelled (`try { ... } finally { cancelFlag.set(true) }`) or `WorkManager.onStopped()` fires, `progress_hooks` and `requests` chunk loops inspect `isCancelled(jobId)` and raise `GrabCancelledException`, unwinding cleanly without leaking threads or killing the whole JVM process.

---

## 3. Dual Extraction & Smart URL Router

### 3.1 Smart URL Router & Extraction Dispatch Matrix

```kotlin
sealed interface ExtractionStrategy {
    data object YtDlpMedia : ExtractionStrategy       // YouTube, TikTok video, IG Reels/Video, X video/Spaces, Reddit DASH, LINE VOOM
    data object GalleryDlCollection : ExtractionStrategy // IG multi-photo/Stories, X :orig photos, Reddit i.redd.it, TikTok Photo-Mode
    data object AtProtoBluesky : ExtractionStrategy   // Native Kotlin Ktor/OkHttp -> public.api.bsky.app getPostThread
    data object DirectCdnStream : ExtractionStrategy  // Discord cdn.discordapp.com (signed URL), direct .mp4/.jpg links
    data object OpenGraphFallback : ExtractionStrategy // Threads / LINE VOOM HTML og:video / og:image fallback -> WebView Sniffer
}
```

| Domain / Pattern | Primary Strategy | Secondary / Fallback | Special Extraction Rules |
| :--- | :--- | :--- | :--- |
| `youtube.com`, `youtu.be` | `YtDlpMedia` (`--dump-json`) | WebView Sniffer / Cobalt | Request adaptive formats; flag separate video+audio pairs for local Media3 muxing. |
| `instagram.com` (`/reel/`, `/p/`, `/stories/`) | `YtDlpMedia` (Reels) / `GalleryDlCollection` (Posts/Carousels/Stories) | WebView Sniffer + Cookie Vault | Dual-probe or route `/p/` carousels to `gallery-dl -g --dump-json` to enumerate mixed photo+video slides cleanly. |
| `tiktok.com`, `vt.tiktok.com` | `YtDlpMedia` | `GalleryDlCollection` (Photo-Mode) / Sniffer | Prefer watermark-free stream (`format_note != watermarked`); for Photo-Mode (`/photo/` or image slides), extract all slide URLs + accompanying `.mp3` audio. |
| `x.com`, `twitter.com` | `YtDlpMedia` (video/GIF/Spaces) / `GalleryDlCollection` (photos) | WebView Sniffer | Rewrite image URLs to `?name=orig`; Spaces `.m3u8` routed to audio extraction. |
| `reddit.com`, `v.redd.it`, `redd.it` | `YtDlpMedia` (DASH video+audio) / `GalleryDlCollection` (`i.redd.it` gallery) | JSON `.json` endpoint + Media3 mux | Auto-pair `v.redd.it` video + `DASH_AUDIO_*` stream for local muxing. |
| `bsky.app` | `AtProtoBluesky` (`app.bsky.feed.getPostThread` via OkHttp) | `YtDlpMedia` / WebView Sniffer | Native Kotlin HTTP call (zero Python startup latency) extracts HLS `.m3u8` playlist & full-res CDN blobs. |
| `threads.net`, `threads.com` | `YtDlpMedia` / `GalleryDlCollection` | `OpenGraphFallback` -> WebView Sniffer | Normalize domain aliases (`threads.com` -> `threads.net`), reuse Meta Cookie Vault if logged in. |
| `cdn.discordapp.com`, `media.discordapp.net` | `DirectCdnStream` (OkHttp `HEAD`/`GET`) | Share-Sheet binary intake | Parse `ex=` hex timestamp immediately; reject with `ExpiredCdnLink` if elapsed. |
| `linevoom.line.me` / `line.me` | `OpenGraphFallback` + `YtDlpMedia` | WebView Sniffer (Share-sheet for private chats) | Private LINE chats exclusively use Flow C (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`). |

### 3.2 Expiring CDN URL Rule (Two-Phase Resolution)

Social CDNs (Discord `?ex=&is=&hm=`, Instagram `scontent-*`, TikTok `tiktokcdn-*`) issue time-limited HMAC URLs that expire if a download sits queued behind other tasks.
- **Phase 1 (Metadata Probe — UI Picker):** Extracts display metadata (title, thumbnail, dimensions, format IDs, estimated size) and persists only the **canonical source post URL** + **selected format ID / slide index** in Room (`DownloadTaskEntity`).
- **Phase 2 (Just-in-Time Download — Inside `WorkManager`):** Right before opening the HTTP transfer stream inside `DownloadWorker.doWork()`, if `sourceType != DIRECT_BINARY_URI` and `urlAge > 120s` (or platform is `INSTAGRAM`, `TIKTOK`, `DISCORD`, `X`), the worker re-invokes the lightweight URL resolver to obtain a **fresh signed CDN URL** before writing bytes.

### 3.3 Anti-Ban & Rate-Limiting Safeguards

- **Extractor Jitter Arguments:** All batch/carousel Python invocations inject configurable randomized pacing: `--sleep-interval 1 --max-sleep-interval 3 --sleep-requests 1.5` (user-tunable in Settings, locked `≥ 0.8s` minimum when Cookie Vault credentials are attached).
- **OkHttp Per-Host Dispatcher:** Native Kotlin downloads cap concurrent connections at `maxRequestsPerHost = 2` via `Dispatcher` + a `HostRateLimiter` token bucket enforcing `800ms–2000ms` jitter between sequential carousel item requests.
- **HTTP 429 / Checkpoint Circuit Breaker:** Detecting `429 Too Many Requests` or platform `checkpoint_required` triggers exponential backoff (`30s` -> `120s`) and automatically pauses remaining queued items for that host with an explicit user warning.

---

## 4. Media Post-Processing & Muxing Pipeline (Post-`ffmpeg-kit`)

> [!CAUTION]
> **Retired `ffmpeg-kit` Ban:** Official `com.arthenica:ffmpeg-kit-*` Maven Central/JitPack artifacts are defunct and ship 4 KB-aligned `.so` binaries that fail Android 15+ 16 KB page-size requirements. Grab'em **must not** depend on legacy `arthenica` Maven coordinates.

Grab'em implements a **3-Tier Hybrid Media Pipeline** prioritizing pure-Android hardware APIs first and isolating native FFmpeg to a 16 KB-aligned build only when needed:

| Tier | Engine | Handled Operations | 16 KB Page-Size Status |
| :---: | :--- | :--- | :--- |
| **Tier 1 (Primary Muxer)** | **AndroidX Media3 `Transformer` + `media3-muxer`** (`1.5+`) | Merging separate DASH video + AAC audio into `.mp4` (YouTube, Reddit `v.redd.it`), remuxing HLS `.m3u8` TS/fMP4 streams into `.mp4` (Bluesky, X), audio-only `.m4a` container extraction without re-encoding (`audioOnly` copy/remux). | **100% Pure Kotlin/Java** (uses platform `MediaCodec`/`Mp4Muxer`—zero `.so` alignment risk). |
| **Tier 2 (Image Normalizer)** | **Android `ImageDecoder` (API 28+) / `BitmapFactory` (API 24–27)** | Converting static `.webp` downloads into `.jpg` (quality `95`) or `.png` while preserving resolution and writing standard EXIF metadata via `androidx.exifinterface`. | **100% Android Framework** (zero extra binary size). |
| **Tier 3 (Audio & Exotic Fallback)** | **16 KB-Aligned FFmpeg Native Engine** (`FFmpegKitNext` community fork or source-built NDK r27+ `libffmpeg_jni.so`) | Encoding `.mp3` (libmp3lame) for TikTok Photo-Mode / YouTube MP3 requests, remuxing Opus/VP9/AV1 WebM streams into `.mp4`/`.mkv` when Media3 container muxing rejects codec tags, and animated `.webp` -> `.mp4`/`.gif`. | **Must be compiled with NDK r27+ & `-Wl,-z,max-page-size=16384`**, verified in Gradle build check. |

---

## 5. In-App WebView, Encrypted Cookie Vault & Traffic Sniffer

### 5.1 Chromium WebView & Traffic Sniffer Architecture

- **Stream Interception (`SnifferWebViewClient`):** Overrides `shouldInterceptRequest(view, request)` to inspect URLs and response `Content-Type` headers without blocking page rendering:
  - **Captured Patterns:** `.m3u8`, `.mpd`, `.mp4`, `.m4a`, `.mp3`, `.webm`, `.jpg`, `.jpeg`, `.png`, `.webp`, or MIME types `video/*`, `audio/*`, `application/vnd.apple.mpegurl`, `application/x-mpegURL`, `application/dash+xml`.
  - **Noise & Ad Filtering:** Drops requests `< 50 KB` (`Content-Length < 51200`), known ad/analytics hosts, favicon/CSS sprites, and `.ts`/`.m4s` individual media segments when their parent `.m3u8`/`.mpd` master playlist is already captured.
  - **DRM Gate:** Any manifest containing `EXT-X-KEY:METHOD=SAMPLE-AES` / Widevine URI or `<ContentProtection>` PSSH boxes is tagged `isDrmProtected = true` and blocked with an explicit UI warning.
  - **Header Capture:** Stores `{url, mimeType, referer, userAgent, cookieDomain}` in a screen-scoped `StateFlow<List<SniffedMedia>>` driving the floating `#FF5E13` `"Grab Detected Media (N)"` pill.

### 5.2 Encrypted Cookie Vault (`EncryptedFile` + Android Keystore)

- **Sync Flow:** On WebView page completion (`onPageFinished`) or explicit `"Save Session"` confirmation, `android.webkit.CookieManager.getInstance().getCookie(origin)` extracts active session cookies (`HttpOnly` included via Chromium `CookieManager`).
- **Serialization & Encryption:** Serialized into standard **Netscape HTTP Cookie File** format (`domain\tflag\tpath\tsecure\texpiration\tname\tvalue`) and written per-platform to `context.filesDir/cookie_vault/<platform>.cookies.enc` using Jetpack Security `EncryptedFile` (`AES256_GCM_HKDF_4KB` backed by `MasterKey.KeyScheme.AES256_GCM` in hardware-backed Android Keystore).
- **Extractor Handoff (`--cookies`):** Because `yt-dlp` and `gallery-dl` read `--cookies <path>`, `CookieVaultRepository` decrypts the platform's cookie file into an ephemeral `0600` file inside `context.cacheDir/ephemeral_cookies/<uuid>.txt` strictly for the duration of the extraction call, then **overwrites and deletes it immediately inside a `finally` block**. Never log cookie contents or file bodies.

### 5.3 Optional Self-Hosted Cobalt Fallback Client

- Disabled by default (`cobaltEnabled = false`, `cobaltEndpointUrl = ""`).
- When explicitly enabled by the user, validates `https://` scheme (or explicit LAN `http://` user confirmation for local Docker instances) and sends a stateless `POST /` JSON payload (`{ "url": "...", "videoQuality": "1080" }`) via OkHttp.
- **Hard Privacy Invariant:** `CookieVault` headers/files are **never** attached to Cobalt requests.

---

## 6. Over-the-Air (OTA) Extractor Auto-Updater

Grab'em decouples `yt-dlp` and `gallery-dl` updates from APK releases using pure-Python wheel hot-loading:

1. **Manifest & Endpoint:** Checks official GitHub Releases API (`yt-dlp/yt-dlp` & `mikf/gallery-dl`) or PyPI JSON API (`https://pypi.org/pypi/{pkg}/json`) to locate the latest `*-py3-none-any.whl` URL and its official **SHA-256 digest**.
2. **Staging & Integrity Verification:**
   - Downloads the `.whl` to `context.filesDir/py_updates/staging/<pkg>.whl`.
   - Verifies exact **SHA-256** hash match against the release metadata.
   - Inspects the `.whl` ZIP archive to verify it contains **zero `.so` / native binaries** (pure-Python guard protecting 16 KB page-size safety) and rejects path-traversal (`../`) entries.
3. **Atomic Promotion & Hot-Reload:**
   - Extracts wheel contents into `context.filesDir/py_updates/staging_unpacked/<pkg>/`, atomically swaps into `context.filesDir/py_updates/active/`, and records version metadata in `DataStore`.
   - Prepends `active/` ahead of bundled APK assets in Python (`sys.path.insert(0, active_dir)`), purging cached `sys.modules` entries (`yt_dlp*`, `gallery_dl*`) between inactive queue windows so subsequent probes immediately use the updated extractor.
4. **Automatic Rollback:** Runs a lightweight smoke check (`yt_dlp.version.__version__`, `gallery_dl.version.__version__`) immediately after swap; if import raises any exception, deletes `py_updates/active/` and reverts seamlessly to the APK-bundled Chaquopy baseline.

---

## 7. Non-Functional Requirements, ProGuard/R8 & Operations

### 7.1 Resource Budgets, WorkManager & Crash Resilience

- **Memory Caps:** Target steady-state RAM `< 140 MB`; peak during Media3 `Transformer` + Chaquopy probe `< 320 MB`. Enforce Coil `memoryCache` cap at `15%` of app heap (`maxSizePercent(0.15)`), disk cache at `100 MB`.
- **Foreground Service & Battery:** `DownloadWorker` calls `setForeground(ForegroundInfo(...))` with `android:foregroundServiceType="dataSync"` (`FOREGROUND_SERVICE_DATA_SYNC` permission in Manifest, `POST_NOTIFICATIONS` runtime check on API 33+). Constraints honor user's `NetworkType.UNMETERED` (Wi-Fi-only) toggle and `StorageNotLow`.
- **Crash & Orphan Recovery:** On `Application.onCreate()` (async IO) and `WorkManager` init, a startup reconciler scans `cacheDir/partial_downloads/` and `ephemeral_cookies/`, deletes orphaned files older than active DB task IDs, and resets any `DOWNLOADING`/`MUXING` Room tasks interrupted by process death back to `PAUSED` or `QUEUED`.

### 7.2 ProGuard / R8 Keep Rules (`proguard-rules.pro`)

```proguard
# Chaquopy Python runtime & JNI reflection
-keep class com.chaquo.python.** { *; }
-keepclassmembers class * {
    @com.chaquo.python.PyObject *;
}

# Kotlinx Serialization (Navigation routes, OTA manifests, Cobalt DTOs)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.grabem.**$$serializer { *; }
-keepclassmembers class com.grabem.** {
    *** Companion;
}

# Gson (if used by yt-dlp JSON bridge models)
-keepattributes Signature
-keep class com.grabem.core.extractor.dto.** { *; }

# Room & Hilt
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers class * {
    @androidx.room.Dao *;
}

# WebView JS Sniffer Bridge
-keepclassmembers class com.grabem.feature.browser.** {
    @android.webkit.JavascriptInterface <methods>;
}

# Media3 Transformer / ExoPlayer
-keep class androidx.media3.** { *; }
```

### 7.3 Verification & CI Gates

- **16 KB Alignment CI Gate:** Every release APK/AAB runs `llvm-readelf -l` across all extracted `lib/**/*.so` binaries asserting `Align >= 0x4000` (`16384`).
- **Privacy Network Audit:** Automated instrumentation test verifies `0` outbound requests when sharing local LINE/Discord binary files (Flow C) and `0` Cookie headers sent when Cobalt fallback is invoked.
- **Ready for Step 5 (Backend & Data Schema):** All local persistence entities (`DownloadTask`, `BatchGroup`, `VaultEntry`, `CookieSession`, `OtaEngineState`, `UserPreferences`) and Room/DataStore boundaries are defined for full schema design in Step 5.
