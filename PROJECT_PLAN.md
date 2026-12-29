# Vellum — Project Plan

The plan was executed in phases. This file records the intended scope, current completion state and what remains. See [PROJECT_STATUS.md](PROJECT_STATUS.md) for the live verification snapshot.

## Phase 0 — Environment, references, constraints
- [x] Confirm Android toolchain (JDK 17, SDK platform 35, build-tools 35.0.0, Gradle 8.13 wrapper).
- [x] Confirm test target: Waydroid (Android 13, x86_64) over adb; no AVD (crashes the host). Waydroid runs in multi-window mode (each app is a KDE window).
- [x] Confirm GitHub identity (`ManyFoldsPaper`) and release mechanism.
- [x] Research references without copying: period visual references, F-Droid index schema (`/tmp/index-v1.json`), Aurora Store only as high-level architecture reading.
- [x] Confirm legal boundary: original assets only, no Apple code/images/fonts/sounds, GPL-3.0 project licence.

## Phase 1 — Shared design system (`:design`)
- [x] Theme metrics, palette and scale rules.
- [x] Canvas text painter + Ui helpers (paths, gradients, pinstripe, toasts, switches).
- [x] Status bar, navigation bar, tab bar, scaffold.
- [x] Table rows, groups, headers/footers, buttons, alerts/prompts/action sheets.
- [x] Procedural icon engine (24 built-in icons + third-party icon loader with mask/gloss and LRU/disk cache).
- [x] Glyph set for toolbars/tabs/quick access.
- [x] Six procedural wallpapers + real `WallpaperManager` application + center-crop drawing.
- [x] Salted SHA-256 passcode helpers.
- [x] Preference keys + `SettingsClient` provider client with local fallback.

## Phase 2 — Launcher (`:app`)
- [x] Installed-app repository with visibility rules and virtual shortcuts (Phone, Mail, Music, Settings, Browser, Store).
- [x] Workspace model: pages, dock, folders, JSON persistence, reconciliation, hidden items, default layout.
- [x] HomeView: icon/label drawing, status bar spacing, dock glass and reflections, page dots.
- [x] Paging, page slide animation, dock/page geometry for phone/tablet/landscape.
- [x] Folders: create by dropping on icon / dwell, open overlay, rename, delete, move items out/in.
- [x] Edit mode: jiggle, drag & drop, badge delete, options sheet (rename, change icon, move to next page, hide/remove, uninstall).
- [x] Icon picker (default + 24 built-ins) and label overrides.
- [x] Spotlight search overlay (apps + shortcuts, suggestions, empty state).
- [x] Lock overlay: wallpaper, clock/date/charging, slide-to-unlock, passcode keypad, auto-lock on screen off/launch, timeout preference.
- [x] Quick Access panel: Wi‑Fi/Bluetooth/Rotation/Brightness/Flashlight/Volume/Lock/Settings with real permissions and honest failures.
- [x] Settings provider (signature permission) + broadcast invalidation.
- [x] Badge service (notification listener counts).
- [x] Root integration helpers (optional, safe detection).
- [x] Launcher icon PNGs for all densities.

## Phase 3 — Companion apps
- [x] **Settings**: root grouped list; Wallpaper page (live preview, presets, custom image via SAF, same-on-lock); Icons & Labels; Home Screen (size slider, tablet override, animation, jiggle, hidden restore, layout reset); Lock Screen & Passcode (enable, timeout, clock, set/change/disable passcode); Keyboard; Browser; Store; Root Access; Backup & Restore; About.
- [x] **Browser**: Safari-style chrome, start page, URL/search resolution, WebView hardening, error page, tabs (up to 8), bookmarks/history, downloads, file chooser, share, search-engine chooser, settings link, session persistence.
- [x] **Store**: F-Droid index provider abstraction, streaming parser, compact gzip cache, 24h sync policy, offline/wifi-only handling, Featured/Categories/Top/Search/Updates, detail page with real icons/screenshots, SHA-256 verified download, PackageInstaller install flow, unknown-sources flow.
- [x] **Keyboard**: IME service + Canvas keyboard, QWERTY/AZERTY/QWERTZ, symbols/emoji pages, shift/caps, delete repeat, clipboard paste, popups, sound/haptics, setup/test activity.

## Phase 4 — Verification on device
- [x] Launcher: lock screen (fresh screenshot), slide unlock, Home render with dock reflections/labels/shadows, built-in icon grid, app-launch zoom path, Quick Access launch path.
- [x] Settings root page render with live values.
- [x] Browser: start page render, real Google results via search, steel-blue bars, address text persistence after focus loss, overscroll flash removed.
- [x] Store: full F-Droid catalog sync completed; Featured hero and New & Updated real rows rendered.
- [x] Keyboard: setup page, period key styling, on-screen touch typing verified ("Meeting", "Groceries").
- [x] Vellum Apps: Calculator arithmetic; Notes new note/save/list/reopen; Calendar grid, add-event two-step prompt and saved event; Compass no-magnetometer state.
- [x] Vellum Extras: hub render, Weather live Open-Meteo forecast, Vellum Video Sepia Search results, Vellum Bird play (earlier pass).
- [x] Signed release APKs for all seven modules verified with `apksigner verify`.
- [ ] Launcher: folders, jiggle/drag, icon picker, Spotlight, Quick Access controls, passcode flow, timeout behavior, badge service, rotation geometry.
- [ ] Browser: SSL error path, tabs, bookmarks, history, downloads, file chooser, error page.
- [ ] Store: browse/search/detail interactions, download + SHA-256 verify + system install confirmation.
- [ ] Keyboard: AZERTY/QWERTZ, shift/caps, delete repeat, long-press paste/popup, layout switching, switches.
- [ ] Settings: wallpaper apply, custom image, provider writes, passcode flows, backup/restore, reset, root detection result, companion links; slide transitions.
- [ ] Verify signature permission across the release APKs on-device (keys are identical by construction).
- [ ] Play Vellum Video result; re-capture Vellum Bird; physical-device test pass.

## Phase 5 — Optimisation & polish
- [x] Overdraw/memory review by construction: single WebView, streaming index, compact caches, Canvas lists, no analytics/libraries; Extras isolated in its own APK so it adds nothing to launcher idle cost.
- [x] Fix issues found during smoke tests (LauncherActivity bridge, browser start page header overlap, settings launcher detection, Calendar title truncation, address-bar focus-loss).
- [ ] Hardware key-event support in Vellum Keyboard.
- [ ] Any further issues found in remaining unverified flows.

## Phase 6 — Documentation & community
- [x] README, LICENSE (GPL-3.0), CHANGELOG, THIRD_PARTY_NOTICES, PRIVACY, SECURITY.
- [x] ARCHITECTURE, DECISIONS, PROJECT_PLAN, PROJECT_STATUS.
- [x] docs: INSTALL, USER_GUIDE, BUILDING, TESTING, LIMITATIONS, release notes.
- [x] CONTRIBUTING, CODE_OF_CONDUCT, issue templates, PR template.
- [x] Screenshots captured from the running apps (fresh set: lock, home, settings, browser, store, store sync, notes, calculator, calendar, compass, weather, Vellum Video).
- [x] Final status refresh.

## Phase 7 — Release & publication
- [x] `.gitignore` excludes build output, local.properties, signing keystore, local reference video.
- [x] Signed release APKs for all seven modules (`assembleRelease`) + `SHA256SUMS`, checked with `apksigner verify`.
- [x] CI workflow (debug builds on push/PR) for all seven app modules.
- [x] Release workflow (tag `v*` → signed APKs + checksums → GitHub Release) using repository secrets.
- [x] `git init`, commit, create public GitHub repo `ManyFoldsPaper/vellum`, push `main`.
- [x] Tag `v1.0.0`, publish GitHub Release with APKs, checksums and release notes; verify download links.

## Out of scope for v1.0.0 (documented limitations)
- True system keyguard replacement, system-wide status bar replacement inside other apps, iOS-style app switcher.
- Google Play sign-in / Play Store access; only F-Droid public catalog.
- Localisation beyond English; landscape-only-specific iOS layouts beyond responsive geometry.
- Gesture typing and dictionary-backed suggestions in the keyboard (the suggestion strip shown on Waydroid comes from the device's text-input system, not a bundled dictionary); hardware key events are currently not routed through the custom keyboard view.
- Web extensions, private/incognito browsing, password manager in the browser.
- Cloud sync, recurring reminders or third-party calendar sync in Vellum Apps; accounts in Vellum Extras.
