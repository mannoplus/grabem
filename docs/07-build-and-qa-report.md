# Grab'em — Final Build, Security & QA Verification Report

> **Document ID:** `07-build-and-qa-report`  
> **Application ID:** `com.grabem.app` (`1.0.0-alpha01`, `versionCode = 1`)  
> **Status:** Codebase Complete, Verified via JVM/Robolectric Tests, Android Lint, R8 Release Build & 16 KB ELF Audit (Pending Physical/16 KB Emulator Sideload Smoke Test)

---

## 1. Build Artifacts & R8 Release Summary

| Artifact / Output | Path | Verified Size / State | Signature / Minification |
| :--- | :--- | :--- | :--- |
| **Debug APK** | [`app/build/outputs/apk/debug/app-debug.apk`](file:///Users/thebass/Projects/grabem/app/build/outputs/apk/debug/app-debug.apk) | `72,394,634` bytes (`~69M`) | Android Debug (`APK Signature Scheme v2`, `RSA 2048`) |
| **Release APK (R8)** | [`app/build/outputs/apk/release/app-release-unsigned.apk`](file:///Users/thebass/Projects/grabem/app/build/outputs/apk/release/app-release-unsigned.apk) | `50,257,059` bytes (`~48M`) | Unsigned release template; `isMinifyEnabled = true`, `isShrinkResources = true` (`~30.6%` smaller than debug) |
| **R8 Mapping & Diagnostics** | [`app/build/outputs/mapping/release/`](file:///Users/thebass/Projects/grabem/app/build/outputs/mapping/release/mapping.txt) | Generated cleanly (`configuration.txt`, `mapping.txt`, `resources.txt`, `seeds.txt`, `usage.txt`) | Governed by [`app/proguard-rules.pro`](file:///Users/thebass/Projects/grabem/app/proguard-rules.pro) |
| **Signing Config Template** | [`keystore.properties.example`](file:///Users/thebass/Projects/grabem/keystore.properties.example) | Committed template (`keystore.properties` git-ignored) | Supports `keystore.properties` or `GRABEM_KEYSTORE_*` env vars in [`app/build.gradle.kts`](file:///Users/thebass/Projects/grabem/app/build.gradle.kts) |

### Toolchain & Bundled Python Environment
- **Android SDK / NDK:** `minSdk = 24`, `targetSdk = 35`, `compileSdk = 35`, `ndkVersion = "27.1.12297006"`
- **Build Stack:** AGP `8.9.1`, Kotlin `2.1.20`, KSP `2.1.20-2.0.1`, Hilt `2.56.2`, Room `2.7.1`, WorkManager `2.10.1`, Media3 `1.6.1`, Coil `3.1.0`, Jetpack Security Crypto `1.1.0-alpha06` (configured in [`gradle/libs.versions.toml`](file:///Users/thebass/Projects/grabem/gradle/libs.versions.toml))
- **Embedded Python Runtime:** Chaquopy `17.2.0` targeting Python `3.13` across `arm64-v8a` and `x86_64` ([`core/extractor/build.gradle.kts`](file:///Users/thebass/Projects/grabem/core/extractor/build.gradle.kts))
- **Bundled Pip Wheels (verified inside APK `assets/chaquopy/requirements-common.imy`):**
  - `yt-dlp` (`2026.11.23`)
  - `gallery-dl` (`1.32.21`)
  - `requests` (`2.34.2`)
  - Transitive pure-Python dependencies: `certifi` (`2026.11.20`), `charset_normalizer` (`3.5.3`), `idna` (`3.20`), `urllib3` (`2.8.0`)

---

## 2. Verification Results (Tests & Android Lint)

Verified command run after all Milestone 7 edits:

```bash
export JAVA_HOME=/Users/thebass/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home
./gradlew :core:common:test :core:domain:test testDebugUnitTest lintDebug assembleDebug assembleRelease --no-daemon --stacktrace
# Exit Code: 0 (BUILD SUCCESSFUL)
```

### 2.1 Unit & Component Test Breakdown (`48 / 48` Passing)

Parsed directly from JUnit XML reports across `16` suites:

| Module | Test Suite | Tests | Failures | Errors | Skipped | Verification Method |
| :--- | :--- | :---: | :---: | :---: | :---: | :--- |
| `:core:common` | `ByteFormattersTest` | 2 | 0 | 0 | 0 | JVM JUnit 4 |
| `:core:common` | `ShareTextParserTest` | 4 | 0 | 0 | 0 | JVM JUnit 4 |
| `:core:data` | `GrabEmDatabaseTest` | 3 | 0 | 0 | 0 | Robolectric + Room in-memory DB |
| `:core:data` | `BatchDownloadOrchestratorTest` | 3 | 0 | 0 | 0 | Robolectric + Room + WorkManager Test Helper |
| `:core:data` | `MediaDownloadWorkerTest` | 3 | 0 | 0 | 0 | Robolectric + Fake `ExtractorBridge` |
| `:core:data` | `OtaUpdateManagerTest` | 2 | 0 | 0 | 0 | Robolectric + Room + `MockWebServer` + `FakeOtaExtractorBridge` |
| `:core:data` | `UserPreferencesRepositoryTest` | 2 | 0 | 0 | 0 | JVM JUnit 4 + Jetpack DataStore |
| `:core:data` | `MediaExtractorGatewayTest` | 2 | 0 | 0 | 0 | JUnit + Fake `ExtractorBridge` |
| `:core:data` | `EncryptedCookieVaultTest` | 2 | 0 | 0 | 0 | Robolectric + Fake Crypto Storage + Room |
| `:core:data` | `NetscapeCookieSerializerTest` | 3 | 0 | 0 | 0 | JVM JUnit 4 |
| `:core:designsystem` | `GrabFormatSheetStateTest` | 2 | 0 | 0 | 0 | JVM JUnit 4 |
| `:core:extractor` | `SmartUrlRouterTest` | 8 | 0 | 0 | 0 | JVM JUnit 4 |
| `:core:extractor` | `CobaltFallbackClientTest` | 3 | 0 | 0 | 0 | OkHttp `MockWebServer` |
| `:core:extractor` | `ExtractorContractSerializationTest` | 2 | 0 | 0 | 0 | `kotlinx.serialization` JSON round-trip |
| `:core:media` | `MediaPostProcessorTest` | 4 | 0 | 0 | 0 | Robolectric + Media3/Bitmap fallbacks |
| `:feature:browser` | `MediaTrafficSnifferTest` | 3 | 0 | 0 | 0 | JVM JUnit 4 request classifier |
| **Total** | **16 Suites** | **48** | **0** | **0** | **0** | **100% Pass (`0` skipped)** |

> [!NOTE]
> **Verification Scope & Remaining Device Checks:**
> - All `:core:*` and `:feature:browser` suites run on JVM / Robolectric (`FakeOtaExtractorBridge` and test doubles are used for Chaquopy native bridge calls because `libchaquopy_java.so` / Python `3.13` require an Android ART target).
> - `adb devices -l` reported zero connected physical devices or emulators at verification time, so `connectedDebugAndroidTest` and end-to-end live network extractions were not run on device here. Follow Section 7 before tagging a public release.
> - JaCoCo / Kover code coverage metrics were not generated during this run.

### 2.2 Android Lint (`lintDebug`, `abortOnError = true`)

All 10 Android modules completed `lintDebug` with **0 errors**:

| Module | Errors | Warnings | Summary of Informational / Non-Blocking Warnings |
| :--- | :---: | :---: | :--- |
| `:app` | **0** | 102 | `GradleDependency` update hints (`libs.versions.toml`), `OldTargetApi` (`targetSdk = 35`), `DataExtractionRules` (`allowBackup="false"`), `IconDuplicates` / `IconLauncherShape` on mipmaps |
| `:core:designsystem` | **0** | 16 | `Typos` inside Google Fonts certificate base64 blocks (`font_certs.xml`) |
| `:core:media` | **0** | 4 | `UseKtx` (`Uri.parse(...)` suggestion in `MediaStoreRepositoryImpl.kt`) |
| `:feature:browser` | **0** | 2 | `UseKtx` suggestions (`toColorInt()` / `toUri()`) |
| `:feature:vault` | **0** | 5 | `UseKtx` suggestions (`toUri()` in `VaultMediaPlayer.kt` / `VaultScreen.kt`) |
| `:core:data`, `:core:extractor`, `:feature:grab`, `:feature:queue`, `:feature:settings` | **0** | **0** | `No issues found.` |

---

## 3. 16 KB Page-Size & ZIP Alignment Audit

Both built APKs were inspected with Android SDK Build Tools `35.0.0` (`zipalign`) and NDK `27.1.12297006` (`llvm-readelf -l`):

| Check | Target | Result | Evidence |
| :--- | :--- | :---: | :--- |
| **ZIP 16 KB Page Alignment (`zipalign -c -P 16 -v 4`)** | `app-debug.apk` | **PASS** | `Verification succesful` (exit `0`) |
| **ZIP 16 KB Page Alignment (`zipalign -c -P 16 -v 4`)** | `app-release-unsigned.apk` | **PASS** | `Verification succesful` (exit `0`) |
| **Native Packaging Flag** | Merged `AndroidManifest.xml` | **PASS** | `useLegacyPackaging = false` -> `android:extractNativeLibs="false"` |
| **APK `lib/arm64-v8a/*.so` ELF `LOAD` Align** | 11 native libraries (`libchaquopy_java.so`, `libpython3.13.so`, `libpython3.so`, SSL/crypto/sqlite, `libandroidx.graphics.path.so`, `libdatastore_shared_counter.so`) | **PASS (`11/11`)** | Every `LOAD` segment reports `0x4000` |
| **APK `lib/x86_64/*.so` ELF `LOAD` Align** | 11 native libraries matching `arm64-v8a` | **PASS (`11/11`)** | Every `LOAD` segment reports `0x4000` |
| **Chaquopy `assets/chaquopy/bootstrap-native/{arm64-v8a,x86_64}/*.so`** | 24 Python C-extension/bootstrap `.so` files (12 per ABI) | **PASS (`24/24`)** | Every `LOAD` segment reports `0x4000` |
| **Chaquopy `.imy` Embedded Native Modules** | `requirements-arm64-v8a.imy` (2 `.so`), `requirements-x86_64.imy` (2 `.so`), `stdlib-arm64-v8a.imy` (46 `.so`), `stdlib-x86_64.imy` (46 `.so`) | **PASS (`96/96`)** | `non_0x4000 = 0` across all 96 `.so` binaries (`yt_dlp`'s three `yt.solver.*.js` files inside `requirements-common.imy` are JS text scripts, not ELF binaries) |
| **OTA `.whl` Runtime Guard** | [`WheelIntegrityValidator.kt`](file:///Users/thebass/Projects/grabem/core/data/src/main/kotlin/com/grabem/core/data/ota/WheelIntegrityValidator.kt) | **ENFORCED** | Rejects `.so`, `.so.*`, `.dll`, `.dylib`, `.pyd`, `.exe`, and `.sl` entries before extracting OTA updates |
| **Total Audited Native ELF `.so` Binaries** | Release & Debug APKs | **142 / 142 (`100%`)** | **Zero** non-16 KB aligned `.so` binaries shipped |

---

## 4. Security, Privacy & Manifest Compliance Audit

### 4.1 Merged Release Manifest & Permissions (`app/build/intermediates/merged_manifest/release/.../AndroidManifest.xml`)
- **Minimal Permissions Only:** Declares `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, and `WRITE_EXTERNAL_STORAGE` capped at `android:maxSdkVersion="28"`, plus WorkManager library permissions (`WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`) and signature-level `com.grabem.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. Zero `MANAGE_EXTERNAL_STORAGE`, camera, microphone, location, or contacts permissions.
- **Android 11+ Scoped Storage:** [`MediaStoreRepositoryImpl.kt`](file:///Users/thebass/Projects/grabem/core/media/src/main/kotlin/com/grabem/core/media/storage/MediaStoreRepositoryImpl.kt) publishes downloads exclusively via `MediaStore` (`IS_PENDING` atomic writes) or SAF `DocumentFile` URIs—no raw `/sdcard/` path writes.
- **Foreground Service Typing:** Binary `AndroidManifest.xml` (verified via `aapt2 dump xmltree`) compiles `androidx.work.impl.foreground.SystemForegroundService` with `foregroundServiceType=0x00000001` (`dataSync`).
- **Android 13+ Notification Runtime Permission:** [`MainActivity.kt`](file:///Users/thebass/Projects/grabem/app/src/main/kotlin/com/grabem/app/MainActivity.kt#L182-L192) checks `Manifest.permission.POST_NOTIFICATIONS` on `API >= 33` (`Build.VERSION_CODES.TIRAMISU`) and requests permission gracefully without blocking downloads if declined.
- **Component Export & Backup Hardening:** `android:allowBackup="false"`. Only `MainActivity` and `ShareReceiverActivity` (`ACTION_SEND` `text/plain`, `image/*`, `video/*`; `ACTION_SEND_MULTIPLE` `image/*`, `video/*`) are exported app components. [`DownloadCancelReceiver`](file:///Users/thebass/Projects/grabem/core/data/src/main/kotlin/com/grabem/core/data/download/DownloadCancelReceiver.kt) is `exported="false"`.

### 4.2 Credential Vault, Logging & Third-Party Dependency Audit
- **Hardware Keystore Encryption:** [`EncryptedCookieVaultImpl.kt`](file:///Users/thebass/Projects/grabem/core/data/src/main/kotlin/com/grabem/core/data/vault/EncryptedCookieVaultImpl.kt) and [`JetpackEncryptedCookieStorage.kt`](file:///Users/thebass/Projects/grabem/core/data/src/main/kotlin/com/grabem/core/data/vault/JetpackEncryptedCookieStorage.kt) store Netscape cookie blobs in `filesDir/cookie_vault` encrypted via `MasterKey.KeyScheme.AES256_GCM` and `EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB`. Room `platform_sessions` stores status, domain, sync timestamp, and encrypted filename only—never cookie contents.
- **Ephemeral Handle Hygiene:** Extractor execution uses `withDecryptedCookieFile(platform) { ... }`, writing an owner-only (`0600`) temporary file under `cacheDir/ephemeral_cookies` and zero-filling + deleting it immediately inside `ScopedFileCookieHandle.close()`, backed by a 1-hour stale TTL cleanup in `EncryptedCookieVaultImpl` and a 2-hour startup sweep in [`GrabemApplication.kt`](file:///Users/thebass/Projects/grabem/app/src/main/kotlin/com/grabem/app/GrabemApplication.kt#L60-L65).
- **Logcat & Plaintext Scan:** Running `grep -rnE "Log\.|println\(|print\(|arthenica|ffmpeg-kit" app/src/main core/*/src/main feature/*/src/main` returned **zero** `Log.*`, `println(`, or `print(` calls in Kotlin/Python production code.
- **Zero Defunct `ffmpeg-kit` Artifacts:** No `com.arthenica:ffmpeg-kit-*` dependencies or native `.so` binaries exist anywhere in the project or APK (`MediaPostProcessorImpl` handles transmuxing/audio extraction natively with Media3 `Transformer` and WebP conversion with Android `ImageDecoder` / `BitmapFactory`, keeping `FfmpegBinaryFallback` as an optional non-bundled fallback).
- **Cobalt Opt-In Isolation:** [`CobaltFallbackClient.kt`](file:///Users/thebass/Projects/grabem/core/extractor/src/main/kotlin/com/grabem/core/extractor/cobalt/CobaltFallbackClient.kt) is disabled by default (`cobaltEnabled = false`) and configured with `CookieJar.NO_COOKIES`, ensuring Cookie Vault credentials are never transmitted to any third-party or self-hosted Cobalt endpoint.

---

## 5. OTA Extractor Auto-Updater (Flow G) Architecture Summary

Implemented across [`OtaUpdateManagerImpl.kt`](file:///Users/thebass/Projects/grabem/core/data/src/main/kotlin/com/grabem/core/data/ota/OtaUpdateManagerImpl.kt), [`WheelIntegrityValidator.kt`](file:///Users/thebass/Projects/grabem/core/data/src/main/kotlin/com/grabem/core/data/ota/WheelIntegrityValidator.kt), [`ExtractorUpdateWorker.kt`](file:///Users/thebass/Projects/grabem/core/data/src/main/kotlin/com/grabem/core/data/ota/ExtractorUpdateWorker.kt), [`bootstrap.py`](file:///Users/thebass/Projects/grabem/core/extractor/src/main/python/grabem_engine/bootstrap.py), and [`SettingsScreen.kt`](file:///Users/thebass/Projects/grabem/feature/settings/src/main/kotlin/com/grabem/feature/settings/SettingsScreen.kt):

1. **Scheduling & Manual Trigger:** `GrabemApplication` enqueues a unique 24-hour periodic WorkManager job (`grabem_ota_extractor_update`) requiring unmetered Wi-Fi (`NetworkType.UNMETERED`) and non-low battery. Users can also check immediately via `"Check & Apply OTA Updates"` in Settings.
2. **Pure-Python Wheel Fetch & Verification:** Queries PyPI JSON endpoints (`/pypi/yt-dlp/json`, `/pypi/gallery-dl/json`) for `-py3-none-any.whl` builds, stages downloads in `filesDir/py_updates/staging`, verifies exact SHA-256 digests, enforces path-traversal + `120 MB` bomb guards, and rejects any wheel containing native binary extensions (`.so`, `.dll`, `.dylib`, etc.).
3. **Atomic Promotion & Self-Test Rollback:** Backs up the prior `filesDir/py_updates/active` snapshot, copies verified modules into `active`, prepends `active` ahead of Chaquopy bundled packages via `bootstrap.prepare_ota_path`, purges cached `sys.modules`, and executes `verifyOtaEngine` (`yt_dlp` & `gallery_dl` import check). Any failure triggers `performRollbackLocked`, restoring the previous snapshot or reverting cleanly to APK-bundled wheels and clearing OTA fields in Room (`extractor_versions`). `GrabemApplication` also invokes `verifyActiveOrRollback()` asynchronously at cold start.

---

## 6. Supported Platform & Flow Coverage Matrix

| Platform / Flow | Router / Engine Mapping | Cookie Vault Auth | Special Handling & Fallback Path | Verification Coverage |
| :--- | :--- | :--- | :--- | :--- |
| **YouTube** (`youtube.com`, `youtu.be`) | `YT_DLP` ([`SmartUrlRouter.kt`](file:///Users/thebass/Projects/grabem/core/extractor/src/main/kotlin/com/grabem/core/extractor/SmartUrlRouter.kt)) | Public / browser fallback | DASH video+audio muxed via Media3 `Transformer` ([`MediaPostProcessorImpl.kt`](file:///Users/thebass/Projects/grabem/core/media/src/main/kotlin/com/grabem/core/media/postprocess/MediaPostProcessorImpl.kt)) | Router + Mux unit tests; live E2E pending device test |
| **Instagram** (`instagram.com`, `instagr.am`) | `GALLERY_DL` (`/p/`, `/stories/`) / `YT_DLP` (`/reel/`) | Supported (`.instagram.com`) | Multi-item carousel batching; logged-in WebView login + cookie sync | Router + Vault + Batch tests; live E2E pending device test |
| **Threads** (`threads.net`, `threads.com`) | `YT_DLP` -> `OPENGRAPH` | Supported (`.threads.net`) | OpenGraph fallback (`og:video` / `og:image`) + WebView sniffer | Router + Vault tests; live E2E pending device test |
| **X (Twitter)** (`x.com`, `twitter.com`, `t.co`) | `GALLERY_DL` (`/photo/`) / `YT_DLP` (video) | Supported (`.x.com`) | `upgrade_x_image_orig` rewrites `pbs.twimg.com` to `?name=orig` ([`extractor_router.py`](file:///Users/thebass/Projects/grabem/core/extractor/src/main/python/grabem_engine/extractor_router.py)) | Router + Vault tests; live E2E pending device test |
| **TikTok** (`tiktok.com`) | `GALLERY_DL` (`/photo/`) / `YT_DLP` (video) | Supported (`.tiktok.com`) | Watermark-free slide items + selectable slideshow audio track | Router + Vault + Batch tests; live E2E pending device test |
| **Reddit** (`reddit.com`, `redd.it`, `v.redd.it`, `i.redd.it`) | `GALLERY_DL` (`/gallery/`, `i.redd.it`) / `YT_DLP` (`v.redd.it`) | Supported (`.reddit.com`) | DASH audio/video muxing; multi-image gallery batching | Router + Mux + Vault tests; live E2E pending device test |
| **Bluesky** (`bsky.app`, `bsky.social`, `bsky.dev`) | `ATPROTO` (`app.bsky.feed.getPostThread`) -> `YT_DLP` | Supported (`.bsky.app`) | Direct HLS `.m3u8` playlist + full-res `app.bsky.embed.images` | Router unit tests; live E2E pending device test |
| **Discord** (`cdn.discordapp.com`, `media.discordapp.net`, `discord.com`) | `DIRECT` / `OPENGRAPH` | Share-sheet `SEND` (`media/*`) | Pre-probe hex `ex=` CDN expiration check + offline direct share intake | Router `EXPIRED_CDN` unit test + Share intake path |
| **LINE / LINE VOOM** (`line.me`, `lin.ee`) | `OPENGRAPH` -> `YT_DLP` | Supported (`.line.me`) | Public VOOM OpenGraph extraction + zero-network private chat `ACTION_SEND` URI intake ([`ShareReceiverActivity.kt`](file:///Users/thebass/Projects/grabem/app/src/main/kotlin/com/grabem/app/ShareReceiverActivity.kt)) | Router + Vault tests; Share `media/*` pending device test |
| **Generic HTTP(S) & Browser Sniffer** | `YT_DLP` -> `OPENGRAPH` / [`MediaTrafficSniffer.kt`](file:///Users/thebass/Projects/grabem/feature/browser/src/main/kotlin/com/grabem/feature/browser/sniffer/MediaTrafficSniffer.kt) | Domain WebView cookies / `NO_COOKIES` Cobalt opt-in | Filters ads/trackers `<50KB`, blocks DRM (`PSSH` / `EXT-X-KEY` DRM), captures `Referer`/`User-Agent`, optional Cobalt fallback | `MediaTrafficSnifferTest` + `CobaltFallbackClientTest` |

---

## 7. Release Signing & Device Verification Instructions

### 7.1 Sign the Release APK Locally
1. Create a PKCS#12 release keystore (if you do not already have one):
   ```bash
   keytool -genkeypair -v -keystore release-keystore.jks \
     -alias grabem-release -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Configure credentials via [`keystore.properties.example`](file:///Users/thebass/Projects/grabem/keystore.properties.example) -> `keystore.properties` (git-ignored) **or** export environment variables (`GRABEM_KEYSTORE_FILE`, `GRABEM_KEYSTORE_PASSWORD`, `GRABEM_KEY_ALIAS`, `GRABEM_KEY_PASSWORD`).
3. Build the signed, R8-minified release APK and verify alignment + v2/v3 signature:
   ```bash
   ./gradlew :app:assembleRelease
   /Users/thebass/Library/Android/sdk/build-tools/35.0.0/zipalign -c -P 16 -v 4 app/build/outputs/apk/release/app-release.apk
   /Users/thebass/Library/Android/sdk/build-tools/35.0.0/apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
   ```

### 7.2 Device Sideload & Smoke-Test Checklist (Physical Device & API 35 16 KB Emulator)
```bash
# Install debug or signed release APK over USB / 16 KB Android 15 emulator
adb install -r app/build/outputs/apk/release/app-release.apk
```

Recommended end-to-end manual verification on target device:
1. **Cold Launch & Permissions:** Verify True OLED (`#050505`) splash transition and Android 13+ notification permission prompt; confirm zero crash on startup and cold-start Chaquopy init.
2. **Flows A & B (Paste / Share URL):** Share a YouTube or TikTok post from an external app into `ShareReceiverActivity` and paste a Bluesky/X URL into `GrabScreen`; verify format picker, background `WorkManager` `dataSync` notification, muxed `.mp4` playback in `VaultScreen`, and visibility in system Gallery (`Movies/GrabEm` / `Pictures/GrabEm`).
3. **Flow C (Offline Direct Share):** Share an image/video directly from Discord or LINE (`ACTION_SEND` / `ACTION_SEND_MULTIPLE` `media/*`) with Airplane Mode enabled and verify atomic local Vault save.
4. **Flows D & E (Auth & Browser Sniffer):** Sign into a gated platform in `BrowserScreen` (verifying `Active` badge in `SettingsScreen`), load a JS-heavy stream page, confirm `"Grab Detected Media (N)"` floating pill works, and inspect `logcat` (`adb logcat -d | grep -i sessionid`) to confirm zero leaked secrets.
5. **Flows F & G (Batch & OTA Updater):** Grab a multi-photo Instagram/Reddit carousel via Queue (`ClawProgressBar`), and trigger `"Check & Apply OTA Updates"` + `"Inspect Extractor Runtime"` in Settings to confirm live PyPI pure-Python wheel verification against Android ART.
