# Grab'em — App Flow & Navigation Specification

> **Document ID:** `03-app-flow`  
> **Status:** Locked Navigation & Interaction Contract (Pre-TRD Gate)  
> **Design System:** [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md)  
> **Product Requirements:** [`docs/02-prd.md`](file:///Users/thebass/Projects/grabem/docs/02-prd.md)

---

## 1. Top-Level Navigation Map & Modal Hierarchy

### 1.1 Bottom Navigation Bar Architecture (5-Tab True OLED Shell)

To give every primary workflow defined in [`docs/02-prd.md`](file:///Users/thebass/Projects/grabem/docs/02-prd.md) one-tap thumb reachability without nested drawers, Grab'em's `MainActivity` hosts a **5-destination bottom navigation bar** styled per [`docs/01-ui-ux-design.md`](file:///Users/thebass/Projects/grabem/docs/01-ui-ux-design.md) (`72dp` height + `navigationBarsPadding()`, `#121212` Stealth Gray fill, `1dp` top `#262626` Graphite Outline, `tonalElevation = 0.dp`, `#FF5E13` active icon/indicator, `#6C6C6C` inactive icons, `≥ 48dp` hit zones):

| Tab Order | Route (`@Serializable`) | Label | Badge / Indicator | Primary Responsibility |
| :---: | :--- | :--- | :--- | :--- |
| **1** | `GrabRoute` | `Grab` | Clipboard quick-chip | URL Grabber bar, clipboard detect, platform quick-launch, recent grabs summary |
| **2** | `BrowserRoute` | `Browser` | `"N"` `#FF5E13` sniffed dot | Embedded Chromium WebView, silent stream sniffer, authenticated login |
| **3** | `QueueRoute` | `Queue` | Live active count (`#FF5E13` / `#FFC000`) | Active, paused, batch-grouped, and failed download tasks (`Claw-Grip` progress) |
| **4** | `VaultRoute` | `Vault` | Unseen download dot | Local offline MediaStore/SAF gallery, search, platform filters, multi-select |
| **5** | `SettingsRoute` | `Settings` | `#FF9F0A`/`#FF453A` cookie or OTA alert dot | Quality/network defaults, Cookie Vault badges, Cobalt opt-in, OTA `.whl` updater |

> [!NOTE]
> **Reconciliation with `01-ui-ux-design.md`:** The initial UI spec drafted a 3-tab shell before the PRD expanded the Chromium WebView sniffer and dedicated Queue into first-class daily workflows. Splitting into **5 top-level tabs (`Grab`, `Browser`, `Queue`, `Vault`, `Settings`)** preserves `≥ 48dp` tap width per item on `360dp+` phones while preventing crowded tab nesting.

### 1.2 Navigation & Modal/Sheet Hierarchy Flowchart

```mermaid
flowchart TD
    Launch["App Launch / Intent Entry"] --> EntryCheck{"Entry Type?"}
    EntryCheck -->|"Launcher / Notification"| MainShell["MainActivity (5-Tab OLED Shell)"]
    EntryCheck -->|"ACTION_SEND text/plain (URL)"| ShareOverlay["ShareReceiverActivity (#050505 75% Scrim)"]
    EntryCheck -->|"ACTION_SEND / MULTIPLE (media/*)"| DirectMedia["Direct Media Intake Pipeline"]

    MainShell --> TabGrab["Tab 1: Grab (Home)"]
    MainShell --> TabBrowser["Tab 2: Browser (WebView + Sniffer)"]
    MainShell --> TabQueue["Tab 3: Queue (Active & Batch)"]
    MainShell --> TabVault["Tab 4: Vault (Gallery)"]
    MainShell --> TabSettings["Tab 5: Settings & Cookie Vault"]

    TabGrab -->|"Submit URL / Clipboard"| Probe["Metadata Probe (Scanning Border)"]
    ShareOverlay --> Probe
    TabBrowser -->|"Tap Floating Grab Pill"| PickerSheet

    Probe -->|"Resolved"| PickerSheet["ModalBottomSheet: Format & Carousel Picker"]
    Probe -->|"Auth Required"| AuthSheet["ModalBottomSheet: Login Wall Prompt"]
    Probe -->|"Headless Failed"| FallbackSheet["ModalBottomSheet: Browser / Cobalt Fallback"]

    AuthSheet -->|"Sign In"| WebLogin["Full-Screen Modal: Platform Login WebView"]
    FallbackSheet -->|"Open in Browser"| TabBrowser

    PickerSheet -->|"Batch > 10 w/ Cookie"| BulkWarn["Inline Warning Gate: Account Rate Risk"]
    BulkWarn -->|"Confirm"| Enqueue["Enqueue WorkManager Task(s)"]
    PickerSheet -->|"Grab / Grab Selected"| Enqueue
    Enqueue -->|"From MainShell"| TabQueue
    Enqueue -->|"From ShareOverlay"| FinishOverlay["Toast + Return to Source App"]

    TabVault -->|"Tap Video / Audio"| Player["Full-Screen Modal: OLED Media3 Player"]
    TabVault -->|"Tap Image / Carousel"| Lightbox["Full-Screen Modal: Image Lightbox"]

    TabSettings -->|"Platform Row"| CookieSheet["ModalBottomSheet: Cookie Vault Actions"]
    TabSettings -->|"OTA Update"| OtaSheet["ModalBottomSheet: Engine Update Progress"]
    CookieSheet -->|"WebView Login"| WebLogin
```

### 1.3 Back-Stack & Deep-Link Rules

- **Tab Switching:** Switching tabs preserves per-tab scroll/WebView state (`saveState = true`, `restoreState = true`, `launchSingleTop = true`). Pressing System Back from Tabs 2–5 returns to `Grab`; pressing Back on `Grab` exits the app.
- **Notification Deep Links:** Tapping an active download notification navigates directly to `Queue`; tapping a completed download notification navigates to `Vault` (or opens `Player`/`Lightbox` directly for single items).
- **Share-Sheet Isolation (`ShareReceiverActivity`):** Runs in a separate translucent task/activity (`excludeFromRecents = true`, `#050505` @ `75%` scrim) so dismissing or completing a Share Grab cleanly returns focus to the caller app without pulling Grab'em's full `MainActivity` back stack forward.

---

## 2. End-to-End User Journeys

### 2.1 Flow A — Paste URL / Clipboard Detect

```mermaid
flowchart TD
    A1["User focuses Grab tab or taps Paste"] --> A2{"Clipboard has supported URL?"}
    A2 -->|"Foreground chip"| A3["Show dismissible 'Grab copied link?' pill"]
    A2 -->|"Manual Paste / Type"| A4["Populate URL Grabber Bar"]
    A3 -->|"Tap chip"| A4
    A4 --> A5["Normalize URL & Route Platform"]
    A5 -->|"Invalid syntax"| AErr1["1.5dp #FF453A border + inline hint"]
    A5 -->|"Valid URL"| A6["Start Metadata Probe (Scanning #FF5E13-#FFC000 pulse)"]
    A6 -->|"Offline"| AErr2["Offline Banner + Retry CTA"]
    A6 -->|"Auth Wall"| FlowD["Route to Flow D (Login & Cookie Capture)"]
    A6 -->|"Headless Failure"| FlowE["Route to Flow E (Sniffer / Cobalt Fallback)"]
    A6 -->|"Success"| A7["Open Format & Carousel Picker Sheet"]
    A7 --> A8["Check StatFs free space (>= estSize + 150MB)"]
    A8 -->|"Insufficient"| AErr3["Storage Full Gate + Free Space / SAF CTA"]
    A8 -->|"Sufficient"| A9["Enqueue WorkManager Foreground Job"]
    A9 --> A10["Claw-Grip Download -> Local Mux (DASH/HLS)"]
    A10 --> A11["Atomic Write to MediaStore / SAF + Room Vault Index"]
    A11 --> A12["#FFC000 Success Flash + Vault Grid Refresh"]
```

**Step-by-Step Execution & Edge Cases:**
1. **Clipboard & Paste:** On `Grab` resume, a single foreground check inspects `ClipboardManager` once per clipboard change timestamp; if an `http(s)` URL matches a known platform pattern and was not already dismissed/grabbed, an inline pill appears below the URL Grabber bar. Tapping `Paste` inside the bar fills and auto-submits.
2. **URL Normalization & Platform Router:** Strips tracking parameters (`utm_*`, `igsh`, `si`, `s`, `t`) while preserving signature/media parameters (`v`, `list`, Discord `ex`/`is`/`hm`). Routes to the matching extractor adapter (`YouTube`, `Instagram`, `TikTok`, `X`, `Reddit`, `Threads`, `Bluesky`, `Discord`, `LINE VOOM`, or `Generic`).
3. **Discord CDN Urgency Check:** Before opening the Picker, if the URL is `cdn.discordapp.com` / `media.discordapp.net`, parse the `ex=` hex timestamp. If `now >= ex`, fail fast with `"Discord CDN link expired — re-share from Discord"` instead of probing.
4. **Metadata Probe:** URL Grabber border enters **Scanning** state (`1.5dp` orbital `#FF5E13`→`#FFC000` sweep). User may tap `Cancel` (`✕`) mid-probe to abort the coroutine immediately.
5. **Picker -> Enqueue -> Save:** Selecting format(s) checks `StatFs` available bytes (`required + 150 MB` safety headroom) and Wi-Fi-only policy, then dispatches to `WorkManager` (`Queue`), muxes split DASH/HLS streams locally in app cache, atomically publishes via `MediaStore` (`IS_PENDING = 1` → `0`) or SAF `DocumentFile`, and deletes temp `.part` files.

---

### 2.2 Flow B — Android Share Sheet (URL Intake)

```mermaid
sequenceDiagram
    participant Source as Source App (IG / X / TikTok / Reddit)
    participant Android as Android Chooser (ACTION_SEND)
    participant Overlay as ShareReceiverActivity (#050505 Scrim)
    participant Engine as Extractor + Cookie Vault
    participant Worker as WorkManager Queue

    Source->>Android: Share link (text/plain)
    Android->>Overlay: Launch translucent overlay w/ EXTRA_TEXT
    Overlay->>Overlay: Extract first valid http(s) URL
    Overlay->>Engine: Probe metadata (with domain cookies)
    alt Metadata resolved
        Engine-->>Overlay: MediaMetadata + Formats / Carousel
        Overlay->>Overlay: Render Format & Carousel Picker Sheet
        Note over Overlay: User picks resolution / audio / slides and taps Grab
        Overlay->>Worker: Enqueue background download job(s)
        Worker-->>Overlay: Enqueued confirmation (Task ID)
        Overlay->>Source: Show "Grabbing in background" toast & finish()
    else Auth required or Headless failure
        Engine-->>Overlay: AuthRequired / ExtractionFailed
        Overlay-->>Source: Offer "Open in Grab'em Browser" (launches MainActivity) or Dismiss
    end
```

**Edge Cases:**
- **Dirty Share Text:** Apps like X or TikTok often prepend caption text before the URL inside `EXTRA_TEXT` (e.g., `"Check this out https://vt.tiktok.com/..."`). Regex URL extraction isolates the URL cleanly before routing.
- **Scrim Dismissal:** Tapping outside the bottom sheet or pressing System Back immediately cancels any active probe coroutine and calls `finishAndRemoveTask()`, returning seamlessly to the source app.
- **Offline on Share:** If network is unavailable during Share-sheet probe, offer **"Save URL to Queue (Grab when online)"** so the link is not lost.

---

### 2.3 Flow C — Android Share Sheet (Direct Media from LINE / Discord)

```mermaid
flowchart TD
    C1["Source App (LINE Private Chat / Discord) sends ACTION_SEND or ACTION_SEND_MULTIPLE"] --> C2["ShareReceiverActivity (image/* or video/*)"]
    C2 --> C3["Resolve List<Uri> (EXTRA_STREAM / ClipData)"]
    C3 --> C4["Validate MIME type & readable ContentResolver stream"]
    C4 -->|"SecurityException / Unreadable URI"| CErr1["#FF453A Card: 'Media access expired — Re-share file'"]
    C4 -->|"Valid stream(s)"| C5["Infer source platform (LINE / Discord / Shared) via Referrer"]
    C5 --> C6["Check StatFs free space (>= sum(sizes) + 150MB)"]
    C6 -->|"Storage Full"| CErr2["#FF453A Storage Full Gate + Cancel"]
    C6 -->|"OK"| C7["Stream copy to temp -> Normalize container/EXIF if needed"]
    C7 --> C8["Atomic write to MediaStore (Movies/Grabem or Pictures/Grabem)"]
    C8 --> C9["Index VaultEntry in Room DB (Zero network calls)"]
    C9 -->|"All N saved"| C10["#FFC000 Confirmation: 'Saved N items to Vault' + Open Vault / Done"]
    C9 -->|"Some failed (k of N)"| C11["#FF9F0A Partial Success: 'Saved k of N items' + Details"]
```

**Key Invariants:**
- **Zero Network Assumption:** Private LINE chat media relies purely on Android `ContentResolver` `content://` streams—no LINE scraping or network calls are attempted.
- **Immediate Persistence:** Discord or LINE temporary `FileProvider` URI grants expire once the Activity finishes; streams are copied synchronously/foreground-scoped before `ShareReceiverActivity` finishes.

---

### 2.4 Flow D — Login Wall & Cookie Capture

```mermaid
flowchart TD
    D1["Extractor returns AuthRequired (401/403, Login Redirect, IG Story)"] --> D2["Display Auth Card: 'Sign in to [Platform] required'"]
    D2 -->|"User taps 'Sign In'"| D3["Open Full-Screen Platform Login WebView"]
    D3 --> D4["User logs in (supports 2FA / Captcha natively in WebView)"]
    D4 --> D5["WebView detects authenticated session cookie(s) via CookieManager"]
    D5 -->|"Session verified (e.g. sessionid / auth_token)"| D6["Convert to Netscape cookies.txt & encrypt via Android Keystore"]
    D6 --> D7["Update Platform Cookie Badge -> Active (#32D74B)"]
    D7 --> D8["Close Login Modal & auto-retry original pending URL"]
    D8 -->|"Probe succeeds"| D9["Open Format & Carousel Picker Sheet"]
    D8 -->|"Still forbidden (e.g. unfollowed private account)"| D10["#FF453A Error: 'Account signed in, but lacks access to private post'"]
    D4 -->|"User cancels WebView"| D11["Return to error card; no partial cookies persisted"]
```

**Security Guardrails:**
- WebView uses an isolated session storage flow per sign-in action; extracted cookies are stored **only** in AES-256-GCM encrypted `CookieVault` keyed by platform domain (`instagram.com`, `x.com`, `youtube.com`, `reddit.com`, `threads.net`, `tiktok.com`) and injected **only** on matching host requests.

---

### 2.5 Flow E — Headless Failure -> WebView Traffic Sniffer / Cobalt Fallback

```mermaid
flowchart TD
    E1["Primary local extractor fails (DOM drift / JS challenge / Unknown page)"] --> E2["Show Recovery Sheet: 'Headless extraction failed'"]
    E2 --> E3{"Recovery Path Chosen"}
    E3 -->|"Primary: Open in Grab'em Browser"| E4["Launch Browser Tab w/ URL & domain cookies"]
    E4 --> E5["Chromium WebView renders page + executes JS"]
    E5 --> E6["shouldInterceptRequest sniffs .m3u8 / .mpd / .mp4 / .mp3 / .jpg / .webp"]
    E6 --> E7{"DRM PSSH / EXT-X-KEY DRM?"}
    E7 -->|"Yes"| EDRM["Block item + Show DRM Unsupported Badge"]
    E7 -->|"No (Clean media > 50KB)"| E8["Deduplicate & add to Sniffed Media List"]
    E8 --> E9["Show/Update Floating #FF5E13 Pill: 'Grab Detected Media (N)'"]
    E9 -->|"User taps pill"| E10["Open Format Picker populated w/ sniffed streams"]
    E10 --> E11["Enqueue to Queue"]
    E3 -->|"Secondary (Only if user enabled custom Cobalt URL)"| E12["POST URL only (ZERO cookies) to self-hosted Cobalt API"]
    E12 -->|"Cobalt returns stream(s)"| E10
    E12 -->|"Cobalt fails"| E13["Offer 'Open in Grab'em Browser'"]
```

**Sniffer Filtering Rules:**
- Ignores `< 50 KB` tracker pixels, favicon/UI sprite assets, and pre-roll ad domains.
- Captures `Referer` and `User-Agent` headers alongside the sniffed media URL so the subsequent `WorkManager` download passes CDN hotlink checks.

---

### 2.6 Flow F — Batch Carousel Download

```mermaid
flowchart TD
    F1["Picker Sheet detects multi-item post (IG Carousel, TikTok Photo-Mode, Reddit Gallery, X Photos)"] --> F2["Render 3-col / Horizontal Selectable Thumbnail Grid"]
    F2 --> F3["User toggles items or taps 'Download All (N)'"]
    F3 --> F4{"N > 10 AND Cookie Vault active for platform?"}
    F4 -->|"Yes"| F5["Show #FF9F0A Logged-In Bulk Warning Banner"]
    F5 -->|"Cancel / Trim"| F2
    F5 -->|"Continue Batch"| F6["Create 1 Parent BatchTask + N Child DownloadTasks in Room"]
    F4 -->|"No"| F6
    F6 --> F7["Queue renders grouped Batch Card (Aggregate Claw-Grip Bar)"]
    F7 --> F8["Per-Host Paced Scheduler (800ms-2000ms jitter, <= 2 concurrent)"]
    F8 --> F9["Each child saves atomically to MediaStore + Vault on finish"]
    F9 --> F10{"All N children finished?"}
    F10 -->|"N of N Succeeded"| F11["Parent -> Completed (#FFC000) + Summary Notification"]
    F10 -->|"k of N Failed (e.g. 4 of 5 ok)"| F12["Parent -> Partial Failure (#FF9F0A) + 'Retry 1 Failed' CTA"]
```

**TikTok Photo-Mode Rule:**
- When a TikTok Photo-Mode slideshow is resolved, the picker lists the `N` watermark-free slide images **plus** a dedicated selectable audio chip (`"Slideshow Audio (.mp3)"`, selected by default) inside the same parent batch group.

---

### 2.7 Flow G — OTA Engine Update

```mermaid
flowchart TD
    G1["App Startup (Wi-Fi + >=24h interval) OR Manual 'Check for Updates' in Settings"] --> G2["Fetch signed OTA manifest JSON"]
    G2 -->|"Offline"| GErr1["Silent skip (startup) / 'Offline — cannot check' (manual)"]
    G2 -->|"Up to date"| G3["Show 'Engine up to date (vX.Y.Z)'"]
    G2 -->|"Newer .whl available"| G4["Download extractor .whl to filesDir/ota/staging/"]
    G4 --> G5["Verify SHA-256 checksum against manifest"]
    G5 -->|"Checksum mismatch"| GErr2["Delete staging .whl; keep active engine; #FF453A alert"]
    G5 -->|"Checksum valid"| G6["Promote staging -> filesDir/ota/active/"]
    G6 --> G7["Run Python/Extractor import & version smoke test"]
    G7 -->|"Smoke test passes"| G8["Hot-reload extractor path for subsequent probes + #FFC000 badge"]
    G7 -->|"Smoke test fails"| G9["Rollback to bundled APK baseline .whl + #FF9F0A warning"]
```

---

## 3. Comprehensive Screen & Bottom Sheet State Matrix

Every screen and modal bottom sheet adheres strictly to the True OLED palette (`#050505` canvas, `#121212` Stealth Gray cards, `1dp` `#262626` borders) and exposes explicit icon + text indicators across all 7 required states.

| Screen / Sheet | `Empty` | `Loading / Probing` | `Success` | `Partial Failure` | `Auth Required` | `Offline` | `Storage Full` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Tab 1: `Grab` (Home)** | Monochrome Claw crest (`96dp`) + `"Paste a link or share from any app"` + `Paste` CTA. | URL Grabber `1.5dp` orbital `#FF5E13`→`#FFC000` border sweep + `"Inspecting stream metadata..."` + `Cancel` button. | Format Picker opens; recent grabs strip updates cleanly. | N/A at URL bar (multi-item results route to Queue/Picker partial states). | Inline `#FF9F0A` banner below bar: `"Login required for this post"` + **`Sign In`** CTA (Flow D). | Top non-blocking `#FF9F0A` pill: `"Offline — URLs can be queued for later"` + disabled live probe. | `#FF453A` alert dialog/card on enqueue attempt: `"Need X MB free"` + **`Open Storage Settings`**. |
| **Tab 2: `Browser` (WebView + Sniffer)** | Quick-launch platform tiles (IG, X, TikTok, Reddit, Threads, Bluesky, YouTube, LINE) on `#121212` cards. | Thin `2dp` `#FF5E13` top progress bar under address bar while page loads. | Page rendered; floating `#FF5E13` **`"Grab Detected Media (N)"`** pill appears when streams sniffed. | Sniffed sheet marks DRM/broken segments disabled while clean `.mp4`/`.jpg` streams remain selectable. | Native in-page login form; Cookie Vault prompts `"Save session to Cookie Vault?"` once auth cookies appear. | Custom OLED offline page (`#050505` + `"No connection"` + **`Reload`** `48dp` button). | Browser browsing unaffected; tapping `Grab` triggers Storage Full gate before enqueueing. |
| **Tab 3: `Queue` (Active & Batch)** | `"No active grabs"` + isolated Claw outline + **`Go to Grabber`** CTA. | Indeterminate `#FF5E13`→`#FFC000` pulse during `Extracting` / `Muxing`. | `Claw-Grip` at `100%` `#FFC000` + `450ms` amber border flash + **`Play`** / **`View`** action. | **Batch Card (`#FF9F0A`):** `"4 of 5 items saved • 1 failed"` + expandable failed child + **`Retry Failed`** button. | Failed card (`#FF453A`): `"Session expired (403)"` + **`Refresh Cookie & Retry`** CTA. | Active cards switch to `"Paused — Waiting for network"` (`#FF9F0A` icon); auto-resumes online. | Task halts pre-write (`#FF453A`): `"Storage full — Free X MB"` + **`Retry`** / **`Change Folder`**. |
| **Tab 4: `Vault` (Local Gallery)** | Shield/play outline (`88dp`) + `"Grabbed media appears here"` + **`Go to Grabber`** CTA. | Shimmering `#1A1A1A` grid skeletons (`12dp` radius, `1dp` `#262626` stroke) on initial index scan. | 2-col/3-col Coil thumbnail grid + working search, platform filter pills, multi-select Share/Delete. | Missing/externally deleted `MediaStore` file shows broken-file tile badge (`"File moved/deleted"`) with **`Remove Entry`** cleanup action. | N/A (Vault is 100% offline/local). | Full offline playback & browsing works identically (`100%` local). | Read/playback/delete remain available; shows non-blocking top banner if device free space `< 200 MB` with **`Clean Up Old Grabs`** shortcut. |
| **Tab 5: `Settings & Cookie Vault`** | Fresh install shows all platforms in `"Public only"` (`#6C6C6C` icon) + default quality `1080p`. | Spinner (`18dp` `#FF5E13`) inside OTA row (`"Checking manifest..."`) or Cookie row (`"Verifying session..."`). | Green/Amber Cookie badges (`Active • 14d`), OTA status (`"Engine vX.Y.Z • Up to date"`), saved SAF path. | OTA `.whl` smoke test fails -> automatic rollback to bundled engine + `#FF9F0A` `"Update rolled back safely"` notice. | Expired platform row shows `#FF453A` `"Expired • Sign in"` badge + primary **`Sign In`** pill. | OTA `Check for Updates` shows inline `#FF9F0A` `"Offline — check when connected"`; local settings stay editable. | Shows current Vault disk usage (`"Using 4.2 GB"`) + **`Change Download Folder (SD/SAF)`** & **`Clear Temp Cache`** actions. |
| **Sheet: `Format & Carousel Picker`** | Never empty (only opens with `>= 1` resolved item or `ShareReceiver` loading state). | Skeleton media header (`96×54` `#1A1A1A`) + pulsing format chips during `ShareReceiverActivity` probe. | Carousel grid + `Video/Audio/Images` pills + quality chips + sticky `#FF5E13` **`Grab Selected`** CTA. | Partial metadata (e.g., 1 carousel slide unavailable/deleted) renders valid slides selectable + inline `#FF9F0A` `"1 slide unavailable"` note. | Transitions inline to Auth Prompt view (`"Sign in to unlock formats"`) without losing URL context. | Offers **`Save to Offline Queue`** button instead of live grab. | Sticky CTA disables & switches to `#FF453A` **`Free X MB to Grab`** + **`Open Storage`** button. |
| **Overlay: `ShareReceiverActivity`** | Immediately enters `Loading/Probing` (URL) or `Copying` (binary media) on launch—never blank. | Centered compact `#121212` sheet with `#FF5E13` orbital progress & source URL preview. | Brief `#FFC000` `"Saved to Vault"` / `"Grabbing in background"` confirmation -> clean `finish()`. | Direct `ACTION_SEND_MULTIPLE` where `k of N` URIs failed shows `"Saved k of N files"` + **`View Vault`** / **`Close`**. | Shows compact **`Sign In in Grab'em`** button (hands off to `MainActivity` Flow D). | URL share offers **`Queue for Later`**; direct media share (`LINE`/`Discord` file) **succeeds 100% offline**. | Shows `#FF453A` `"Not enough storage (Need X MB)"` + **`Dismiss`**. |

---

## 4. State Transition Invariants (Engineering Hand-Off to TRD)

1. **No Phantom Gallery Entries:** A `VaultEntry` row in Room is written **only after** the target file passes byte-size verification and `MediaStore` / SAF atomic publish (`IS_PENDING = 0`).
2. **Idempotent Queue Deduplication:** Re-submitting an identical normalized URL + format ID while already `Queued`/`Downloading` focuses the existing Queue card instead of spawning duplicate downloads.
3. **Graceful Cancellation Cleanup:** Canceling any active or partial task immediately halts the worker, deletes `.part` and temporary muxing files in `cacheDir`, and leaves `MediaStore` untouched.
4. **Readiness for Step 4 (TRD):** All 5 navigation destinations, 7 end-to-end user journeys, and 7 UI state dimensions are locked and traceable directly to modules (`:core:extractor`, `:core:data`, `:feature:grab`, `:feature:browser`, `:feature:queue`, `:feature:vault`, `:feature:platforms`) for the Technical Requirements Document.
