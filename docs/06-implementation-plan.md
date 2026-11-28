# Grab'em — Phased Implementation Plan & Engineering Roadmap

> **Document ID:** `06-implementation-plan`  
> **Status:** Master Execution Roadmap (Maps Directly to Coding Prompts 7–13)  
> **Foundational Docs:** [`01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md) · [`02-prd.md`](file:///Users/thebass/Projects/grabem/docs/02-prd.md) · [`03-app-flow.md`](file:///Users/thebass/Projects/grabem/docs/03-app-flow.md) · [`04-trd.md`](file:///Users/thebass/Projects/grabem/docs/04-trd.md) · [`05-backend-schema.md`](file:///Users/thebass/Projects/grabem/docs/05-backend-schema.md)

---

## 1. Repository & Modular Gradle Directory Tree

Clean Architecture dependency direction: `:app` → `:feature:*`, `:core:*`; `:feature:*` → `:core:domain`, `:core:designsystem`, `:core:common`; `:core:data` → `:core:domain`, `:core:extractor`, `:core:media`, `:core:common`; `:core:domain` → `:core:common` (pure Kotlin, zero Android framework imports).

```text
grabem/
├── docs/                                  # Locked specs 01..06
├── grabemdesign/                          # Canonical raw assets (icon.png/svg, wordmark.png/svg)
├── gradle/
│   ├── libs.versions.toml                 # Centralized Kotlin, Compose, Hilt, Room, Media3, Chaquopy 17.2.0
│   └── wrapper/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties                      # JVM args, nonTransitiveRClass, AndroidX flags
├── app/
│   ├── build.gradle.kts                   # minSdk=24, compileSdk=35, targetSdk=35, Hilt, WorkManager
│   ├── proguard-rules.pro                 # Keep rules for Chaquopy, Room, Serialization, Media3, WebView
│   └── src/main/
│       ├── AndroidManifest.xml            # Share-sheet intent filters, dataSync FGS, FileProvider
│       ├── res/
│       │   ├── mipmap-anydpi-v26/         # ic_launcher.xml, ic_launcher_round.xml (108dp/66dp safe zone)
│       │   ├── mipmap-{xhdpi,xxhdpi,xxxhdpi}/ # Legacy PNGs + foreground/monochrome layers
│       │   ├── drawable/                  # Cropped wordmark, Claw empty-state & splash drawables
│       │   ├── font/                      # Space Grotesk, Inter, JetBrains Mono
│       │   └── values/                    # Theme.Grabem.Splash (#050505)
│       └── kotlin/com/grabem/app/
│           ├── GrabemApplication.kt       # HiltAndroidApp + WorkManager Configuration.Provider + Orphan Sweeper
│           ├── MainActivity.kt            # Edge-to-edge 5-tab OLED shell + Clipboard detector
│           ├── ShareReceiverActivity.kt   # Translucent #050505@75% ACTION_SEND / ACTION_SEND_MULTIPLE overlay
│           ├── worker/
│           │   ├── DownloadWorker.kt      # @HiltWorker dataSync FGS, Range download, JIT URL refresh
│           │   ├── BatchMuxWorker.kt      # Tier 1-3 muxing + atomic MediaStore publish + Vault index
│           │   └── OtaUpdateWorker.kt     # Periodic Wi-Fi OTA .whl manifest & SHA-256 check
│           └── di/                        # AppModule, DispatchersModule, WorkManagerModule
├── core/
│   ├── common/                            # Result/AppError, UrlNormalizer, Dispatcher qualifiers, ByteFormatters
│   ├── domain/                            # Pure Kotlin entities, UseCases, Repository interfaces
│   ├── designsystem/                      # True OLED theme, GrabemColors, Typography, ClawGripProgressBar, UrlGrabberBar
│   ├── data/
│   │   ├── schemas/                       # Exported Room JSON schemas (v1+)
│   │   └── src/main/kotlin/com/grabem/core/data/
│   │       ├── db/                        # GrabemDatabase (WAL), Entities, DAOs, TypeConverters
│   │       ├── prefs/                     # GrabemPreferencesDataStore
│   │       ├── security/                  # EncryptedFile CookieVaultRepository + Netscape serializer
│   │       └── repository/                # DownloadRepoImpl, VaultRepoImpl, ExtractorRepoImpl
│   ├── extractor/
│   │   ├── build.gradle.kts               # Chaquopy 17.2.0 (Python 3.13, yt-dlp, gallery-dl, requests)
│   │   └── src/main/
│   │       ├── python/
│   │       │   ├── grabem_bridge.py       # probe_url, resolve_direct_urls, download_media, ota_smoke_test
│   │       │   └── error_mapper.py        # Maps yt-dlp/gallery-dl exceptions -> 7 standardized error codes
│   │       └── kotlin/com/grabem/core/extractor/
│   │           ├── ChaquopyBridge.kt      # Bounded 2-thread @PythonDispatcher + AtomicBoolean cancel registry
│   │           ├── SmartUrlRouter.kt      # Domain classification & dual-engine routing
│   │           ├── AtProtoBlueskyClient.kt# Native Ktor/OkHttp getPostThread resolver
│   │           ├── OpenGraphFallback.kt   # Public LINE VOOM / Threads HTML meta resolver
│   │           ├── CobaltFallbackClient.kt# Optional self-hosted Cobalt v10 client (0 cookies)
│   │           └── OtaWheelUpdater.kt     # GitHub/PyPI .whl download, SHA-256 check, pure-Py guard, sys.path swap
│   └── media/
│       └── src/main/kotlin/com/grabem/core/media/
│           ├── storage/                   # MediaStoreWriter (API 24-28 & 29+ IS_PENDING), SafTreeWriter
│           ├── muxer/                     # Media3TransformerMuxer (Tier 1), ImageDecoderConverter (Tier 2)
│           └── ffmpeg/                    # 16KB-aligned FFmpegKitNext / libffmpeg_jni.so wrapper (Tier 3)
└── feature/
    ├── grab/                              # Tab 1: Home URL Grabber, Clipboard pill, Format & Carousel Picker Sheet
    ├── browser/                           # Tab 2: Chromium WebView, SnifferWebViewClient, Login Cookie Bridge
    ├── queue/                             # Tab 3: Active & Batch Queue UI, Claw-Grip cards, Retry/Pause controls
    ├── vault/                             # Tab 4: Vault Grid, Search/Filters, Multi-select, Media3 OLED Player & Lightbox
    └── settings/                          # Tab 5: Preferences, Cookie Vault Status Badges, Cobalt & OTA Updater UI
```

> [!NOTE]
> **Toolchain Pre-Check (Local Environment):** Before running Milestone 1 Gradle builds, verify `ANDROID_HOME` (with SDK Platform 35 & NDK `27.2.12479018`), **JDK 17 or 21** (note: system default Java 26 requires `org.gradle.java.home` or `mise`/`jenv` pinned to JDK 17/21 for AGP 8.7+ / Chaquopy compatibility), and **Python 3.13** on `PATH` for Chaquopy `buildPython`.

---

## 2. Phased Implementation Milestones (Prompts 7–13)

### Milestone 1 (Prompt 7): Project Setup, Brand Assets & True OLED Dark Theme
- **Scope:**
  - Initialize multi-module Gradle project (`settings.gradle.kts`, `gradle/libs.versions.toml`, convention plugins or root `build.gradle.kts`), `:core:common`, `:core:domain`, `:core:designsystem`, and `:app` skeleton with Hilt + 5-tab Compose Navigation (`GrabRoute`, `BrowserRoute`, `QueueRoute`, `VaultRoute`, `SettingsRoute`).
  - Process [`grabemdesign/`](file:///Users/thebass/Projects/grabem/grabemdesign) assets cleanly (strip `#000000` outer cutout paths from `icon.svg`/`wordmark.svg` or generate high-DPI WebP/PNG layers from `icon.png` & `wordmark.png`, exclude `.DS_Store`): create `108dp` Adaptive Icon (`66dp` safe zone) + Android 13+ monochrome layer + legacy API 24–25 launcher PNGs + `Theme.Grabem.Splash` (`#050505`).
  - Implement `:core:designsystem` with `GrabemDarkColorScheme` (`#050505` Onyx Dark, `#121212` Stealth Gray, `1dp` `#262626` outlines, `#FF5E13` Impact Orange + `#050505` button ink, `#FFC000` Electric Amber, `#6C6C6C` inactive icons, `#B0B0B0` body text, `tonalElevation = 0.dp`), `GrabemTypography` (`Space Grotesk`, `Inter`, `JetBrains Mono` `tnum`), `48dp` touch-target helpers, and reusable OLED card/button primitives.
- **Verification Checklist:**
  - `./gradlew :core:domain:test :core:designsystem:testDebugUnitTest :app:assembleDebug` passes cleanly with zero warnings on missing resources.
  - Install debug APK on device/emulator (`adb install -r`): verify launcher icon renders unclipped in circle & squircle masks, splash launches on `#050505` without white flash, and 5-tab OLED shell renders `#050505` flat canvas.
- **Exit Gate:** Compilable multi-module skeleton + verified True OLED theme & brand resources.

### Milestone 2 (Prompt 8): Room DB, DataStore, `MediaStore` Writer & Share-Sheet Intents
- **Scope:**
  - Implement `:core:data` Room `GrabemDatabase` (WAL mode, `exportSchema = true`) with all 5 entities (`download_batches`, `download_items`, `vault_entries`, `platform_sessions`, `extractor_versions`), DAOs, `TypeConverter`s, and `PreferencesDataStore` (`05-backend-schema.md` §§1–2).
  - Implement `:core:media` `MediaStoreWriter` (API 29+ `IS_PENDING = 1 -> 0` atomic publish into `Movies/Grabem`, `Pictures/Grabem`, `Music/Grabem`; API 24–28 legacy directory + `MediaScannerConnection`; `SafTreeWriter` via `DocumentFile`).
  - Implement `ShareReceiverActivity` (`#050505` @ `75%` scrim) handling `ACTION_SEND` (`text/plain`, `image/*`, `video/*`) and `ACTION_SEND_MULTIPLE` (`image/*`, `video/*`), wiring **Flow C (Direct Media from LINE/Discord)** end-to-end offline into `MediaStore` + `vault_entries`.
- **Verification Checklist:**
  - `./gradlew :core:data:testDebugUnitTest :core:media:testDebugUnitTest :app:connectedDebugAndroidTest` (Room DAO CRUD, foreign key cascades, schema export validation, `MediaStoreWriter` instrumentation write/delete test).
  - Manual emulator/device test: Share 1 image and 3 mixed images/videos from Gallery/Files (simulating LINE/Discord) to Grab'em -> verify immediate `#FFC000` confirmation, files visible in Android Gallery & `vault_entries`, zero network traffic.
- **Exit Gate:** Persistent local storage layer + working offline direct-media Share-sheet intake.

### Milestone 3 (Prompt 9): Chaquopy Dual-Engine Python Bridge & Smart URL Router
- **Scope:**
  - Configure `:core:extractor` with Chaquopy `17.2.0` (`version = "3.13"`, `yt-dlp`, `gallery-dl`, `requests`), NDK `27.2.12479018`, `useLegacyPackaging = false`.
  - Write `grabem_bridge.py` and `error_mapper.py` implementing the `v1.0` JSON contracts (`probe_url`, `resolve_direct_urls`, `download_media`) and mapping exceptions to the 7 standardized error codes (`AUTH_REQUIRED`, `RATE_LIMITED`, `UNSUPPORTED_URL`, `EXPIRED_CDN`, `GEO_BLOCKED`, `DRM_PROTECTED`, `NETWORK_ERROR`).
  - Implement `ChaquopyBridge.kt` (`@PythonDispatcher` 2-thread bounded pool, `250ms` progress hook throttling, `ActiveBridgeRegistry` cooperative `AtomicBoolean` cancellation), `SmartUrlRouter.kt`, `AtProtoBlueskyClient.kt` (native Kotlin ATProto `getPostThread`), Discord `ex=` hex expiry pre-validator, and `OpenGraphFallback.kt`.
- **Verification Checklist:**
  - `./gradlew :core:extractor:testDebugUnitTest` (unit tests for URL normalization, Discord `ex=` expiry parser, Bluesky JSON parsing, Python JSON contract serialization/deserialization, and error mapping).
  - Device/emulator integration test: Probe fixture URLs across YouTube, TikTok (video + Photo-Mode), Instagram, X (`:orig`), Reddit (DASH + gallery), and Bluesky; confirm cooperative cancel aborts mid-probe cleanly.
- **Exit Gate:** Dual Python/Kotlin extraction engine resolving metadata and fresh CDN streams cleanly.

### Milestone 4 (Prompt 10): In-App WebView, Encrypted Cookie Vault, Sniffer & Cobalt Client
- **Scope:**
  - Implement `EncryptedCookieVault` (`EncryptedFile` `AES256_GCM_HKDF_4KB` + Android Keystore `MasterKey`), Netscape `cookies.txt` serializer/importer, and ephemeral `0600` `--cookies` temp file lifecycle (`finally` wipe).
  - Implement `:feature:browser` Chromium `WebView` + `SnifferWebViewClient.shouldInterceptRequest` (filtering `.m3u8`/`.mpd`/`.mp4`/`.mp3`/`.m4a`/`.jpg`/`.webp`, rejecting `< 50 KB` ad/tracking pixels, blocking Widevine/ClearKey `pssh`/`SAMPLE-AES` DRM), floating `#FF5E13` `"Grab Detected Media (N)"` pill, and **Flow D** automatic cookie capture -> `platform_sessions` update -> pending URL retry.
  - Implement `CobaltFallbackClient.kt` (Cobalt v10 `POST /` parsing `tunnel`, `redirect`, `picker`, `local-processing`, `error`, disabled by default, zero-cookie invariant).
- **Verification Checklist:**
  - `./gradlew :core:data:testDebugUnitTest :core:extractor:testDebugUnitTest :feature:browser:testDebugUnitTest` (MockWebServer tests for Cobalt v10 all 5 statuses + cookie header absence assertion; Cookie Vault encrypt/decrypt round-trip test; Sniffer MIME/size/DRM filter tests).
  - Manual device test: Sign into a test platform in `Browser`, verify `platform_sessions` updates to `ACTIVE`, verify `--cookies` ephemeral temp file is deleted immediately after probe.
- **Exit Gate:** Resilient auth, traffic-sniffing, and Cobalt fallback pipelines verified.

### Milestone 5 (Prompt 11): `WorkManager` Download Pipeline, Muxing & Batch Orchestrator
- **Scope:**
  - Implement `DownloadWorker` and `BatchMuxWorker` (`@HiltWorker`, `FOREGROUND_SERVICE_TYPE_DATA_SYNC`, `POST_NOTIFICATIONS` guard, `NetworkType.UNMETERED` Wi-Fi constraint, `StatFs` `+ 150 MB` pre-flight check).
  - Wire **Two-Phase Just-in-Time CDN Resolution** (`resolve_direct_urls` right before byte transfer), OkHttp `Range` resume downloader with `HostRateLimiter` (`maxRequestsPerHost = 2`, `800ms–2000ms` jitter, `--sleep-interval`, HTTP `429` exponential backoff).
  - Implement `:core:media` 3-Tier post-processing: Tier 1 **Media3 `Transformer` + `media3-muxer`** (Reddit/YouTube DASH & Bluesky HLS -> `.mp4`), Tier 2 **`ImageDecoder`/`BitmapFactory`** (static `.webp` -> `.jpg`/`.png` + EXIF), Tier 3 **16 KB-aligned FFmpeg native binary** (`.mp3` audio encode, Opus/WebM remux, animated WebP).
  - Wire `BatchOrchestrator`: creates `download_batches` + `N` `download_items`, recalculates aggregate progress, handles `PARTIAL_FAILURE` (`Retry Failed`), and cleans up `.part` orphans on cancel or app startup.
- **Verification Checklist:**
  - `./gradlew :app:testDebugUnitTest :core:media:connectedDebugAndroidTest` (Media3 DASH muxing integration test, Range resume & partial cleanup tests, Batch status aggregation tests).
  - Manual device test: Download 5-item Instagram carousel, Reddit DASH video, TikTok Photo-Mode (`slides + .mp3`), toggle Airplane Mode mid-download and verify resume -> verify playable files in Gallery & `vault_entries`.
- **Exit Gate:** End-to-end background download, muxing, and batch reliability verified.

### Milestone 6 (Prompt 12): Complete Compose UI Screens, Bottom Sheets & Embedded Vault Player
- **Scope:**
  - Build all 5 screens + modals strictly matching [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md) & [`docs/03-app-flow.md`](file:///Users/thebass/Projects/grabem/docs/03-app-flow.md):
    - `:feature:grab`: URL Grabber Bar (Idle + `1.5dp` `#FF5E13`→`#FFC000` Scanning orbital sweep), Clipboard banner, **Format & Carousel Picker Bottom Sheet** (multi-tile checkbox grid, `Video | Audio | Images`, quality chips, `> 10` logged-in bulk warning banner).
    - `:feature:queue`: Active & Batch Queue cards with custom `Canvas` **`ClawGripProgressBar`** (downward impact pulse + `#FFC000` 450ms completion flash), Pause/Resume/Retry/Cancel, all 7 error/empty states.
    - `:feature:vault`: 2/3-col Coil grid, search bar, platform & media-type filter chips, multi-select Share/Delete, **Full-Screen OLED Media3 Player** (`#050505` viewport, auto-hiding controls, ±10s, speed) & Image Lightbox.
    - `:feature:settings`: Preferences UI, **Platform Cookie Status Badges** (`Active`, `Refresh soon`, `Expired`, `Public only`), `cookies.txt` import, Cobalt settings, OTA update status card.
  - Full WCAG 2.2 AA & Reduced Motion (`LocalReducedMotion`) verification pass (`48dp` targets, TalkBack `semantics`).
- **Verification Checklist:**
  - `./gradlew testDebugUnitTest :app:connectedDebugAndroidTest` (Compose UI tests verifying touch targets `>= 48dp`, state rendering across Empty/Loading/Success/PartialFailure/AuthRequired/Offline/StorageFull, and Reduced Motion fallbacks).
  - Visual & Accessibility check via `adb` screenshot + Android Accessibility Scanner across all 5 tabs and Bottom Sheets.
- **Exit Gate:** Pixel-faithful True OLED UI and full user journeys (Flows A–F) operational.

### Milestone 7 (Prompt 13): OTA `.whl` Updater, Full Test Suite, 16 KB & R8 Verification, Signed Release APK
- **Scope:**
  - Implement `OtaWheelUpdater` & `OtaUpdateWorker` (Flow G: GitHub Releases / PyPI `.whl` fetch to `filesDir/py_updates/staging/`, SHA-256 verification, zero-`.so` zip validation, atomic promote to `active/`, `sys.path` prepend + `sys.modules` reload, smoke test & automatic rollback).
  - Expand unit/integration/UI test suite to `>= 80%` coverage on `:core:domain`, `:core:data`, `:core:extractor`, and `:core:media` (`kover` / JaCoCo report).
  - Run full R8 release minification (`isMinifyEnabled = true`, `isShrinkResources = true`), configure signing config, and run **16 KB ELF Page-Size alignment verification** across every `.so` in the release APK.
- **Verification Checklist:**
  - `./gradlew testReleaseUnitTest lintRelease assembleRelease`
  - Inspect release APK with `llvm-readelf -l` (verify `Align 0x4000` on every `lib/**/*.so`, including `libpython3.13.so` and FFmpeg `.so`) + `zipalign -c -P 16 -v 4 app-release.apk`.
  - Install signed `app-release.apk` on physical/emulator API 24+ and API 35 (16 KB emulator image) and smoke-test Flows A–G end-to-end.
- **Exit Gate:** Verified, R8-minified, 16 KB-aligned signed `app-release.apk` ready for distribution.

---

## 3. Master Risk Register & Mitigations

| Risk | Impact | Likelihood | Concrete Mitigation Strategy |
| :--- | :---: | :---: | :--- |
| **Chaquopy ABI / 16 KB Page-Size Failure** | Critical | Medium | Pin **Chaquopy `17.2.0` + Python `3.13` + NDK `27.2.12479018`**, enforce pure-Python-only `pip` & OTA `.whl` packages (reject any wheel containing `.so`), set `useLegacyPackaging = false`, and gate Milestone 7 on `llvm-readelf -l` (`0x4000`) + `zipalign -c -P 16` + API 35 16 KB emulator boot. |
| **FFmpeg Packaging / Defunct `ffmpeg-kit`** | High | High | Never reference defunct `com.arthenica:ffmpeg-kit-*` Maven artifacts. Handle 85%+ of muxing/image tasks natively via **Media3 `Transformer`** & **`ImageDecoder`** (zero `.so`), isolating FFmpeg to a verified 16 KB-aligned source build (`FFmpegKitNext` / custom NDK r27+ `libffmpeg_jni.so` linked with `-Wl,-z,max-page-size=16384`) split by ABI. |
| **Instagram / X / TikTok Rate Limits & Account Locks** | High | High | Enforce per-host `maxRequestsPerHost = 2`, randomized `--sleep-interval` (`1.0–3.0s`) + OkHttp jitter (`800–2000ms`), `HTTP 429` exponential backoff circuit breaker, and mandatory `#FF9F0A` bulk-warning banner (`> 10` items with active Cookie Vault session). |
| **Android 14+ / 15 / 16 Foreground Service & Notification Restrictions** | Medium | High | Declare `FOREGROUND_SERVICE_DATA_SYNC` + `android:foregroundServiceType="dataSync"` in Manifest, guard `POST_NOTIFICATIONS` runtime prompt cleanly on API 33+, handle `ForegroundServiceStartNotAllowedException` gracefully when enqueuing from background, and rely on `WorkManager` expedited/long-running jobs. |
| **OTA `.whl` Breaking Extractor Import** | Medium | Medium | Stage outside active path, verify SHA-256 + pure-Python ZIP structure before extraction, execute immediate `yt_dlp` / `gallery_dl` import smoke test, and auto-rollback to APK-bundled baseline on any failure. |

---

## 4. Pre-Coding Readiness Check (6-Doc Consistency Gate)

All six foundational specification documents in [`docs/`](file:///Users/thebass/Projects/grabem/docs) are complete, cross-referenced, and reconciled with zero open contradictions:

1. [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md) — Brand asset audit (`grabemdesign/`), True OLED tokens (`#050505` / `#121212` / `#FF5E13` / `#FFC000` / `#6C6C6C`), `Space Grotesk`/`Inter`/`JetBrains Mono`, `48dp` targets, Claw-Grip & motion specs.
2. [`docs/02-prd.md`](file:///Users/thebass/Projects/grabem/docs/02-prd.md) — 9-platform matrix, P0/P1 testable acceptance criteria, local-first privacy & anti-ban rules.
3. [`docs/03-app-flow.md`](file:///Users/thebass/Projects/grabem/docs/03-app-flow.md) — 5-tab navigation shell (`Grab`, `Browser`, `Queue`, `Vault`, `Settings`), Flows A–G Mermaid diagrams, 7-state screen/sheet matrix.
4. [`docs/04-trd.md`](file:///Users/thebass/Projects/grabem/docs/04-trd.md) — `minSdk = 24`, `targetSdk = 35`, 16 KB ELF alignment, Chaquopy `17.2.0` + Python `3.13`, Smart URL Router, 3-tier Media3/FFmpeg pipeline, `EncryptedFile` Cookie Vault, OTA `.whl` updater, R8 rules.
5. [`docs/05-backend-schema.md`](file:///Users/thebass/Projects/grabem/docs/05-backend-schema.md) — 5-table Room ERD (`download_batches`, `download_items`, `vault_entries`, `platform_sessions`, `extractor_versions`), DataStore prefs, Kotlin↔Python `v1.0` JSON schemas, Cobalt v10 contract.
6. [`docs/06-implementation-plan.md`](file:///Users/thebass/Projects/grabem/docs/06-implementation-plan.md) — Complete modular tree, Milestones 1–7 mapped to Prompts 7–13, per-milestone verification commands, and risk mitigations.

**Gate Status:** Ready to begin implementation in **Step 7 (Milestone 1: Project Setup, Brand Assets & True OLED Dark Theme)**.
