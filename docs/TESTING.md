# Testing Vellum

Vellum is tested on **Waydroid** (LineageOS-based Android 13 / API 33, x86_64) in multi-window mode on a Linux/KDE host, at 1920×1040 and 225 dpi. We do not use the Android Emulator (AVD), and no physical device was available while building 1.0.0. **No compatibility with other devices or OS versions is claimed.**

## Build checks

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :app:assembleDebug :settings:assembleDebug :browser:assembleDebug \
          :store:assembleDebug :keyboard:assembleDebug :apps:assembleDebug \
          :extras:assembleDebug --console=plain
```

All seven modules compile and package successfully. Release builds (minification off) are also produced and verified with `apksigner verify`.

## Waydroid test setup

```bash
# Start the session (keep it alive in its own process; do not wrap in `timeout`)
setsid bash -c 'waydroid session start > /tmp/waydroid_session.log 2>&1' </dev/null >/dev/null 2>&1 &

# Multi-window mode: apps appear as normal KDE windows. Never use `waydroid show-full-ui`.
waydroid prop set persist.waydroid.multi_windows true

# Connect adb
adb connect 192.168.240.112:5555

# Install debug APKs
for apk in */build/outputs/apk/debug/*-debug.apk; do adb install -r "$apk"; done

# Open an app
adb shell am start -n com.vellum.launcher/.LauncherActivity
```

Screenshots: `adb exec-out screencap -p > shot.png`. Input events use virtual-display coordinates (`adb shell input tap x y`), so read them from a fresh full screenshot because freeform window positions change between launches.

### Waydroid quirks seen while testing

- Closing every Waydroid window can freeze the container; launching an app (`waydroid app launch <pkg>`) or restarting the container (`sudo waydroid container restart`) wakes it. `adb` then reports "No route to host" until the container has finished booting.
- Cold-starting a WebView app can take tens of seconds on Waydroid's software rendering and may show Android's "isn't responding" dialog; the app loads normally once dismissed.
- `adb shell input text` produces unexpected characters when the Vellum IME is the active input method in Waydroid's multi-window focus setup, while touch-typing on the on-screen keys inserts the correct letters. Hardware/injected key events are not handled by Vellum Keyboard's custom view; this is tracked as a known issue below.
- Waydroid has no magnetometer, which is useful for checking Compass's honest "No magnetometer detected" state.

## What was verified on-device (Waydroid, Android 13)

| Feature | Result |
| --- | --- |
| All seven debug APKs install and launch | ✅ observed |
| Lock screen renders (wallpaper, clock/date, charging, slider); slide-to-unlock reaches Home | ✅ observed |
| Home screen renders status bar, dock glass/reflections/labels, icons, shadows, page dots | ✅ observed |
| Built-in icons for Notes, Calculator, Calendar, Compass, Keyboard, Extras appear on Home | ✅ observed |
| Launcher opens apps by zooming into the tapped icon; return-from-app animation | ✅ implemented; launch path observed |
| Folder open spring animation and page-edge rubber band | ✅ implemented; compile-verified only |
| Calculator: entry, arithmetic (97 + 3 = 100), clear, operators | ✅ observed |
| Notes: list, new note, typing via on-screen keyboard, saved to list | ✅ observed |
| Calendar: month grid, today highlight, day panel, add-event prompt with typed title | ✅ observed (final save button step pending re-check after PC crash) |
| Compass: sensor listener and no-magnetometer state | ✅ implemented; final screenshot on Waydroid pending |
| Settings root, all pages navigation, push/pop slide transitions | ✅ root and navigation observed; animation compile-verified |
| Keyboard: enabling/choosing, on-screen touch typing ("qw" in test field), period styling | ✅ observed |
| Browser: start page, address/search field, loading real google.co.in results, steel-blue top/bottom bars, separate Google field, overscroll disabled | ✅ observed |
| Browser: address-bar text persists when focus leaves the field | ✅ fixed and observed |
| Store: loads real "Updating catalog…" state and tab/nav chrome on F-Droid catalog | ✅ opening/loading observed; full sync/install pending |
| Vellum Bird: renders procedural scene, plays, HUD score, best score | ✅ observed |
| Vellum Extras hub (game, video, weather entries) | ✅ implemented; final screenshot pending |
| Weather: live Open-Meteo geocoding + forecast | ✅ implemented; final on-device check pending |
| Vellum Video: Sepia Search API results and WebView playback page | ✅ implemented; final on-device check pending |

### Release APK check (Waydroid, Android 13)

- Downloaded all seven APKs and `SHA256SUMS` from the published `v1.0.0` GitHub Release; `sha256sum -c SHA256SUMS` passed for all seven.
- `apksigner verify --print-certs` reported the same certificate (SHA-256 `5434009a3d8eac8c6eac6bed3a60f7a621588bf55af3f13f1564ecbf4b92021c`) for every APK.
- Uninstalled the debug builds, installed the seven release APKs fresh, launched Vellum: lock screen rendered, slide-to-unlock reached Home, the built-in icons (Settings, Store, Notes, Calculator, Calendar, Compass, Keyboard, Extras, Browser) were present, and Settings displayed the launcher's live values through the signature-protected provider ("Droplets", "Gloss on", "Automatic", "On", "Not required", "Vellum Keyboard", "Google", "F-Droid catalog").
- The GitHub Actions CI (debug build of all seven modules) and Release workflows both completed successfully.

Columns marked "pending" in `PROJECT_STATUS.md` are not claimed as verified.

## What is compile-verified only

- Launcher: folder create/open/rename/delete, jiggle drag & drop, icon picker, icon/label overrides, Spotlight, Quick Access tiles/sliders/permission flows, passcode setup/entry/shake, auto-lock timeout, badge counts, rotation/tablet geometry changes, settings→launcher provider writes for every key.
- Settings: every sub-page interaction, wallpaper preset apply and custom image picker, backup/restore, root detection outcome.
- Browser: SSL error path, tab switching, bookmarks, history, downloads, file chooser.
- Store: completing the first F-Droid catalog sync (the index is ~19 MB compressed; host network during testing was slow), cache reuse, categories/search/top/updates, detail page, APK download + SHA-256 verification + PackageInstaller confirmation.
- Keyboard: AZERTY/QWERTZ, shift/caps, delete repeat, long-press paste, popups, landscape sizing, sound/haptics toggles, hardware key events (see limitations).
- Cross-app signature permission/provider access from the release-signed APKs.

## Reporting a test result

Please include the device model, Android version/ROM, display size and density, whether it was a physical device or Waydroid, what you did, and what you observed. Logcat excerpts are welcome.
