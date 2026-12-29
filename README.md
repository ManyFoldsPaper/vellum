# Vellum

**VELLUM is an original, open-source iOS 4-inspired suite for Android** — a launcher, lock screen, quick-access panel, Settings app, Safari-style browser, App-Store-style client, soft keyboard, a small suite of built-in apps (Notes, Calculator, Calendar, Compass) and an optional Extras pack (arcade game, video browser, Weather). Everything shares one hand-drawn design system.

It is built from scratch with **pure Android framework views, Canvas drawing and Kotlin** — no AndroidX, no Compose, no Material Components, no third-party UI libraries, and no Apple code, images, fonts or other assets.

> Vellum is an independent, fan-made homage to the iOS 4 visual style. It is not affiliated with, endorsed by or sponsored by Apple Inc. Apple, iPhone, iPad, iPod touch, Safari and App Store are trademarks of Apple Inc.

![Vellum home screen](docs/screenshots/02-home-screen.png)

## What's inside

| Module | App | What it does |
| --- | --- | --- |
| `:design` | — | Shared design system: theme metrics, Canvas-drawn status/navigation/tab bars, grouped table rows, original procedurally drawn icons, glyphs, wallpapers, passcode hashing, and the settings client. |
| `:app` | **Vellum** (`com.vellum.launcher`) | Home screen with pages, folders, drag & drop, jiggle mode, rename / change-icon / hide / uninstall, Spotlight search, slide-to-unlock lock screen with optional 4-digit passcode, Quick Access panel, app badges, tablet/landscape layouts. |
| `:settings` | **Settings** (`com.vellum.settings`) | iOS 4 grouped-table Settings: wallpapers (6 original procedural presets + custom image), icon gloss/labels, icon size, tablet mode, lock & passcode, keyboard, browser, store, root status, JSON backup/restore and About. |
| `:browser` | **Vellum Browser** (`com.vellum.browser`) | Safari-style browser on Android System WebView: glossy URL/search field, period start page, bookmarks, history, tabs (up to 8), downloads, file chooser, share, search-engine choice, SSL errors are never bypassed. |
| `:store` | **Vellum Store** (`com.vellum.store`) | App-Store-style client for the real public **F-Droid** catalog: streaming index sync, compact offline cache, featured/categories/top/search/updates, app details with real icons & screenshots, downloads verified by SHA-256, installs through Android's `PackageInstaller`. |
| `:keyboard` | **Vellum Keyboard** (`com.vellum.keyboard`) | Original iOS 4-style IME with QWERTY / AZERTY / QWERTZ, numbers/symbols/emoji pages, shift & caps lock, repeating delete, clipboard paste on long-press space, key popups, sound/haptics. No network permission, no keystroke logging. |
| `:apps` | **Vellum Apps** (`com.vellum.apps`) | Four small built-in apps in one lightweight APK: **Notes** (yellow-pad notes saved locally), **Calculator** (immediate-execution), **Calendar** (month grid with local events) and **Compass** (real sensor reading, honest no-sensor state). Each registers its own launcher icon. |
| `:extras` | **Vellum Extras** (`com.vellum.extras`, optional) | Three separate extras that never run in the background: **Vellum Bird** (original Flappy-style arcade game with procedural art and an original physics loop), **Vellum Video** (PeerTube search through Sepia Search) and **Weather** (live Open-Meteo forecast with city search). Uses HTTPS only; install it only if you want these extras. |

Screenshots (all captured from the running apps on Waydroid, Android 13, tablet/landscape layout):

| Lock screen | Settings | Browser |
| --- | --- | --- |
| ![Lock screen](docs/screenshots/01-lock-screen.png) | ![Settings](docs/screenshots/03-settings.png) | ![Browser](docs/screenshots/04-browser.png) |

| Store (real F-Droid catalog synced) | Keyboard setup |
| --- | --- |
| ![Store](docs/screenshots/05-store.png) | ![Keyboard](docs/screenshots/06-keyboard-setup.png) |

| Notes | Calculator | Calendar |
| --- | --- | --- |
| ![Notes](docs/screenshots/07-notes.png) | ![Calculator](docs/screenshots/08-calculator.png) | ![Calendar](docs/screenshots/09-calendar.png) |

| Compass | Vellum Bird (Extras) | Weather (Extras) |
| --- | --- | --- |
| ![Compass](docs/screenshots/10-compass.png) | ![Vellum Bird](docs/screenshots/11-vellum-bird.png) | ![Weather](docs/screenshots/12-weather.png) |

## Download

Signed release APKs and `SHA256SUMS` are published on the [Releases page](https://github.com/ManyFoldsPaper/vellum/releases/latest).

| File | App |
| --- | --- |
| `vellum-launcher-1.0.0.apk` | Vellum launcher (Home + lock + Quick Access + Spotlight) |
| `vellum-settings-1.0.0.apk` | Vellum Settings |
| `vellum-browser-1.0.0.apk` | Vellum Browser |
| `vellum-store-1.0.0.apk` | Vellum Store |
| `vellum-keyboard-1.0.0.apk` | Vellum Keyboard |
| `vellum-apps-1.0.0.apk` | Vellum Apps (Notes, Calculator, Calendar, Compass) |
| `vellum-extras-1.0.0.apk` | Vellum Extras (optional: Vellum Bird, Vellum Video, Weather) |

Install with `adb install -r <apk>` or a file manager. The launcher and companion apps talk through a signature-protected `ContentProvider`, so **all APKs must be signed with the same key** (the release APKs are). Vellum Extras is optional and has its own APK so it never adds to the launcher's footprint. See [docs/INSTALL.md](docs/INSTALL.md) for setup steps.

Requirements: Android 8.0 (API 26) or newer. Android System WebView is required for Vellum Browser.

## Highlights

- **Real iOS 4 look, original artwork.** Glossy azure navigation bars, pinstripe tables, a reflective glass dock, a slide-to-unlock knob with shimmer, grouped settings, a Safari-style URL strip, an App Store-style tab bar and a period keyboard. Everything is drawn at runtime; the built-in icons, glyphs and six wallpapers are original procedural artwork.
- **Authentic iOS 4 motion.** Apps zoom open out of the tapped icon, returning from an app plays a soft ease-out, folders spring open, pages rubber-band at the edges, icons dim on press, Settings pushes and pops between pages, and alerts pop while action sheets slide up.
- **Lightweight by design.** No AndroidX, no Compose, no Material, no image libraries, no analytics SDKs. UI chrome is custom `View`/`Canvas` code; every APK is roughly 0.8–1 MB, and the optional Extras live in their own APK with no background services.
- **Settings shared live.** The launcher owns `SharedPreferences("vellum_prefs")` and exposes them to the companion apps through `com.vellum.launcher.settings` with the signature-level `com.vellum.permission.SETTINGS`. Changes broadcast an invalidation and the Home screen updates immediately.
- **Honest lock screen.** Vellum's lock screen is an in-launcher overlay, **not** a replacement for Android's keyguard. Android's own PIN/pattern/biometrics still protect the device at boot and outside Vellum. The optional 4-digit Vellum passcode is stored only as a salted SHA-256 hash.
- **Honest Quick Access.** iOS 4 predates Control Center, so the quick panel is designed in period visual language. It uses real Android APIs where they exist (volume, torch, lock, Settings, brightness/rotation with `WRITE_SETTINGS`) and opens Android's own Wi‑Fi/Bluetooth panels when direct toggling is not allowed on that Android version; it never reports a denied operation as successful.
- **Real Store data, no fake apps or ratings.** Vellum Store reads F-Droid's signed `index-v1.jar`, streams the ~80 MB JSON without loading it all, caches a compact catalog, downloads APKs only from the configured repository, checks SHA-256 against the index, and hands installation to Android's package installer. F-Droid publishes no ratings, so none are shown.
- **Privacy first.** No analytics, no ads, no telemetry, no accounts. Browser history stays on-device; the keyboard has no Internet permission and never logs what you type.
- **Backup & restore.** Export appearance, layout, lock, keyboard, browser and store preferences to a plain JSON file anywhere via Android's document picker, and restore on another device.

## Build from source

```bash
# JDK 17 and Android SDK platform 35 / build-tools 35.0.0 are required
export JAVA_HOME=/path/to/jdk-17
echo "sdk.dir=/path/to/android-sdk" > local.properties

./gradlew :app:assembleDebug :settings:assembleDebug :browser:assembleDebug \
          :store:assembleDebug :keyboard:assembleDebug :apps:assembleDebug \
          :extras:assembleDebug
```

APKs land in `<module>/build/outputs/apk/debug/`. For release builds you need a keystore at `keystore/vellum.jks` (not committed) and the password in `VELLUM_STORE_PASSWORD`. Full details, including generating a compatible key, are in [docs/BUILDING.md](docs/BUILDING.md).

## Documentation

- [Install & first-run setup](docs/INSTALL.md)
- [User guide](docs/USER_GUIDE.md)
- [Building & signing](docs/BUILDING.md)
- [Testing on Waydroid & what is verified](docs/TESTING.md)
- [Known limitations](docs/LIMITATIONS.md)
- [Architecture](ARCHITECTURE.md) · [Decisions](DECISIONS.md) · [Project plan](PROJECT_PLAN.md) · [Project status](PROJECT_STATUS.md)
- [Privacy](PRIVACY.md) · [Security](SECURITY.md) · [Third-party notices](THIRD_PARTY_NOTICES.md) · [Contributing](CONTRIBUTING.md) · [Code of Conduct](CODE_OF_CONDUCT.md) · [Changelog](CHANGELOG.md)

## Project layout

```
app/        Vellum launcher (Home, LockView, Spotlight, QuickAccess, provider, badge service)
design/     Shared library: Ui.kt, Theme.kt, Icons.kt, Glyphs.kt, Wallpaper.kt, Passcode.kt, Prefs.kt
settings/   Vellum Settings
browser/    Vellum Browser
store/      Vellum Store
keyboard/   Vellum Keyboard (IME)
apps/       Vellum Apps (Notes, Calculator, Calendar, Compass)
extras/     Vellum Extras (Vellum Bird, Vellum Video, Weather) — optional
docs/       Guides, screenshots, release notes
tools/      Icon generator script
keystore/   Local signing key (not committed)
```

## Status & testing

Version 1.0.0 is the first release. Development and verification are done on **Waydroid (Android 13 / API 33, x86_64)** with a 1920×1040 tablet/landscape display and no Google Play services. Every module builds cleanly; see [PROJECT_STATUS.md](PROJECT_STATUS.md) and [docs/TESTING.md](docs/TESTING.md) for exactly what has been exercised on-device and what is still compile-verified only. We do not claim compatibility with devices or OS versions we have not tested.

## Licence

Vellum is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0** (see [LICENSE](LICENSE)). The Kotlin standard library is used under Apache-2.0; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
