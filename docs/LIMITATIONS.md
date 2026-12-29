# Known limitations

Vellum is a fan-made, non-privileged Android app suite. Some things in iOS 4 are system-level on iPhone and cannot be reproduced exactly on Android without root or a custom ROM. Those limits are listed here honestly, alongside the features that are deliberately not included.

## System-level limits

- **Lock screen is an overlay, not the system keyguard.** Vellum's lock screen runs inside the launcher. It appears when the Vellum launcher is foregrounded or resumed after screen-off, and when you use its Lock tile. Android's own PIN/pattern/biometric lock still protects the device at boot and whenever Android shows its keyguard. Vellum cannot replace or disable the system keyguard. The Vellum passcode is a convenience layer (salted SHA-256 hash in private preferences).
- **Navigation bar and status bar.** Vellum draws its own in-app status bar and navigation bars, but Android's own status bar, navigation buttons (3-button or gesture pill) remain above the app. Vellum does not hide or replace them.
- **Default browser.** Android does not allow an app to set itself as the system browser without implementing the full `WebView`-based browser role; Vellum Browser is not a registered system browser and does not handle other apps' links unless you open them in it.
- **Home replacement.** Vellum can be set as the Home app, but Android's Recents/Overview screen, notifications shade, quick settings and lock screen remain Android's.
- **Quick Access.** Toggling Wi-Fi, Bluetooth or flashlight directly is restricted on modern Android for non-system apps. Where a direct call is denied, Vellum opens Android's own panel or reports the failure; it never claims a switch changed when it did not. Brightness and rotation lock need the "Modify system settings" permission.
- **Badges.** Notification counts need Notification access granted to Vellum. Without it, no badges appear.
- **Root.** Root features are optional, off by default, and show an honest "not available" state when `su` is missing.
- **No widgets, live wallpapers API, or notification-center replacement.**

## App-specific limits

- **Store.** Uses only the public F-Droid catalog. F-Droid publishes no star ratings or reviews, so none are shown. Play Store apps are not available and Google Play protections are never bypassed. Downloads are limited to the configured F-Droid repository and verified against its index hash; installation always goes through Android's own package installer and needs "install unknown apps" permission. First sync can take a while on slow connections (~19 MB compressed index).
- **Browser.** Built on Android System WebView, so rendering, media support and JavaScript behaviour depend on the installed WebView/Chromium version. It blocks mixed content, file access, geolocation and popups; SSL errors are never bypassed. Android 12+'s stretch overscroll glow is disabled via `overScrollMode`.
- **Keyboard.** Vellum Keyboard's keys are drawn on a Canvas and handle touch/pointer events itself. Touch typing works, but **hardware key events / `adb shell input text` injected key events are not handled by the custom view** (the view does not override `onKeyDown` to route physical keys through the IME), so in Waydroid's multi-window setup injected text can arrive garbled. A physical Bluetooth keyboard may therefore not work as expected with Vellum Keyboard; switch to another IME for hardware keyboards. This is a known bug for a future release.
- **Vellum Apps.**
  - Notes are plain text, stored locally; there is no cloud sync, formatting or export UI beyond what Android's backup provides.
  - Calculator uses immediate-execution arithmetic (no operator precedence).
  - Calendar shows a month grid with local events; there is no sync with Google Calendar, reminders or recurring events.
  - Compass needs a magnetometer (and ideally a rotation-vector or accelerometer). Devices without a magnetometer — including Waydroid — show **"No magnetometer detected"** rather than a fabricated heading. Accuracy near metal or magnetic cases is naturally affected.
- **Vellum Extras.**
  - Vellum Bird is an original Flappy-style game with original procedural art; it is not a clone of any existing game's assets or code.
  - Vellum Video searches only PeerTube via the public Sepia Search API and loads videos in a WebView. Content is hosted by third-party PeerTube instances; availability and playback depend on those instances and WebView codec support.
  - Weather depends on the free Open-Meteo API (no key). It needs network access; when offline or when a city is not found it shows an error rather than stale fake data. Forecast data is provided under CC BY 4.0.
- **Extras package.** Kept in a separate optional APK so it adds nothing to the launcher's memory or idle cost. It has no services, widgets, receivers or scheduled jobs.

## Platform and testing limits

- **Only Waydroid (Android 13, API 33, x86_64) was available for on-device testing**; no physical phone/tablet was tested. `minSdk` is 26 and target/compile SDK is 35, but behaviour on Android 8–12 and 14–15 is compile-verified only. Please report issues with your device and OS version.
- Waydroid's software-rendered WebView cold start can take 20–30 seconds and trigger Android's "isn't responding" dialog on the first launch of Browser or Video. This is an environment performance characteristic, not seen as an app crash; the page renders once the WebView initialises.
- Waydroid's multi-window container can freeze when all windows are closed and needs a container restart. Freeform window positions vary between launches.
- No automated instrumentation tests are included; verification is manual (screenshots and adb input) plus compile/signature checks. See [TESTING.md](TESTING.md).
- Only landscape/tablet-style layout at 1920×1040, 225 dpi was exercised.

## Licensing and trademark

- Vellum is not affiliated with, endorsed by or sponsored by Apple Inc. Apple, iPhone, iPad, iPod touch, Safari and App Store are trademarks of Apple Inc. No Apple code, images, fonts, sounds or other assets are included; iOS 4 screenshots were used only as visual inspiration.
- NewPipe and Aurora Store were consulted only as high-level architectural references; no code or assets were copied. Vellum does not bypass Google Play protections.
- Vellum is licensed GPL-3.0-or-later. See [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
