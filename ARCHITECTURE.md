# Vellum Architecture

## Overview

Vellum is a multi-module Android project (Gradle 8.13, AGP 8.7.3, Kotlin 2.0.21, compile/target SDK 35, minSdk 26). It intentionally avoids AndroidX, Compose, Material and all third-party runtime dependencies other than `kotlin-stdlib` (plus the Android framework). All visual chrome is drawn with `Canvas`/`Path` in custom `View`s.

```
┌──────────────────────────────┐     ┌───────────────────────────────┐
│  :app  (com.vellum.launcher) │     │  :settings  :browser  :store  │
│  HomeView / LockView /       │     │  :keyboard  :apps  :extras    │
│  Spotlight / QuickAccess     │     │  companion apps               │
│  AppRepository / Workspace   │     └──────────────┬────────────────┘
│  BadgeService / RootIntegr.  │                    │
│  VellumSettingsProvider ◄────┼────────────────────┘
└──────────────┬───────────────┘   ContentResolver.call("getAll"/"put")
               │ uses
        ┌──────▼───────┐
        │   :design    │  Ui, Theme, Icons, Glyphs, Wallpaper,
        │  (library)   │  Passcode, Prefs/SettingsClient
        └──────────────┘
```

## Modules

### `:design` (Android library)
- **`Theme.kt` (`VTheme`)** — palette, metric constants in iOS points, scale helpers (`scale`, `pageScale`, `isTablet`) and animation timings.
- **`Ui.kt`** — `TextPainter` (sans/serif text drawing with shadows, truncation, wrapping), `Ui` helpers (`edgeToEdge`, `dp`, rounded paths, gradients, `IosGroup` table background, pinstripe drawable, toast, switch drawing), `IosStatusBarView` (carrier, signal, time, battery + charging bolt; registers time/battery receivers), `IosNavBar` (single metallic-blue gradient, hairline bevels, white bold title with shadow, glossy blue back/right pills), `IosTabBar` (black glossy tab bar), `IosScaffold` (status bar + nav bar + content + optional bottom bar, window inset handling, scale), `IosRowView` (title, subtitle, icon tile, detail, chevron/check/switch accessory), `IosGroup`, `vellumGroup`, `vellumHeader`, `vellumFooter`, `IosButton` (BLUE/GRAY/RED/WHITE glossy buttons), `IosDialogs` (`alert` pop-in, `prompt` pop-in, `actionSheet` slide-up).
- **`Icons.kt` (`IconEngine`)** — original built-in icons drawn procedurally (`BUILTIN_KEYS`: phone, mail, safari, ipod, messages, calendar, photos, camera, settings, notes, calculator, compass, clock, contacts, files, music, recorder, keyboard, store, browser, video, game, extras, etc.), including a rich gloss pass (gradient sheet, curved rim, corner sheen) and bespoke art for Photos (sunflower), Compass, Video, Game and Extras. Third-party icons are loaded from `PackageManager`, masked, optionally glossed, and cached in a memory LRU + `cacheDir/icon_cache`. `builtinKeyForPackage` maps packages such as `com.vellum.extras` to a built-in key; `prettyName` supplies labels.
- **`Glyphs.kt` (`Glyphs.draw`)** — monochrome path glyphs for toolbars/tabs/quick access (back, forward, search, star, grid, updates, download, book, tabs, reload, stop, lock, gear, flashlight, rotation, brightness, volume, wifi, bluetooth, weather, etc.).
- **`Wallpaper.kt` (`VellumWallpapers`)** — six original procedural wallpapers (`droplets`, `dusk`, `linen`, `ocean`, `graphite`, `aurora`), `render`, `applyPreset` (real `WallpaperManager`), `systemWallpaper`, `drawCenterCrop`.
- **`Passcode.kt`** — salted SHA-256 (`hash`, `newSalt`), launcher-local API (`setLocal`, `clearLocal`, `isEnabledLocal`, `verifyLocal`) and companion API (`verifyClient` reading the provider snapshot). Plain digits are never persisted.
- **`Prefs.kt`** — preference key constants (`VellumPrefs`) and **`SettingsClient`**: calls `content://com.vellum.launcher.settings` (`getAll` returns all prefs in a `Bundle`; `put` writes one key), caches snapshots for 1.5 s, and falls back to a local `SharedPreferences("vellum_local_prefs")` when the launcher/provider is absent. `put` invalidates the cache.

### `:app` — Vellum launcher (`com.vellum.launcher`)
- **`LauncherActivity`** — root `FrameLayout`: `HomeView` → `SpotlightOverlay` → `LockView` → `IosStatusBarView` (status bar is non-clickable, touches fall through). Owns `AppRepository`, `Workspace`, badge counts, receivers (`SCREEN_OFF/ON/USER_PRESENT`, package add/remove/replace/changed, `VellumPrefs.ACTION_CHANGED`, badge refresh), lifecycle lock logic, uninstall flow, icon picker, callbacks to all overlays.
- **`HomeView`** — custom Canvas SpringBoard: pages, frosted-glass dock shelf with mirrored 0.62-scale reflections faded by gradient (icons, shadows and labels drawn on top), folders (3×3), icon drawing (bitmap or built-ins) with pre-rendered blurred drop shadows, labels, badges, page dots, Spotlight pull-down, Quick Access via status bar, jiggle mode, drag/drop, folder creation by dwell + hover + open, page-slide animation, tablet/landscape geometry, icon/label overrides, workspace mutation helpers. Motion: `launchWithZoom` / `folderZoomLaunch` (scale toward the tapped icon, AccelerateInterpolator 1.8, 240 ms, then launches), `playReturnFromApp` (ease-out on resume after pause when the lock screen is not showing), folder open spring (OvershootInterpolator 1.15, 250 ms, 0.55→1 scale + alpha), rubber-band page bounce (OvershootInterpolator 0.9) beyond first/last page, icon press dim. `reduceMotion` (from the PAGE_ANIM preference) shortens/skips these.
- **`Model.kt`** — `InstalledApp`, `AppRef` (`type` = `app` | `action` | `folder`), `VirtualApps.all` (dial, mail, music, Vellum Settings/Browser/Store/Keyboard, Notes, Calculator, Calendar, Compass, Extras — each with an explicit `component` when it maps to a companion activity), `AppRepository` (launcher-intent query, visibility rules), `Workspace` (JSON persistence, reconcile with installed apps, hidden items, defaults, hidden-items storage). `reconcile` inserts missing built-ins (`vellum_settings`, `vellum_store`, `notes`, `calculator`, `calendar`, `compass`, `vellum_keyboard`, `vellum_extras`) into existing workspaces unless hidden.
- **`LockView`** — full-screen overlay: system wallpaper or preset fallback, large clock/date/charging state, slide-to-unlock knob with shimmer and drag animation, optional passcode keypad with error shake, battery receiver, fade/slide-away unlock animation.
- **`SpotlightView`** — search overlay with `EditText`, results list (apps + shortcuts), empty state, custom glyph drawable; provider callback from the activity.
- **`QuickAccessActivity`** (`QuickPanelView`) — dark glossy period panel with six tiles (Wi‑Fi, Bluetooth, Rotation lock, Brightness, Flashlight, Volume, Lock, Settings) and brightness/volume sliders. Permission-aware behavior as described in [DECISIONS.md](DECISIONS.md).
- **`BadgeService`** — `NotificationListenerService` that counts notifiable notifications per package (group summaries and ongoing notifications excluded) and broadcasts `ACTION_BADGES`; the launcher degrades gracefully if access is not granted.
- **`VellumSettingsProvider`** — exported `ContentProvider` protected by `com.vellum.permission.SETTINGS` (signature). Implements `call("getAll")` / `call("put", key, extras)`, writes `SharedPreferences("vellum_prefs")`, broadcasts `com.vellum.SETTINGS_CHANGED`.
- **`RootIntegration`** — optional, safe root detection and limited `appops` helpers; never required. Detection runs off the main thread.

### `:settings` — Vellum Settings (`com.vellum.settings`)
- **`SettingsActivity`** — single activity, `IosScaffold` with pinstripe background and grouped table pages. Page changes compute a navigation direction (`pendingNav`: +1 root→detail, −1 detail→root) and `installPage` slides the new page in from the right (or back from the left) while translating the old page ±30% and fading it to 0.72 (300 ms in / 280 ms back, DecelerateInterpolator; disabled when PAGE_ANIM is off). Pages: root list, Wallpaper (live mini lock-screen preview, preset rows with real generated thumbnails, custom image via `ACTION_OPEN_DOCUMENT`, `WallpaperManager`), Icons & Labels, Home Screen (custom icon-size slider, tablet mode, page animation, jiggle, hidden-item restore, layout reset), Lock Screen & Passcode (enable/timeout/clock, passcode setup/change/disable via `PasscodePrompt` with salted hash written through the provider), Keyboard, Browser, Vellum Store, Root Access (local `su -c id` detection on a background thread), Backup & Restore (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`, 2 MB limit, validation), About (version, provider status, licences, source link, trademark notice).
- **`SettingsWidgets.kt`** — `Settingz` typed access layer, `WallpaperPreviewView`, `WallpaperRowView`, `PasscodeEntryView` + `PasscodePrompt`, `RootUtil`, `BackupManager` (allow-listed keys, JSON build/restore/reset).
- Manifest declares `<queries>` for the four Vellum packages so Android 11+ package visibility reports them correctly.

### `:browser` — Vellum Browser (`com.vellum.browser`)
- One `BrowserActivity` and up to 8 tabs; only one `WebView` is alive at a time. Background tabs keep `url`, `title`, and back/forward URL stacks; switching reloads the stored URL.
- `ChromeViews.kt` — `BrowserRootLayout`, steel-blue `UrlStripView` (top bar; lock glyph, address field occupying about 70% width, separate white Google search field, reload glyph; tap-to-edit shows Clear × / Cancel / Go and a blue progress bar), `BrowserToolbarView` (steel-blue bottom bar with white outline glyphs: back, forward, share, bookmarks, tabs with count, menu). Address text is no longer wiped when the field loses focus. `webView.overScrollMode = OVER_SCROLL_NEVER` removes the Android 12+ stretch overscroll flash.
- `StartPageView.kt` — original slate pinstripe start page with "Vellum" masthead, search pill, bookmarks and recent history.
- `OverlayViews.kt` — styled error page with Retry, bookmarks/history list overlay, 2-column tab card grid.
- `ScrollCanvasView.kt` — lightweight Canvas scroller with drag/fling/hit regions.
- `BrowserPrefs.kt` — local-first mirror for search engine/bookmarks, history (100 entries), session persistence, sync to shared settings.
- WebView hardening: JS/DOM storage on, `MIXED_CONTENT_NEVER_ALLOW`, file access off, geolocation denied, popups declined, SSL errors always cancelled, renderer-crash recovery. Downloads go through `DownloadManager` into the app's external Downloads directory. File chooser uses `ACTION_GET_CONTENT`. No URL/history logging.

### `:store` — Vellum Store (`com.vellum.store`)
- **`CatalogProvider` / `CatalogCache`** — `AppCatalogProvider` abstraction with `FDroidCatalogProvider`: downloads `{repo}/index-v1.jar` to a temp file, streams the inner `index-v1.json` with `android.util.JsonReader` (never loads the 80 MB JSON into memory), extracts apps + latest package (versionCode, hash, size, apkName, permissions), writes a compact gzip catalog cache; per-app icons/screenshots URLs derive from `{repo}/{pkg}/en-US/...`.
- **`StoreRepository`** — cache-first load; sync when cache missing or older than 24 h; respects Wi‑Fi-only preference; exposes loading/offline/error states.
- **`StoreActivity`** — `IosScaffold` with blue nav bar, black 5-tab bar (Featured, Categories, Top, Search, Updates), detail back-stack, search, categories, updates, refresh.
- **`DetailScreen`** — icon, name, summary, Install/Update/Open button with real download progress, screenshot strip, description, info table (version, size, license, categories, package, permissions); no ratings because the index has none.
- **`InstallManager`** — streams APK to `cacheDir/downloads`, computes SHA-256 while writing, compares with the index hash, then creates a `PackageInstaller` full-install session and commits it with a mutable `PendingIntent` to `InstallResultReceiver`; handles unknown-sources permission via `ACTION_MANAGE_UNKNOWN_APP_SOURCES`; reports only real statuses.
- **`IconLoader`** — memory LRU + disk cache (`cacheDir/store_icons`, `cacheDir/store_shots`), downsampled decoding, monogram tile placeholder.
- **`AppListView` / `Widgets` / `DrawKit`** — Canvas-drawn scrolling lists with fling, hero card, chips, segmented control, monogram drawing.
- Manifest: `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `QUERY_ALL_PACKAGES` plus `<queries>` for launcher apps; `InstallResultReceiver` exported=false.

### `:keyboard` — Vellum Keyboard (`com.vellum.keyboard`)
- **`KeyboardService`** (`InputMethodService`) — no fullscreen extract mode; null-safe `InputConnection`; auto-capitalization; enter action labels (Go/Search/Send/Next/Done/Return); re-reads prefs each time the keyboard is shown; no logging, no network.
- **`KeyboardView`** — Canvas-drawn period keyboard: slate-blue pinstripe well, silver-white letter keys, gray special keys, a dedicated number row, centered home row, lighter space bar, blue return key, popup keycaps, pressed states. Layouts QWERTY/AZERTY/QWERTZ; letters, numbers, symbols and emoji pages; shift single-tap + double-tap caps lock; repeating delete; long-press space to paste; key click sound and haptics. Keys respond to touch only; hardware key events are not routed through the view (known limitation).
- **`KeyboardSetupActivity`** — grouped setup/test screen (enable, choose, layout, sound, haptics, popup, test field, privacy footer).
- **`KeyboardPrefs`** — writes via `SettingsClient.put`, local mirror for standalone use.
- `method.xml` declares the IME service and an `en_US` ASCII-capable subtype.

### `:apps` — Vellum Apps (`com.vellum.apps`)
- One APK containing four exported launcher activities, each with its own icon: `NotesActivity` (`ic_notes`), `CalculatorActivity` (`ic_calc`), `CalendarActivity` (`ic_cal`), `CompassActivity` (`ic_compass`). No permissions, no network, no services.
- **`NotesActivity`** — list of notes (newest first) and an editor with a Canvas-drawn lined yellow-paper background (gradient, ruled lines, red margin), title derived from the first line, saved in local prefs/JSON; blank notes are discarded.
- **`CalculatorActivity`** — full-screen dark immediate-execution calculator (C, ±, %, ÷, ×, −, +, =, decimal, large display, glossy gray keys with orange operators).
- **`CalendarActivity`** — `IosScaffold` month view (Sunday-first grid, today highlight, ‹ › month arrows, `monthTitle()` shows the month name in the current year and `MMM yyyy` otherwise so it fits), selected-day panel, `+ Add` opens a two-step prompt (event title → time, default 09:00) and saves events locally with a dot marker on the day.
- **`CompassActivity`** — `IosScaffold` dark screen with a Canvas dial (cardinal letters, degree ticks, rotating needle), driven by `SensorManager`: rotation-vector sensor when present, else accelerometer + magnetometer; shows "No magnetometer detected" with an explanatory line when the device has no magnetic field sensor. Manifest declares the compass feature as not required.
- App icon `ic_launcher`.

### `:extras` — Vellum Extras (`com.vellum.extras`, optional APK)
- Separate APK so extra features never add to the launcher's memory or idle cost. No services, widgets, receivers, providers or scheduled jobs. `INTERNET` permission only; `usesCleartextTraffic="false"`.
- **`ExtrasActivity`** — `IosScaffold` hub with grouped rows for Vellum Bird, Vellum Video and Weather and a footer stating that Extras is optional, has no background components, and uses network access only while these screens are open.
- **`GameActivity`** — Vellum Bird: original Flappy-style arcade game drawn with Canvas (sky gradient, clouds, city skyline, ground strip, bird with wing animation, pipe pairs, day/night tint), original simple physics (gravity + flap impulse, AABB collision with forgiving hitbox, pipe gap scoring), HUD score, best score persisted locally, tap to start/flap, game-over card with retry. No assets or code from existing games.
- **`VideoActivity`** — `IosScaffold` dark screen with search bar and `WebView`. Home page is HTML rendered via `loadDataWithBaseURL("https://sepiasearch.org/", …)` with category chips. Search calls Sepia Search (`https://sepiasearch.org/api/v1/search/videos?count=24&sort=-match&search=…`) on a background thread and renders result cards (thumbnail, title, channel, duration, views) into the WebView; tapping a card loads the video's own PeerTube page; non-http(s) navigation is intercepted for internal commands (`vellum://search`, `vellum://retry`, `vellum://home`). Errors show an in-page error with Retry.
- **`WeatherActivity`** — `IosScaffold` dark-blue screen; city search uses Open-Meteo geocoding (`geocoding-api.open-meteo.com/v1/search`) and forecast (`api.open-meteo.com/v1/forecast` with `current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m`, `daily=weather_code,temperature_2m_max,temperature_2m_min`, `forecast_days=6`, `timezone=auto`) on a worker thread; shows condition drawing (sun/moon/cloud/rain glyphs), temperature, high/low, feels-like/humidity/wind tiles, six-day forecast strip and the Open-Meteo CC BY 4.0 attribution. Errors (offline, city not found) are shown honestly.
- App icon `ic_launcher`.

## Settings flow

```
Vellum Settings ──ContentResolver.call("put", key, Bundle{value})──► VellumSettingsProvider
      ▲                                                                     │ writes
      │ SettingsClient.get* (Bundle)                                        ▼
      │                                                       SharedPreferences("vellum_prefs")
      │                                                                     │ sendBroadcast(ACTION_CHANGED)
      └────────────── SettingsClient reads provider snapshot ◄──────────────┤
                                                                            ▼
                                                        LauncherActivity.settingsReceiver
                                                        → HomeView.reloadPrefsInternal
                                                        → re-read workspace / lock state
```

- Provider calls require `com.vellum.permission.SETTINGS` (`protectionLevel="signature"`). All seven release APKs share one signing key, so every Vellum app can call it; other apps cannot.
- Companion apps remain standalone: if the provider is absent (launcher not installed), `SettingsClient` reads/writes a private `vellum_local_prefs` file. Store, Keyboard and Browser keep their own local mirror where noted in code.
- The provider runs inside the launcher process, so the `ACTION_CHANGED` broadcast is delivered to the launcher's non-exported dynamic receiver. Companion apps refresh their `SettingsClient` cache on writes; screens re-read on resume.

## Data and storage

| Data | Where |
| --- | --- |
| All settings | Launcher `SharedPreferences("vellum_prefs")` (fallback `vellum_local_prefs` in each companion app) |
| Workspace (pages, dock, folders) | `layout_json` inside the same prefs (JSON) |
| Hidden items, icon/label overrides | `hidden_items`, `icon_overrides`, `label_overrides` JSON strings |
| Passcode | `passcode_salt` + `passcode_hash` (salted SHA-256) and `passcode_enabled` |
| Browser history | `browser_history` prefs inside Vellum Browser (max 100) |
| Browser tabs | Saved in browser prefs / instance state |
| Store catalog | Compact gzip cache in Store `filesDir` |
| Store icons/screenshots | Store `cacheDir/store_icons`, `cacheDir/store_shots` |
| Downloaded APKs | Store `cacheDir/downloads` (temporary install files) |
| Icons cache | `cacheDir/icon_cache` per app |
| Notes, Calendar events | App-private `SharedPreferences`: `notes` (`notes_json`) and `calendar` inside Vellum Apps |
| Vellum Bird best score, Weather last city | Vellum Extras private `SharedPreferences` (`vellum_bird`, `weather`) |
| Browser favorites/search-engine mirror, etc. | Companion-local prefs mirror, kept in sync with the provider |

No database, no network sync of user data, no external storage permission.

## Threading

- UI and drawing are entirely on the main thread.
- Store sync/parsing, icon/screenshot loading and APK downloads run on executors with `Handler(Looper.getMainLooper())` delivery.
- Browser network loading is done by the system WebView; downloads by `DownloadManager`; file I/O for backup runs on the main thread only for small JSON (< 2 MB limit) and is wrapped in try/catch; root detection runs on a worker thread.
- Animations use `ValueAnimator`, `ViewPropertyAnimator` and `Choreographer`/`postOnAnimation` in custom views.

## Visual system

- iOS points × `VTheme.scale` × display density. `HomeView` and `SettingsActivity` use `pageScale` (based on the smaller screen dimension) so the tablet layout stays proportionate; the nav/status bars scale with it.
- Glossy bars are drawn with multi-stop `LinearGradient` plus a white translucent upper-half highlight, 1px dark borders and inner top highlights.
- Grouped tables use a 10pt-radius vertical gradient background with 1dp separators inset to the title column; headers are uppercase 11.5pt bold with a subtle text shadow; footers are 12pt centered.
- Tablets (smallest width ≥ 600dp or the preference override) use the iPad-era grid (portrait 4×5, landscape 5×4, dock up to 6). Phones use 4 columns and a 4-icon dock.
- All colors, gradients, wallpapers, icons and glyphs are original procedural work; there are no bitmap UI assets other than the generated launcher icons (produced by `tools/gen_app_icons.py`).
