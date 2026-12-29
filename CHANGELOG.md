# Changelog

All notable changes to Vellum are documented here. The format is based on Keep a Changelog; versions follow Semantic Versioning.

## [1.0.0] — 2026-12-28

First public release: seven APKs (launcher, Settings, Browser, Store, Keyboard, Vellum Apps, Vellum Extras), GPL-3.0, built from source.

### Added

- **Launcher** (`vellum-launcher`): iOS 4-style Home screen with pages, folders, drag & drop, jiggle mode, rename/change icon/hide/uninstall, Spotlight, Quick Access panel, slide-to-unlock lock screen with optional 4-digit passcode, app badges, tablet/landscape layouts.
- **iOS 4 visual pass:** icon drop shadows, richer procedural gloss, redesigned frosted glass dock shelf with mirrored icon reflections and dock labels, sunflower Photos icon, new Compass icon, and new procedural icons for the companion and extra apps.
- **Authentic launcher motion:** app-open zoom into the tapped icon, return-from-app ease-out, spring folder open/close, rubber-band page bounce, press dim state for icons and dock items.
- **Settings transitions:** push/pop slide transition between Settings root and detail pages; iOS-style pop-in for alerts and prompts and slide-up for action sheets.
- **Settings** (`vellum-settings`): grouped-table Settings covering wallpapers (six procedural presets + custom image), icons & labels, home layout, lock screen & passcode, root status, keyboard, browser search engine, store, backup/restore and About.
- **Browser** (`vellum-browser`): Safari-style browser on Android System WebView with a steel-blue toolbar matching the iOS 4 reference, white address field with separate Google search field, start page, bookmarks, history, tabs, downloads, file chooser and share.
- **Browser fixes:** address-bar text no longer disappears when the field loses focus; the Android 12+ stretch overscroll glow (white flash while scrolling) is disabled; top and bottom bars restyled with white outline glyphs.
- **Store** (`vellum-store`): App-Store-style client for the public F-Droid catalog with streaming index sync, compact cache, categories, search, details with real icons/screenshots, SHA-256 verified downloads and `PackageInstaller` installs.
- **Keyboard** (`vellum-keyboard`): restyled canvas IME with slate pinstripe background, silver keys, a dedicated number row, QWERTY/AZERTY/QWERTZ, shift/caps, repeating delete, clipboard paste on long-press, key popups, sound and haptics.
- **Vellum Apps** (`vellum-apps`): working Notes (yellow-pad notes stored locally), Calculator (immediate-execution math), Calendar (month grid with local events) and Compass (real rotation-vector or accelerometer + magnetometer reading, explicit no-sensor state).
- **Vellum Extras** (`vellum-extras`, optional separate APK): Vellum Bird (original arcade game, procedural art), Vellum Video (PeerTube search browser via Sepia Search) and Weather (live Open-Meteo forecast with city search). No background services or scheduled jobs; does not raise launcher idle cost.
- **Calendar:** short month title in the current year so "December" fits between the arrows.
- Documentation, screenshots, issue/PR templates, CI and release workflows (GitHub Actions builds the signed APKs and publishes the GitHub Release on `v*` tags).
- Release APKs verified: downloaded from the release, checksum-checked, same signing certificate across all seven, installed fresh on Waydroid with the release launcher and Settings sharing settings through the signature-protected provider.

### Known limitations

See [docs/LIMITATIONS.md](docs/LIMITATIONS.md). Highlights: lock screen is an in-launcher overlay rather than a replacement keyguard; Store shows no ratings because F-Droid publishes none; Compass needs a magnetometer and shows an explicit no-sensor state otherwise; real-device testing was done on Waydroid (Android 13) only; Waydroid's slow WebView cold start can trigger an ANR dialog on first launch of Browser/Video.
