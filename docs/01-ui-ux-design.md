# Grab'em — UI/UX Design System & Brand Specification

> **Document ID:** `01-ui-ux-design`  
> **Status:** Approved Design Contract (Pre-PRD / Pre-Implementation Gate)  
> **Target Platform:** Android (Jetpack Compose / Material 3, Edge-to-Edge, API 26+)  
> **Aesthetic Mandate:** **Real / True OLED Dark Mode** — industrial, high-contrast, tactile precision built for zero-glare night use and power-saving pitch-black OLED panels.

---

## 1. Brand Asset Inventory & Audit

All brand assets reside in [`grabemdesign/`](file:///Users/thebass/Projects/grabem/grabemdesign) at the workspace root. Every file was inspected directly for resolution, alpha channel, vector path topology, and exact color values.

| File | Format & Dimensions | File Size | Visual & Technical Anatomy | Implementation Role & Preparation Notes |
| :--- | :--- | :--- | :--- | :--- |
| [`icon.png`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.png) | PNG (8-bit RGBA, transparent outer margin) `2400 × 1792 px` | 2,396,132 B | Full-color launcher badge: rounded-square dark obsidian plate with fiery `#FF5E13`→`#FFC000` rim highlights enclosing **"The Claw"** emblem (amber-orange claw gripping a vertical downward arrow + faceted play triangle over a brushed gunmetal shield/chevron frame). | **Canonical reference** for Play Store `512×512` icon, Adaptive Icon foreground/background layering, and splash-badge proportions. |
| [`icon.svg`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.svg) | SVG (`viewBox="0 0 2400 1792"`, 711 `<path>` nodes, Adobe C2PA XMP) | 553,534 B | Auto-traced vector export of `icon.png`. Dominant traced fills include `#EA551A`, `#D6471A`, `#F3891F`, `#F67B1C`, `#F9B114`, `#FBAB23`, `#737273`, `#482818`. **Technical caveat:** Path #1 (`fill="#000000"`) is a full-canvas outer cutout mask around the squircle. | Do **not** import raw into Android `VectorDrawable` (711 paths + `#000000` outer mask will clip/overload `vd-tool`). Strip the outer `#000000` path and separate **The Claw** foreground from the squircle frame, or export density-bucket WebP/PNG layers (`xxhdpi`/`xxxhdpi`) for Adaptive Icons. |
| [`wordmark.png`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.png) | PNG (8-bit RGBA, transparent background) `919 × 806 px` | 410,813 B | Stacked primary brand lockup: **Top:** isolated **"The Claw"** emblem *without* the outer squircle card. **Bottom:** geometric squared-tech **`Grab'em`** wordmark — `"Grab"` in crisp white (`#FBFBFB`/`#FFFFFF`), a custom **curved downward-arrow claw apostrophe** (`'`), and `"em"` in fiery amber-to-orange vertical gradient (`#FCB523` → `#DD440C`). | **Canonical source** for Splash Screen vertical lockup, About/Onboarding header, and Empty-State watermark. Cropping the lower text region yields the horizontal-safe wordmark. |
| [`wordmark.svg`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.svg) | SVG (`viewBox="0 0 919 806"`, 610 `<path>` nodes, Adobe C2PA XMP) | 397,578 B | Auto-traced vector export of `wordmark.png`. Dominant traced fills include `#FBFBFB`, `#EFA14A`, `#FCB523`, `#F67F1F`, `#DD440C`, `#E67230`. **Technical caveat:** Path #1 (`fill="#000000"`) is a full-canvas black rectangle masking the white `"Grab"` glyphs. | Strip Path #1 (`#000000` background) before SVG optimization (`svgo`), or derive clean simplified `VectorDrawable` paths for the inline `"Grab'em"` top-bar lockup and monochrome claw apostrophe. |

> [!IMPORTANT]
> **No `.DS_Store` packaging:** [`grabemdesign/.DS_Store`](file:///Users/thebass/Projects/grabem/grabemdesign/.DS_Store) is macOS Finder metadata and must never be copied into `app/src/main/res/`.

---

## 2. Design Principles & Aesthetic Direction

1. **True OLED Pitch-Black Discipline:** Primary screen backgrounds are strictly flat **`#050505` (Onyx Dark)**. Zero ambient background gradients, zero frosted-glass blurs (`glassmorphism` banned on primary canvas), and zero diffuse drop shadows. Every elevated container separates from the void via **`#121212` (Stealth Gray)** fill and a crisp **`1dp` graphite outline (`#262626`)**.
2. **One-Handed Speed & Utility First:** Grab'em is a daily-use media utility, not a marketing brochure. The primary URL Grabber bar, Clipboard Paste chip, and Active Queue sit immediately reachable on the first screen (`Grab` tab) with `≥ 48dp` touch targets.
3. **Kinetic Brand Cohesion ("The Claw"):** The downward grip motion in [`icon.png`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.png) and the curved-arrow apostrophe in [`wordmark.png`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.png) anchor the interaction language—progress bars, scraping borders, and completion confirmations all express **seize → pull down → lock in**.
4. **Accessible Clarity Over Color-Alone:** Statuses (cookie health, download errors, format availability) always pair color tokens with explicit semantic icons and short descriptive labels (WCAG 2.2 AA compliant).

---

## 3. Real / True OLED Color System

### 3.1 Core Palette Tokens

All contrast ratios below are mathematically verified against WCAG 2.2 relative luminance.

| Token Name | Hex | RGB | Role & Strict Usage Rules | Verified Contrast |
| :--- | :--- | :--- | :--- | :--- |
| `bgCanvas` (**Onyx Dark**) | `#050505` | `5, 5, 5` | Primary screen canvas, Scaffold background, video player letterbox, modal scrim base. **Flat only — zero gradients.** | Base canvas |
| `surfaceElevated` (**Stealth Gray**) | `#121212` | `18, 18, 18` | Cards, URL Grabber bar, Bottom Sheets, Bottom Nav bar, Cookie badges, Queue items. | `1.07:1` vs `#050505` (separated by `1dp` border) |
| `surfaceElevatedAlt` (**Carbon Lift**) | `#1A1A1A` | `26, 26, 26` | Pressed card state, thumbnail loading placeholder, segmented control track, chip fill. | `1.14:1` vs `#050505` |
| `borderGraphite` (**Graphite Outline**) | `#262626` | `38, 38, 38` | Crisp `1dp` outline on all `#121212` surfaces, dividers, progress track background. | `1.35:1` vs `#050505` (structural hairline) |
| `borderFocus` (**Steel Rim**) | `#3D3D3D` | `61, 61, 61` | Subtle highlight edge for hovered/selected neutral chips and keyboard focus rings. | `2.05:1` vs `#121212` |
| `primaryAction` (**Impact Orange**) | `#FF5E13` | `255, 94, 19` | Primary CTAs (`Grab`, `Grab Selected`), active URL input stroke, progress bar start, active nav indicator. | **`6.66:1`** on `#050505` / **`6.12:1`** on `#121212` |
| `primaryPressed` (**Deep Ember**) | `#D6471A` | `214, 71, 26` | Pressed state of primary buttons; dark-ember gradient tail matching `icon.svg`. | `4.81:1` on `#050505` |
| `onPrimaryAction` | `#050505` | `5, 5, 5` | **Mandatory ink on `#FF5E13` buttons.** Never use `#FFFFFF` text on `#FF5E13` (`3.06:1` fails AA normal text). | **`6.66:1`** on `#FF5E13` (WCAG AA Pass) |
| `highlightAmber` (**Electric Amber**) | `#FFC000` | `255, 192, 0` | Completion state, 100% progress glow, active/valid Cookie badge, progress bar tip, star/verified accent. | **`12.42:1`** on `#050505` / **`11.41:1`** on `#121212` |
| `onHighlightAmber` | `#050505` | `5, 5, 5` | Text/icons inside Electric Amber badges or completion pills. | **`12.42:1`** on `#FFC000` |
| `textPrimary` (**Pure White**) | `#FFFFFF` | `255, 255, 255` | Headlines, card titles, primary labels, `"Grab"` in wordmark. | **`20.38:1`** on `#050505` / **`18.73:1`** on `#121212` |
| `textSecondary` (**Silver Ash**) | `#B0B0B0` | `176, 176, 176` | Readable body copy, queue telemetry (MB/s, ETA), sheet subtitles, platform names. | **`9.40:1`** on `#050505` / **`8.64:1`** on `#121212` |
| `textTertiary` (**Muted Slate**) | `#8E8E93` | `142, 142, 147` | Small `12sp` timestamps, secondary helper captions that must still pass 4.5:1 AA. | **`6.25:1`** on `#050505` / **`5.75:1`** on `#121212` |
| `inactiveSecondary` (**Muted Steel**) | `#6C6C6C` | `108, 108, 108` | **Strictly** for inactive nav icons, disabled controls, placeholder icons, and `≥ 18sp`/large decorative labels. *(3.57:1 on `#121212` passes 3:1 UI component AA, not 4.5:1 small text).* | **`3.88:1`** on `#050505` / **`3.57:1`** on `#121212` |

### 3.2 Semantic & Accessible Status Tokens

| Status | Token Name | Hex | Background Tint (12% Alpha) | Contrast on `#121212` | Paired Non-Color Cue |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Error / Expired** | `statusError` | `#FF453A` | `rgba(255, 69, 58, 0.12)` | **`5.50:1`** (AA Pass) | Exclamation triangle/circle icon + explicit recovery text (`"Cookies expired — Tap to refresh"`). |
| **Warning / Expiring** | `statusWarning` | `#FF9F0A` | `rgba(255, 159, 10, 0.12)` | **`9.11:1`** (AAA Pass) | Clock-alert icon + `"Expires in 2d"` / `"Rate-limited — Retrying"`. |
| **Success / Verified** | `statusSuccess` | `#32D74B` | `rgba(50, 215, 75, 0.12)` | **`9.77:1`** (AAA Pass) | Checkmark shield icon for `"Cookies Active"`; `#FFC000` Electric Amber for `"Grabbed"` download completion. |
| **Info / Extracting** | `statusInfo` | `#409CFF` | `rgba(64, 156, 255, 0.12)` | **`6.48:1`** (AA Pass) | Link/radar icon for metadata inspection or `"Audio-only stream"`. |

### 3.3 Material 3 `darkColorScheme` & Custom `GrabemColors` Mapping

Because Material 3's default `surfaceContainer*` tonal elevation system tints surfaces lighter gray/purple when `tonalElevation > 0dp`, **Grab'em explicitly locks `tonalElevation = 0.dp`** on cards, sheets, and navigation bars and applies `GrabemColors` via `CompositionLocalProvider`:

```kotlin
// Design Contract Reference (Compose design-system module)
val GrabemDarkColorScheme = darkColorScheme(
    primary            = Color(0xFFFF5E13), // Impact Orange
    onPrimary          = Color(0xFF050505), // Onyx Dark (6.66:1)
    primaryContainer   = Color(0xFF2A1409), // Deep Ember container
    onPrimaryContainer = Color(0xFFFFC000), // Electric Amber
    secondary          = Color(0xFFFFC000), // Electric Amber
    onSecondary        = Color(0xFF050505), // Onyx Dark (12.42:1)
    background         = Color(0xFF050505), // Onyx Dark (flat pitch-black)
    onBackground       = Color(0xFFFFFFFF),
    surface            = Color(0xFF121212), // Stealth Gray
    onSurface          = Color(0xFFFFFFFF),
    surfaceVariant     = Color(0xFF1A1A1A), // Carbon Lift
    onSurfaceVariant   = Color(0xFFB0B0B0), // Silver Ash (8.64:1)
    outline            = Color(0xFF262626), // Crisp 1dp Graphite
    outlineVariant     = Color(0xFF3D3D3D),
    error              = Color(0xFFFF453A),
    onError            = Color(0xFF050505),
)
```

---

## 4. Brand Identity, Iconography & Asset Mapping

### 4.1 Adaptive Android Launcher Icon Rules (`icon.png` / `icon.svg`)

Android 8.0+ (API 26) Adaptive Icons use a **`108dp × 108dp`** canvas where OEM masks (circle, squircle, rounded square, teardrop) may crop outside the central **`66dp × 66dp` safe zone** (radius `33dp`, or ~`61%` of canvas width).

- **Foreground Layer (`ic_launcher_foreground`):**
  - Source visual: **"The Claw"** emblem + brushed gunmetal shield/chevron frame extracted from [`icon.png`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.png) (or clean-traced vector without the outer squircle border or `#000000` mask from [`icon.svg`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.svg)).
  - Scale **"The Claw"** mark so its bounding box occupies **`60dp × 60dp`** centered inside the `108dp × 108dp` foreground viewport (`24dp` margin on all sides). This guarantees the top claw knuckles, left thumb hook, right play triangle, and bottom arrow tip stay 100% inside the `66dp` safe circle across every OEM launcher mask.
- **Background Layer (`ic_launcher_background`):**
  - Solid/subtle radial obsidian matte (`#050505` edge to `#16171A` center glow) matching the interior squircle plate of [`icon.png`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.png). **Do not bake the outer orange squircle border** into the Adaptive Icon background—OEM launchers apply their own corner masks and a baked border would clip asymmetrically on circular Pixel icons.
  - Legacy pre-API 26 & Play Store `512×512` icon: export directly from [`icon.png`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.png) (trimmed tightly to the squircle rim with transparent corners).
- **Monochrome Layer (`ic_launcher_monochrome`, Android 13+ Themed Icons):**
  - Single-channel vector silhouette of **"The Claw"** gripping the downward arrow + play triangle (`100%` opaque foreground alpha, transparent voids) fitted within the `66dp` safe zone.

### 4.2 Wordmark Rules & Placement (`wordmark.png` / `wordmark.svg`)

The [`wordmark.png`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.png) lockup defines two distinct brand components:

1. **Primary Stacked Lockup (Full `wordmark.png`):**
   - **"The Claw"** crest stacked centered above **`Grab'em`** (`919 × 806` aspect ratio ~`1.14:1`).
   - **Where used:** Splash fallback, Onboarding hero, About screen, Empty-State brand anchor.
   - **Minimum width:** `140dp` (ensures the curved-arrow apostrophe remains crisp).
2. **Inline Top-Bar Wordmark (`Grab'em` text mark only):**
   - Extracted from the bottom band of [`wordmark.png`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.png):
     - **`Grab`**: `#FFFFFF`, geometric squared-sans letterforms with wide counters.
     - **`'` (Claw Apostrophe)**: Curved downward-pointing arrow (`#F99C1B` → `#FF5E13` → `#DD440C`), positioned cleanly above the `b`/`e` shoulder.
     - **`em`**: Fiery vertical gradient (`#FFC000` top → `#FF5E13` mid → `#DD440C` bottom).
   - **Where used:** Top App Bar (`24dp`–`28dp` height) paired optionally with a `28dp` **"The Claw"** crest on the left (`10dp` gap).
   - **Clear space & Prohibitions:** Minimum `16dp` outer horizontal padding; never place the white `"Grab"` glyphs over any background lighter than `#1A1A1A`; never stretch, add drop shadows, or substitute a standard straight apostrophe `'` for the claw-arrow apostrophe.

### 4.3 Splash Screen & Empty-State Asset Mapping

| Surface | Source Asset | Treatment & Spec |
| :--- | :--- | :--- |
| **Android 12+ System Splash (`Theme.Grabem.Splash`)** | [`icon.png`](file:///Users/thebass/Projects/grabem/grabemdesign/icon.png) (foreground emblem) + [`wordmark.png`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.png) (branding image) | `windowSplashScreenBackground = #050505` (Onyx Dark). Centered `windowSplashScreenAnimatedIcon` renders **"The Claw"** crest inside the `160dp` Android 12+ icon circle; optional `windowSplashScreenBrandingImage` renders the **`Grab'em`** wordmark cropped from the lower band of `wordmark.png` (`200dp × 60dp`). |
| **Empty Queue State ("Ready to Grab")** | Isolated **"The Claw"** emblem from [`wordmark.png`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.png) | Rendered at `96dp` in low-luminance monochrome/duotone (`#262626` silhouette with `#FF5E13` downward arrow highlight at `60%` opacity) inside a `#050505` canvas above concise copy: *"Paste a link or share from any app to start grabbing."* + quick-paste pill CTA. |
| **Empty Vault State ("Nothing Saved Yet")** | Monochrome shield/play outline from [`wordmark.png`](file:///Users/thebass/Projects/grabem/grabemdesign/wordmark.png) | `88dp` `#262626` outline with `#6C6C6C` icon accent, paired with *"Grabbed videos, audio, and carousels appear here for offline playback."* + `Go to Grabber` secondary outlined button. |

### 4.4 UI Iconography Grid

- **Icon Style:** Rounded-geometric technical line icons (`24dp` viewBox, `1.75dp` stroke weight, rounded caps/joins) for standard actions; solid filled variants only for active bottom-bar selection and status badges.
- **Hit Target Rule:** Every icon button wraps a `24dp` glyph inside a **`48dp × 48dp`** minimum clickable container.

---

## 5. Typography, Spacing & Shape System

### 5.1 Geometric Sans-Serif Type Scale

**Font Families:**
- **Display & UI Headings:** `Space Grotesk` (or `Outfit` / `Plus Jakarta Sans` bundled in `res/font/`) — geometric proportions echo the wide, square-rounded `Grab'em` wordmark.
- **UI Body & Controls:** `Inter` (Regular `400`, Medium `500`, SemiBold `600`) — crisp legibility at `12sp`–`16sp` on high-DPI OLED panels without halation.
- **Technical Telemetry & URLs:** `JetBrains Mono` with `fontFeatureSettings = "tnum"` (tabular numerals) for download speeds, byte counters, ETA, resolution tags, and format IDs so numbers never jitter horizontally during live updates.

| Role | Font Family & Weight | Size / Line Height | Tracking | Usage |
| :--- | :--- | :--- | :--- | :--- |
| `headlineLarge` | `Space Grotesk` Bold (`700`) | `26sp` / `32sp` | `-0.4sp` | Sheet headers, onboarding titles |
| `headlineSmall` | `Space Grotesk` SemiBold (`600`) | `20sp` / `26sp` | `-0.2sp` | Section headers (`Active Queue`, `Vault`) |
| `titleMedium` | `Inter` SemiBold (`600`) | `16sp` / `22sp` | `0sp` | Queue card media title (max 2 lines), bottom sheet section labels |
| `titleSmall` | `Inter` SemiBold (`600`) | `14sp` / `20sp` | `0.1sp` | Cookie platform row title, selected format pill |
| `bodyMedium` | `Inter` Regular (`400`) | `14sp` / `20sp` | `0.15sp` | Descriptions, error recovery explanations, URL input text |
| `bodySmall` | `Inter` Regular (`400`) | `12sp` / `16sp` | `0.2sp` | Secondary metadata (`#B0B0B0` / `#8E8E93`), never `#6C6C6C` for essential text |
| `labelLarge` | `Inter` SemiBold (`600`) | `14sp` / `18sp` | `0.1sp` | Primary CTA buttons (`Grab`, `Grab Selected`), filter chips |
| `labelSmall` (`mono`) | `JetBrains Mono` Medium (`500`) | `11sp` / `14sp` (`tnum`) | `0.3sp` | `1080p • MP4`, `8.4 MB/s`, `00:14`, badge counters |

> [!NOTE]
> **OLED Halation Guard:** Avoid ultra-thin weights (`< 400`) and avoid setting long paragraphs in pure `#FFFFFF` on `#050505`—use `#FFFFFF` for headings/titles and `#B0B0B0` for multi-line body text to prevent white-on-black halation fatigue.

### 5.2 Spacing, Touch Targets & Elevation Borders

- **Base Grid:** `4dp` micro-unit, `8dp` rhythm (`4dp`, `8dp`, `12dp`, `16dp`, `20dp`, `24dp`, `32dp`).
- **Screen Gutters:** `16dp` horizontal outer margin on phones (`< 600dp`), `24dp` on tablets/foldables.
- **Touch Target Minimums:** **`48dp × 48dp`** hard minimum on every interactive button, chip, checkbox, and card action icon, with **`≥ 8dp`** separation between adjacent clickable targets (exceeds WCAG 2.2 SC 2.5.8 24px and Material 3 48dp standards).
- **Corner Radii Scale:**
  - `xs` (`8dp`): Quality chips, platform cookie micro-badges, vault format tags.
  - `sm` (`12dp`): Media thumbnails, carousel grid tiles, inner input wells.
  - `md` (`16dp`): URL Grabber bar, Active Queue cards, Settings/Cookie cards.
  - `lg` (`24dp`): Top corners of Modal Bottom Sheets (`Grabbing Format & Carousel Picker`).
  - `full` (`999dp` / `CircleShape`): Primary pill CTAs, filter pills, drag handle.
- **Elevation Borders (Zero-Shadow Rule):**
  - Level 0 (Canvas): `#050505`, `0dp` shadow, no border.
  - Level 1 (Cards & Inputs): `#121212`, `0dp` shadow, **`1dp` solid `#262626` border**.
  - Level 2 (Active/Focused Input or Modal Sheet): `#121212`, `0dp` shadow, **`1.5dp` `#FF5E13` border** (focused input) or **`1dp` `#262626` top hairline** (bottom sheet over `#050505` @ `75%` scrim).

---

## 6. Navigation Architecture & Screen Map

Grab'em uses a clean **3-Destination Bottom Navigation Bar** (`72dp` height + system `navigationBarsPadding()`, `#121212` surface, `1dp` top `#262626` border) with zero nested hamburger drawers:

1. **`Grab` (Home & Active Queue):** Top bar (`Grab'em` wordmark + Cookie quick-status pill), pinned **URL Grabber Input Bar**, quick Clipboard banner (when a supported URL is detected), and live **Active & Completed Queue** (`LazyColumn`).
2. **`Vault` (Offline Media Library):** Media type filter pills (`All`, `Videos`, `Audio`, `Images`), search/sort bar, responsive thumbnail grid (`2` columns phone / `3–4` columns tablet), multi-select batch export/delete bar, and direct tap-to-play **OLED Media Player**.
3. **`Platforms` (Cookies & Engine Settings):** **Platform Cookie Status Badges** (YouTube, Instagram, TikTok, X, Reddit, etc.), WebView session sign-in/refresh, default download path/SAF folder, concurrent download limit, and Wi-Fi-only toggle.

**Android Share-Sheet Deep Entry:** Sharing a URL from YouTube, Instagram, TikTok, or Chrome (`ACTION_SEND`) launches a translucent `#050505` (`75%` scrim) Activity hosting the **Grabbing Format & Carousel Picker Bottom Sheet** directly over the caller app, allowing one-tap background enqueueing without losing the user's place.

---

## 7. Component Library Specifications

### 7.1 URL Grabber Input Bar

```text
+-------------------------------------------------------------------+
|  [Link]  https://instagram.com/p/Cx9...      [Paste]   [ (v) ]   |
+-------------------------------------------------------------------+
  ^ #121212 fill | 16dp radius | 1dp #262626 (Idle) / 1.5dp #FF5E13 (Active)
```

- **Container:** `fillMaxWidth()`, min height `56dp`, `16dp` corner radius, `#121212` Stealth Gray fill.
- **Border States:**
  - *Idle / Empty:* `1dp` `#262626`.
  - *Focused / Valid URL:* `1.5dp` `#FF5E13` (Impact Orange).
  - *Scraping / Extracting:* `1.5dp` animated sweep gradient (`#FF5E13` → `#FFC000` → `#FF5E13`) — see Section 8.
  - *Invalid / Unsupported URL:* `1.5dp` `#FF453A` + inline helper caption below bar (`"Enter a valid http(s) media URL"` with error icon).
- **Controls (all `≥ 48dp` touch targets):**
  - Leading `20dp` link icon (`#6C6C6C` idle, `#FF5E13` when populated).
  - Input field (`BasicTextField`, `singleLine = true`, horizontal scroll, placeholder `"Paste media URL to grab..."` in `#8E8E93`).
  - Trailing **`Paste` / `Clear`** slot: Shows `Paste` tonal pill (`#1A1A1A`, `1dp` `#262626`, `#FFFFFF` label) when empty; swaps to `48dp` `Clear (✕)` icon button when text is present.
  - Primary **`Grab`** circular/pill action button (`48dp` height, `#FF5E13` background, `#050505` downward claw-arrow icon + optional `"Grab"` label when width allows; disabled at `38%` alpha with `#6C6C6C` icon when empty).
- **Accessibility:** `semantics { contentDescription = "Media URL input"; liveRegion = Polite }` on extraction status text.

### 7.2 Grabbing Format & Carousel Picker Bottom Sheet

```text
          ============== (36dp x 4dp #6C6C6C handle)
+-------------------------------------------------------------------+
| [ 96x54 ]  Title of Video or Post (max 2 lines)                   |
| [ Thumb ]  Instagram • @creator • 01:42                           |
+-------------------------------------------------------------------+
| Carousel Items (4)                         [Select All]  [3/4]    |
| [x Tile 1 ]  [x Tile 2 ]  [ ] Tile 3   [x Tile 4 ]  (horiz/grid)  |
+-------------------------------------------------------------------+
| Format Mode:   ( Video )   [ Audio ]   [ Images ]                 |
| Quality:       [4K 2160p ~142MB]  [*1080p ~48MB*]  [720p ~22MB]   |
| Options:       [x Subtitles]   [ ] Strip Metadata                 |
+-------------------------------------------------------------------+
| [            Grab Selected (3)  •  ~94.5 MB                 (v) ] |
+-------------------------------------------------------------------+
```

- **Shell:** Material 3 `ModalBottomSheet` with `24dp` top corner radius, `#121212` fill, `1dp` `#262626` top outline, `#050505` (`0.75f` alpha) scrim, `tonalElevation = 0.dp`.
- **Media Preview Header:** `96dp × 54dp` (`16:9`) or `64dp × 64dp` (`1:1`) Coil `AsyncImage` (`12dp` radius, `#1A1A1A` skeleton, `1dp` `#262626` stroke) + title (`titleMedium`, `#FFFFFF`) + platform pill & author/duration (`bodySmall`, `#B0B0B0`).
- **Carousel & Multi-Item Picker (Conditional on multi-media posts / playlists):**
  - Displays a horizontal strip or 3-column grid of `96dp × 96dp` Coil thumbnails (`12dp` radius).
  - Each tile carries a **`48dp × 48dp` hit-zone** top-right checkbox (`#FF5E13` fill + `#050505` checkmark when selected; `#050505` at `65%` alpha + `1.5dp` `#FFFFFF` ring when unselected), bottom-left media-type badge (`VID` / `IMG` / `MP3` in `JetBrains Mono`), and `1.5dp` `#FF5E13` border on selected tiles.
  - Header row offers `Select All / Deselect All` (`48dp` target) and live `3 of 4 selected` counter.
- **Format & Quality Selector:**
  - **Mode Segmented Row:** `Video`, `Audio`, `Images` pills (`48dp` height, `#1A1A1A` track, selected pill `#FF5E13` with `#050505` bold text).
  - **Quality Chips (`FlowRow` / horizontal scroll):** `48dp` min height, `12dp` radius, `#1A1A1A` fill (`1dp` `#262626`) or `#2A1409` fill (`1.5dp` `#FF5E13`) when selected. Displays resolution/bitrate + container + estimated size (`1080p • MP4 • ~48 MB` in `JetBrains Mono`).
- **Sticky Footer CTA:** Full-width `52dp` pill button (`#FF5E13` fill, `#050505` label `"Grab Selected (3) • ~94.5 MB"`). Shows `CircularProgressIndicator` (`18dp`, `#050505`) while queueing.

### 7.3 Active Queue Cards (with Claw-Grip Progress Bar)

```text
+-------------------------------------------------------------------+
| +--------+  Creator Reel Title — 1080p MP4               [ Pause ]|
| | 72x72  |  64.2 / 128.0 MB • 8.4 MB/s • 00:08                    |
| |  Coil  |  [=================(v)---------------] 50%             |
| +--------+                                                        |
+-------------------------------------------------------------------+
```

- **Card Container:** `#121212` fill, `16dp` radius, `12dp` internal padding, `1dp` `#262626` border (transitions to `1.5dp` `#FFC000` for `450ms` upon completion, or `1.5dp` `#FF453A` on failure).
- **Coil Thumbnail (`72dp × 72dp`, `12dp` radius):** Uses `AsyncImage` with `crossfade(180)`, `#1A1A1A` placeholder, and a `18dp` corner platform micro-badge (`#050505` backing + `1dp` `#262626` stroke).
- **Telemetry Row (`labelSmall` `JetBrains Mono`, `tnum`):** Shows exact state:
  - *Queued:* `"Queued • Waiting for slot"` (`#B0B0B0`)
  - *Downloading:* `"64.2 / 128.0 MB • 8.4 MB/s • 00:08"` (`#B0B0B0`)
  - *Muxing:* `"Merging video + audio..."` (`#FFC000`)
  - *Completed:* `"128.0 MB • Saved to Vault"` (`#FFC000` with check icon)
  - *Failed:* `"HTTP 403 — Cookie refresh needed"` (`#FF453A` + error icon)
- **Claw-Grip Progress Bar (Signature Component):**
  - Custom Compose `Canvas` indicator (`14dp` total height; `6dp` rounded track centered vertically).
  - **Track:** `#262626` rounded pill (`3dp` radius).
  - **Active Fill:** Horizontal linear gradient from `#FF5E13` (Impact Orange) to `#FFC000` (Electric Amber) at the leading edge.
  - **Claw-Grip Tip & Downward Impact Pulse:** At `progress * width`, renders a `12dp` downward-pointing claw/chevron grip node (`#FFC000` fill, `#050505` `1.5dp` outline so it stays razor-sharp against the track) paired with a subtle downward `1.5dp` rhythmic impact pulse while bytes are actively flowing.
  - **Determinate vs. Indeterminate:** While extracting or muxing, animates a `35%`-width `#FF5E13`→`#FFC000` pulse segment; when completed, locks at `100%` solid `#FFC000` and collapses cleanly or shows a `Play` / `Open` action.
- **Trailing Action (`48dp × 48dp`):** Context-aware icon button (`Pause`, `Resume`, `Retry`, or `Play` on completion) plus long-press / overflow menu (`Cancel & Remove`, `Copy Source URL`).

### 7.4 Vault Media Grid & OLED Player Controls

- **Media Grid:**
  - Top sticky filter bar: horizontally scrollable `40dp`–`48dp` touch-padded pills (`All`, `Videos`, `Audio`, `Images`, plus platform filters). Active pill uses `#FF5E13` fill with `#050505` text; inactive uses `#121212` with `1dp` `#262626` border and `#B0B0B0` text.
  - Grid layout: `2` columns (`10dp` spacing) for `16:9` / `4:5` thumbnails (`12dp` corner radius, `#121212` card, `1dp` `#262626` border).
  - Overlay pills on thumbnail: bottom-right duration (`02:14`) or image-count (`1/5`) in `#050505` (`82%` alpha) with `1dp` `#262626` stroke; bottom-left title + size footer (`titleSmall` + `JetBrains Mono` size).
  - Multi-select contextual top bar: replaces header when long-pressing any tile (`Selected (3)` + `Share`, `Save to Gallery`, `Delete` `48dp` actions).
- **In-App OLED Player Controls (Media3 / ExoPlayer):**
  - **True Black Viewport:** Video surface sits directly on `#000000` / `#050505` with zero artificial ambient glow behind the video.
  - **Minimal Overlay Controls:** Auto-hide after `3000ms` of inactivity; tap toggles with `180ms` opacity fade. Top bar: Back (`48dp`), Title, Speed (`1.0x` pill), Share, Audio-Only / PiP. Center: Rewind `10s`, Play/Pause (`56dp` `#FF5E13` circle with `#050505` icon), Forward `10s`. Bottom: `JetBrains Mono` timestamps + `#FF5E13` scrubber track with `#FFC000` thumb and `#6C6C6C` buffered segment.

### 7.5 Platform Cookie Status Badges

Used both as a compact summary chip in the `Grab` top bar (`Cookies: 3/4 OK`) and as full diagnostic rows on the `Platforms` screen:

```text
+-------------------------------------------------------------------+
| [YT]  YouTube                  [ (check) Active • 14d ]  [Refresh]|
|       Encrypted local cookies  •  Last synced Nov 27              |
+-------------------------------------------------------------------+
```

| State | Visual Badge Fill & Border | Icon + Label Copy (Never Color-Alone) | Available Actions (`48dp` Targets) |
| :--- | :--- | :--- | :--- |
| **Active / Healthy** | `rgba(50, 215, 75, 0.12)` + `1dp` `#32D74B` (or `#FFC000` highlight on sync) | Shield-Check icon + `"Active • 14d"` (`#32D74B`) | `Refresh` (`WebView`), `Clear` |
| **Expiring Soon** | `rgba(255, 159, 10, 0.12)` + `1dp` `#FF9F0A` | Clock-Warning icon + `"Refresh soon"` (`#FF9F0A`) | `Refresh` (highlighted `#FF5E13` outline) |
| **Expired / Auth Failed** | `rgba(255, 69, 58, 0.12)` + `1dp` `#FF453A` | Alert-Triangle icon + `"Expired • Sign in"` (`#FF453A`) | Primary `Sign In` pill (`#FF5E13` / `#050505`) |
| **Guest / Not Configured** | `#1A1A1A` + `1dp` `#262626` | Globe icon + `"Public only"` (`#B0B0B0` text, `#6C6C6C` icon) | `Connect` outlined pill |

---

## 8. Motion & Micro-Interactions

Motion in Grab'em is **purely functional state communication**. All animations run on GPU-composited properties (`alpha`, `scaleX/Y`, `translationY`, or lightweight `Canvas` draws—never animating `width`/`height` layout passes inside scrolling lists).

| State | Visual & Motion Choreography | Timing & Easing | Reduced Motion Fallback (`ANIMATOR_DURATION_SCALE == 0`) |
| :--- | :--- | :--- | :--- |
| **1. Idle** | Static `#121212` Stealth Gray surfaces, crisp `1dp` `#262626` borders, `0` ambient loops (0% GPU wake on OLED). Subtle scale press (`0.97f`) on button tap. | Press: `120ms` `FastOutSlowIn` | Instant state change (`0ms`), no press scale. |
| **2. Scanning / Scraping** | When URL extraction starts, the URL Grabber bar's `1.5dp` stroke activates a **continuous orbital gradient pulse** (`#FF5E13` → `#FFC000` → `#FF5E13`) traveling smoothly along the rounded-rect perimeter, accompanied by a compact inline status row (`"Inspecting stream metadata..."`). | Sweep loop: `1400ms` linear infinite; fade in `180ms` | Static solid `1.5dp` `#FFC000` border + `"Inspecting stream metadata..."` text. |
| **3. Grabbing (Active Download)** | Queue card enters with `200ms` fade + `8dp` `translationY` slide; the **Claw-Grip Progress Bar** advances smoothly via `animateFloatAsState`, while its leading claw-chevron tip executes a subtle **downward impact pulse** (`0dp → +1.5dp → 0dp` micro-nudge) when active bytes arrive (`speedBytesPerSec > 0`). Enqueueing triggers `HapticFeedbackType.TextHandleMove` / subtle click. | Progress lerp: `250ms` `LinearOutSlowIn`; Claw pulse: `800ms` `EaseInOut` cycle | Smooth width/fraction update only; zero vertical claw bounce. |
| **4. Success (Completion)** | On `100%` completion, the progress bar locks solid **`#FFC000` (Electric Amber)**, the card's `1dp` border flashes **`1.5dp` `#FFC000`** with a brief outer amber glow (`alpha 0.35f → 0f`) before settling cleanly, the trailing button morphs to a `Play` icon, and the device fires a confirmation haptic (`LongPress` / `CONFIRM`). | Flash & glow: `450ms` `CubicBezier(0.22, 1f, 0.36, 1f)` | Immediate swap to solid `#FFC000` completed badge + `Play` button (`100ms` crossfade). |
| **5. Bottom Sheet Entry** | `Grabbing Format & Carousel Picker` slides up from bottom edge over `#050505` (`75%` alpha scrim) with spring settle (`dampingRatio = 0.85f`, `stiffness = MediumLow`). | Enter: `260ms`; Exit: `180ms` | `100ms` opacity fade in place. |

---

## 9. Accessibility & Verification Checklist (WCAG 2.2 AA)

- [x] **True OLED Contrast Verified:** Primary text `#FFFFFF` (`18.73:1` on `#121212`), secondary text `#B0B0B0` (`8.64:1` on `#121212`), `#050505` on `#FF5E13` buttons (`6.66:1`), `#FFC000` on `#121212` (`11.41:1`). `#6C6C6C` restricted strictly to inactive icons/disabled chrome (`3.57:1`–`3.88:1`, never used for readable body copy).
- [x] **48dp Touch Targets:** URL Grabber `Paste`/`Clear`/`Grab`, Carousel checkboxes, Queue `Pause`/`Retry`/`Play`, Vault filter pills, Player controls, and Cookie `Refresh`/`Sign In` buttons all enforce `Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)` and `≥ 8dp` gap.
- [x] **No Color-Only Statuses:** Every Cookie status, error banner, and download completion state pairs color with a distinct vector icon + descriptive text.
- [x] **Screen Reader Semantics:** Icon-only buttons require explicit `contentDescription`; active Queue progress exposes `progressBarRangeInfo` and `LiveRegionMode.Polite` milestones (start, complete, failed — never spamming per-percent announcements); Modal Bottom Sheets trap TalkBack focus and dismiss via system Back.
- [x] **Reduced Motion Compliance:** `LocalReducedMotion` respects Android `ANIMATOR_DURATION_SCALE` across Scanning border sweeps, Claw-Grip pulses, and Success amber flashes.
