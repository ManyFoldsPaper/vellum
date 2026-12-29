# Vellum user guide

Vellum recreates the feel of a 2010-era iOS 4 device on modern Android, using original artwork and code.

## Launcher

- **Home screen.** Swipe left/right between pages; the dots above the dock show where you are. Pages rubber-band at the ends.
- **Icons and dock.** Tap to open. Apps launch by zooming into the tapped icon; returning from an app plays a soft ease-out. The dock sits on a frosted glass shelf with mirrored reflections and labels.
- **Jiggle mode.** Long-press an icon (or Settings → Home Screen) to enter edit mode: drag to rearrange, drag onto another icon to create a folder, tap the × to remove/hide, or tap an icon to rename / change icon. Press Home or Back to leave edit mode.
- **Folders.** Tap a folder to spring it open; inside, tap an app to launch it or an icon to rename/remove. Drag icons into or out of a folder in edit mode.
- **Spotlight.** Pull down on the Home screen (or press the search gesture/Home again from page one) to search apps and shortcuts. Tap a result to launch it.
- **Quick Access.** Pull down from the status bar area to open the panel: Wi-Fi, Bluetooth, rotation lock, brightness, flashlight, volume, lock and Settings. Sliders act immediately. Actions Android denies are reported as failures or defer to Android's own panel; nothing is faked.
- **Lock screen.** When enabled in Settings, locking (screen off, or the Quick Access lock tile) shows the Vellum lock overlay with clock, date and slide-to-unlock knob. Swipe the knob left-to-right to unlock. If a Vellum passcode is set, the keypad follows; a wrong code shakes.
- **Badges.** With notification access granted, app icons show the number of active notifications.

## Settings

- **Wallpaper.** Six original procedural presets with live preview, plus "Choose image…" for your own picture. Applying sets the real Android wallpaper.
- **Icons & Labels.** Toggle gloss, labels and home icon size.
- **Home Screen.** Tablet layout, page animation, jiggle/edit mode, restore hidden items, reset layout.
- **Lock Screen & Passcode.** Enable Vellum lock screen, set/change/disable the 4-digit passcode, auto-lock timeout and status-bar clock.
- **Keyboard.** Enable/choose the Vellum keyboard and open its setup page.
- **Browser.** Default search engine (Google, DuckDuckGo, Bing, Brave).
- **Vellum Store.** Wi-Fi-only sync preference.
- **Root Access.** Shows whether `su` is available. Root is never required and nothing runs as root automatically.
- **Backup & Restore.** Export/import a JSON file with appearance, layout, lock, keyboard, browser and store preferences via Android's file picker. The passcode hash and browsing history are not exported.
- **About.** Version, provider status, licences and this project's source link.

Pages push in from the right and pop back to the left, matching period Settings.

## Browser

- The top bar holds the glossy address field, a separate Google search field and the reload button. Tap the address field to edit; **Clear**, **Cancel** and **Go** appear. Your text stays put when the field loses focus.
- The bottom bar has back, forward, share, bookmarks (star), tabs and a menu (new tab, history, downloads, settings).
- Up to eight tabs; the tab button shows the card grid.
- Start page shows bookmarks and recent history.
- Security: TLS certificate errors are cancelled and never bypassed; mixed content is blocked; file access, geolocation and popups are off. Downloads go through Android's DownloadManager.
- Android 12+ stretch overscroll is disabled so scrolling never flashes the system white glow.

## Store

- Reads the public **F-Droid** index. Tabs: Featured, Categories, Top, Search, Updates.
- First launch fetches the index (~19 MB compressed); it is parsed as a stream and cached compactly on-device for offline browsing (refreshed after 24 h).
- App pages show the real icon, screenshots, description, version, size, licence, categories and permissions from F-Droid. No ratings are shown because F-Droid publishes none.
- **Install / Update** downloads the APK from the configured repository, checks its SHA-256 against the index while streaming, and commits it through Android's package installer. You will see Android's own install confirmation. Unknown-sources permission is requested through Android's settings screen.

## Keyboard

- Enable and choose it from the Vellum Keyboard app or Settings → Keyboard; Android's own input-method screens do the actual switching.
- Layouts: QWERTY, AZERTY, QWERTZ. Shift single tap, caps lock double tap. 123 opens numbers; `#+=` opens symbols; emoji page available.
- Delete repeats while held; long-press space pastes from the clipboard; long-press a letter shows its popup keycap.
- Sound, haptics and popups can be toggled. No Internet permission, no keystroke logging.

## Vellum Apps

One lightweight app package with four launchers, each appearing as its own icon on the Home screen:

- **Notes.** Yellow-pad notes with title/body list and editor, saved locally.
- **Calculator.** Immediate-execution four-function calculator with clear, sign, percent, decimal and large display.
- **Calendar.** Month grid with today highlighted, ‹ › month navigation (the title drops the year in the current year so it fits between the arrows), a day panel and **+** to add a local event (title, optional time, save). Events are stored on-device.
- **Compass.** Uses the rotation-vector sensor when present, otherwise accelerometer + magnetometer, and shows heading, cardinal direction and a rotating dial. On devices without a magnetometer it says **"No magnetometer detected"** instead of faking a heading.

## Vellum Extras (optional APK)

- **Vellum Bird.** Original Flappy-style arcade game: tap/click to flap, avoid pipes, score rises as you pass them, best score kept locally. All art is original procedural drawing (sky, clouds, city skyline, bird, pipes); no assets or code from any existing game.
- **Vellum Video.** Search PeerTube through the public Sepia Search API and watch results in a WebView. Results come from the fediverse; Vellum hosts nothing.
- **Weather.** Type a city; the app resolves it with Open-Meteo geocoding and shows current conditions plus a multi-day forecast from Open-Meteo. No API key. Attribution "Weather data by Open-Meteo.com (CC BY 4.0)" is shown. Requires network; errors are shown honestly.

## Tips

- All visual assets are drawn at runtime, so the suite is tiny and crisp at any density.
- If a companion app cannot reach the launcher's settings provider (for example because it was installed from a different signing key), it falls back to its own local copy of settings.
