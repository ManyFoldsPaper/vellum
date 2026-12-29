# Vellum — Project Status

_Last updated: 2026-12-29 (v1.0.0 release)_

## At a glance

| Area | State |
| --- | --- |
| Build (debug) | ✅ All eight modules build: `:design`, `:app`, `:settings`, `:browser`, `:store`, `:keyboard`, `:apps`, `:extras` |
| Build (release, signed) | ✅ All seven APKs built with the project keystore (minification off, so release and debug share the same straightforward code paths), verified with `apksigner verify` |
| Documentation & community files | ✅ Complete |
| Launcher core | ✅ Implemented; lock screen, slide-to-unlock, Home, app-launch zoom, new built-in icons, dock shelf/reflections verified on Waydroid |
| Settings | ✅ Implemented; root page, grouped tables and navigation verified on Waydroid; push/pop slide transitions compile-verified |
| Browser | ✅ Implemented; real Google results load with steel-blue bars, separate Google field, address text persists on focus loss, overscroll flash disabled |
| Store | ✅ Implemented; full F-Droid catalog sync completed on Waydroid; real Featured / New & Updated rows with icons and versions; APK install pending pass |
| Keyboard | ✅ Implemented; period redesign verified on Waydroid; touch typing verified; hardware/injected key events not handled (known limitation) |
| Vellum Apps | ✅ Implemented; Calculator, Notes (save + list + reopen), Calendar (month grid, add-event prompt 2-step, saved event shown), Compass ("No magnetometer detected") verified on Waydroid |
| Vellum Extras | ✅ Implemented (optional APK); hub, live Weather (Open-Meteo), Vellum Video (Sepia Search "Music" → 24 results), Vellum Bird verified on Waydroid |
| Test environment | Waydroid — Android 13 (API 33), x86_64, 1920×1040 @ 225 dpi, multi-window mode, no Play services |
| Distribution | ✅ Public repo [ManyFoldsPaper/vellum](https://github.com/ManyFoldsPaper/vellum); CI and tagged Release workflows green; [v1.0.0 release](https://github.com/ManyFoldsPaper/vellum/releases/tag/v1.0.0) published by GitHub Actions with 7 signed APKs + `SHA256SUMS` (assets downloaded, checksums and certificate verified) |

Nothing in this table claims compatibility with devices or OS versions that were not tested. The only runtime target exercised is Waydroid on Android 13. Target/compile SDK is 35.

## Implemented modules

### Launcher (`:app`)
- App repository, virtual apps (Phone, Mail, iPod, Settings, Safari, Store, Keyboard, Notes, Calculator, Calendar, Compass, Extras), workspace JSON persistence, reconciliation (adds missing built-ins to existing workspaces unless hidden), hidden items, default dock/pages.
- Home screen Canvas view: pages, frosted-glass dock shelf with mirrored reflections and labels, pre-rendered blurred icon shadows, page dots, status bar integration, folders, page animation, rubber-band page bounce, jiggle/edit mode, drag & drop, icon picker, rename, hide/remove, uninstall intent, press dim state.
- Motion: app launch zooms into the tapped icon (240 ms) before opening; return-from-app ease-out on resume; folder open spring; Settings page push/pop slide transitions and iOS-style alert/prompt pop-in and action-sheet slide-up.
- Spotlight overlay and Quick Access activity.
- Lock overlay: system wallpaper/fallback, clock/date/charging, slide-to-unlock with shimmer knob, 4-digit passcode (salted SHA-256), timeout-aware auto-lock, battery receiver.
- Settings provider (signature permission), settings invalidation receiver, package-change receiver, badge listener service, optional root helpers.
- Launcher icon PNGs in all densities.

### Settings (`:settings`)
- Root list with live detail values; 11 pages (Wallpaper, Icons & Labels, Home Screen, Lock Screen & Passcode, Keyboard, Browser, Vellum Store, Root Access, Backup & Restore, About) as listed in [ARCHITECTURE.md](ARCHITECTURE.md).
- Wallpaper preview + 6 procedural presets + custom image; lock & passcode flows; home layout controls; backup/restore via SAF; root detection; About/licences.

### Browser (`:browser`)
- Start page, URL/search resolver, hardened WebView, error page, bookmarks/history overlay, tab grid, downloads, file chooser, share, menu, persisted session.
- Steel-blue top and bottom toolbars per the iOS 4 reference; white outline glyphs; address field + separate Google search field; address-bar text no longer disappears on focus loss; `OVER_SCROLL_NEVER` disables the Android 12+ stretch overscroll flash.
- TLS errors never bypassed (`MIXED_CONTENT_NEVER_ALLOW`, SSL handler cancels); file access, geolocation and popups disabled.

### Store (`:store`)
- F-Droid provider with streaming parser and compact gzip cache, cache-first repository, all five tabs, detail view, SHA-256 verified download + PackageInstaller session, updates list.

### Keyboard (`:keyboard`)
- Canvas IME in period style (slate pinstripe background, silver keys, number row, gray special keys, light space bar, popup keycaps), three Latin layouts, letters/numbers/symbols/emoji pages, popups, repeat delete, paste-on-hold, setup/test activity. No Internet permission.

### Vellum Apps (`:apps`)
- One APK, four launcher activities: **Notes** (local notes list + lined-paper editor), **Calculator** (immediate-execution arithmetic, orange operators, dark display), **Calendar** (month grid with today highlight and short title, day panel, two-step Add Event prompt: title → time), **Compass** (rotation-vector or accelerometer + magnetometer heading, explicit "No magnetometer detected" state).

### Vellum Extras (`:extras`, optional APK)
- Hub **ExtrasActivity**; **GameActivity** (Vellum Bird: original Flappy-style arcade game, procedural sky/clouds/skyline/bird/pipes, best score stored locally); **VideoActivity** (Sepia Search API search over PeerTube, cards with thumbnails/title/channel/duration/views, playback via each video's PeerTube page in WebView); **WeatherActivity** (Open-Meteo geocoding + forecast, current conditions and 6-day outlook, attribution shown).
- HTTPS only (`usesCleartextTraffic="false"`), no services/widgets/receivers/scheduled jobs.

## Verified on-device (Waydroid, Android 13)

| Check | Result |
| --- | --- |
| All seven debug APKs install and launch | ✅ observed |
| Lock screen renders (droplet wallpaper, clock/date, charging, shimmer knob) | ✅ observed (fresh screenshot) |
| Slide-to-unlock gesture reaches the Home screen | ✅ observed |
| Home screen renders status bar, dock shelf plus mirrored reflections and labels, icons with shadows, page dots | ✅ observed (fresh screenshot) |
| Built-in icons for Notes, Calculator, Calendar, Compass, Keyboard, Extras on the Home grid | ✅ observed |
| Compass opens from its icon; dial renders; reports "No magnetometer detected" with explanation | ✅ observed (fresh screenshot) |
| Notes: list, new note, typing with the Vellum keyboard on-screen keys, save ("Groceries"), list row and reopen | ✅ observed |
| Calculator: renders; arithmetic verified in an earlier pass (97 + 3 = 100) | ✅ observed |
| Calendar: "December" title fits between arrows; month grid, today highlight, day panel | ✅ observed (fresh screenshot) |
| Calendar Add Event: tap + → "New Event" prompt → typed "Meeting" via on-screen keys → Next → "Event Time" (09:00) → Add → event "09:00 Meeting" listed on the day panel | ✅ observed |
| Settings root renders grouped table with live values ("Droplets", "Gloss on", "Automatic", "On", "Not required", "Vellum Keyboard", "Google", "F-Droid catalog") | ✅ observed (fresh screenshot) |
| Browser: opens from dock Safari; real google search page for "ty" loads; steel-blue top/bottom bars; address field text persists ("google.com/search?q=ty&…"); separate Google field; no stretch overscroll | ✅ observed (fresh screenshot) |
| Store: fetches the real F-Droid index ("Updating catalog… 13% → 62% → complete"), renders Featured hero (Holidayz) and New & Updated rows with real icons, names, versions and sizes (Cyclic Alarms v2.7, Kvaesitso, FluxNews, DejaVu) | ✅ observed; sync completed (fresh screenshot) |
| Keyboard: setup page renders enable/choose rows, switches and layout; period key styling; touch typing ("Meeting", "Groceries") inserts correct letters; suggestion strip shown | ✅ observed |
| Vellum Extras hub renders three rows (Vellum Bird, Vellum Video, Weather) and the note about no background services | ✅ observed |
| Weather: live Open-Meteo result for London — 11°, Clear, H 12° / L 7°, humidity 79%, wind 16 km/h, 6-day forecast, attribution footer | ✅ observed (fresh screenshot) |
| Vellum Video: home page and "Music" chip → 24 results from Sepia Search with thumbnails, titles, channels, duration and views | ✅ observed (fresh screenshot) |
| Vellum Bird: renders procedural scene, plays, HUD score, best score | ✅ observed in an earlier pass (not re-captured after PC restart) |
| Signed release APKs | ✅ built locally and by the GitHub Actions Release workflow; `apksigner verify` passed for all seven |
| Release APKs from the GitHub Release | ✅ downloaded from the published release, `sha256sum -c SHA256SUMS` OK, all seven carry certificate SHA-256 `5434009a…`; all uninstalled cleanly and the seven **release-signed** APKs installed fresh on Waydroid |
| Release launcher fresh install | ✅ lock screen renders, slide-to-unlock reaches Home, reconcile populated the built-in icons (Notes, Calculator, Calendar, Compass, Keyboard, Extras, Store, Browser) plus dock |
| Release Settings ↔ launcher provider (signature parity) | ✅ on the fresh release install, Settings shows the launcher's values ("Droplets", "Gloss on", "Automatic", "On", "Not required", "Vellum Keyboard", "Google", "F-Droid catalog"), confirming the signature-protected provider works across the release APKs |

## Not yet verified on-device (code complete, compile-verified only)

- Launcher: folder create/open/rename/delete, jiggle drag & drop, icon picker, icon/label overrides, Spotlight, Quick Access tiles/sliders/permission flows, passcode setup/entry/shake, auto-lock timeout, badge counts, rotation/tablet geometry changes, page-edge rubber band, return-from-app animation (only launch path observed).
- Settings: every sub-page interaction, provider write round-trip into the launcher, wallpaper preset apply + custom image picker, passcode change/disable, backup/restore/reset, root detection outcome, companion app launches, push/pop slide transitions (compile-verified).
- Browser: SSL error path, tab switching, bookmarks/history overlays, downloads, file chooser, editing the address bar end-to-end (focus-loss persistence was fixed and observed).
- Store: category/search/top/updates tab interactions, app detail page, screenshot loading, APK download + SHA-256 verification + PackageInstaller confirmation.
- Keyboard: AZERTY/QWERTZ switching, shift/caps toggles, delete repeat, long-press paste/popups, landscape sizing, setup switches.
- Vellum Apps: Compass with a real magnetometer (none on Waydroid), Calendar event deletion/persistence beyond the current install, Notes editing existing notes.
- Extras: Vellum Bird on the final build, Vellum Video tapping a result to play it on the host PeerTube instance.

## Known issues / notes found during testing

- **Vellum Keyboard and hardware/injected key events.** The custom keyboard `View` handles touch only; `adb shell input text` (injected hardware key events) with Vellum as the active IME produced garbled input, while touch-typing inserts the correct letters. Physical/Bluetooth keyboards may not work correctly with Vellum Keyboard; switch to another IME for those. Documented in [docs/LIMITATIONS.md](docs/LIMITATIONS.md).
- **Waydroid WebView cold start.** First launch of Browser or Vellum Video on software-rendered Waydroid can take 20–30 s and trigger Android's "isn't responding" dialog; choosing Wait lets it finish and render. Environment performance characteristic, not an app crash. In one run the Extras process kept ANR-ing after a chip search until the process was force-stopped and Video relaunched, after which the same search worked.
- **Notes editor while typing.** On Waydroid the single typed line was not painted in the editor while the IME window was up, but it saved and displayed correctly in the list and on reopening. Likely a Waydroid freeform/IME redraw quirk; not reproduced on other devices because none was available.
- **Waydroid multi-window.** The container freezes when no app window is focused/after idle and needs `waydroid app launch <pkg>` (or a container restart) to wake; after a host crash/restart, expect a "System UI isn't responding" dialog for the first minute. Freeform window positions change between launches, and the Android desktop (Launcher3) is the backdrop behind Vellum's freeform window. `adb shell run-as` fails on Waydroid (`setegid` not permitted).
- **Waydroid network on a cold boot** can report "No route to host" for a few minutes while the container boots; `adb shell` may return empty until `sys.boot_completed` is `1` and the container is unfrozen.
- Store first sync depends on network speed to `f-droid.org` (~19 MB compressed index). On the test link it reached 100% in about one minute and the catalog is fully browsable.
- Waydroid status bar/battery readings come from the container (e.g. "Charging 85%"); real reported system state.
- Android's 3-button navigation bar is visible in Vellum screens on Waydroid; Vellum does not hide system navigation.
- The stock LineageOS "Browser" app (org.lineageos.jelly) is a separate preinstalled app that can appear on the Home grid as an installed app; Vellum's browser is the "Safari" dock icon (package `com.vellum.browser`).

## Test environment

- Host: Linux (KDE Plasma, Wayland), JDK 17 at `/home/rayyan/AITOOLS/android/jdk`, Android SDK at `/home/rayyan/AITOOLS/android/sdk`.
- Device: Waydroid (`MAINLINE`, Android 13 / API 33), 1920×1040 @ 225 dpi, multi-window mode, connected via `adb connect 192.168.240.112:5555`.
- AVD/emulator is **not** used (crashes the host computer).
- No physical Android device was available for testing.

## Release checklist

- [x] Decide licence (GPL-3.0) and third-party notices.
- [x] Build all seven release APKs with the project keystore; verify with `apksigner verify`.
- [x] Stage APKs with versioned names and generate `SHA256SUMS`.
- [x] Add CI (debug) and Release (tag) GitHub Actions workflows; configure signing secrets (`VELLUM_KEYSTORE_BASE64`, `VELLUM_STORE_PASSWORD`).
- [x] Create public GitHub repository `ManyFoldsPaper/vellum`, push `main` (188 files, commit `34f0b2a`; workflow fix in `043e9f7`).
- [x] Tag `v1.0.0` and publish release with APKs, checksums and release notes (published by the Release workflow, run 52462867847, conclusion success).
- [x] Verify assets download from the release page (`gh release download v1.0.0`), `sha256sum -c` OK, `apksigner` certificate identical across all seven, and fresh-install smoke test of the release APKs on Waydroid.
- [x] Update this status file with final results.

> Note: the local `dist/` APKs and the CI-built release APKs are the same source and signing key but not byte-identical (ZIP timestamps), so their `SHA256SUMS` differ. Use the `SHA256SUMS` attached to the GitHub Release for the published files.

## Next actions (if work continues)

1. Interact with the remaining unverified flows on Waydroid (folders, Spotlight, Quick Access, passcode, Settings writes, Store install, tab/bookmark/history UI) and fix anything found.
2. Add hardware key-event handling to Vellum Keyboard (`onKeyDown`/IME key mapping) and re-test with `adb shell input text`.
3. Test on one or more physical Android devices across API 26–35 and fill in the verification table.
4. Add lightweight instrumentation/screenshot tests for core math (Calculator) and Calendar date logic.
