# Installing Vellum

Vellum 1.0.0 ships as seven APKs. Install whichever apps you want; the launcher, Settings, Browser, Store, Keyboard and Vellum Apps work together, and Vellum Extras is completely optional.

| File | Package | What it is |
| --- | --- | --- |
| `vellum-launcher-1.0.0.apk` | `com.vellum.launcher` | Home screen, lock screen, Spotlight, Quick Access, settings provider, badge service |
| `vellum-settings-1.0.0.apk` | `com.vellum.settings` | Settings app |
| `vellum-browser-1.0.0.apk` | `com.vellum.browser` | Safari-style browser |
| `vellum-store-1.0.0.apk` | `com.vellum.store` | F-Droid-catalog app store |
| `vellum-keyboard-1.0.0.apk` | `com.vellum.keyboard` | Soft keyboard (IME) |
| `vellum-apps-1.0.0.apk` | `com.vellum.apps` | Notes, Calculator, Calendar, Compass |
| `vellum-extras-1.0.0.apk` | `com.vellum.extras` | Optional: Vellum Bird, Vellum Video, Weather |

## Requirements

- Android 8.0 (API 26) or newer. The project targets API 35.
- Android System WebView (present on virtually every Android device, required for Browser, Store details and Vellum Video).
- The release APKs are signed with the same project key. Because Vellum's companion apps talk to the launcher through a signature-protected provider, **install APKs that come from the same release**. Mixing a debug build with a release build breaks the shared settings link (the apps still run, using their local settings copy).
- Vellum is not a system app and does not need root. It cannot replace Android's lock screen, navigation bar or system UI; see [LIMITATIONS.md](LIMITATIONS.md).

## Install with adb

Download the APKs and `SHA256SUMS` from the [latest release](https://github.com/ManyFoldsPaper/vellum/releases/latest), verify the checksums, then:

```bash
sha256sum -c SHA256SUMS
adb install -r vellum-launcher-1.0.0.apk
adb install -r vellum-settings-1.0.0.apk
adb install -r vellum-browser-1.0.0.apk
adb install -r vellum-store-1.0.0.apk
adb install -r vellum-keyboard-1.0.0.apk
adb install -r vellum-apps-1.0.0.apk
adb install -r vellum-extras-1.0.0.apk   # optional
```

On Android 11+ `adb install` shows a confirmation stream on the device the first time; accept it. You can also copy the APKs to the device and open them with a file manager (allow "install unknown apps" for that file manager if prompted).

## First-run setup

1. **Choose Vellum as Home.** Press Home and pick **Vellum** as the launcher, or open Settings → Apps → Default apps → Home app. If you later want the stock launcher back, clear Vellum's default or pick another Home app in Android Settings.
2. **Settings.** Open the gear icon on the Home screen. Grant nothing you do not want: everything works without special permissions except the optional features listed below.
3. **Keyboard (optional).** Open **Vellum Keyboard** from the Home screen (or Settings → Keyboard) and tap **Enable keyboard**, then **Choose keyboard**. Android opens its own input-method screens; Vellum cannot toggle these for you. There is a test field on the same page.
4. **Quick Access permissions (optional).** Quick Access opens from a pull-down on the Home screen status bar. Wi-Fi, Bluetooth and flashlight use the real Android APIs; on Android versions that restrict direct toggling, Vellum opens Android's own panel rather than pretending the switch worked. Brightness and rotation lock need "Modify system settings", which the panel links to.
5. **Notification badges (optional).** Settings → About / Quick Access links to Notification access for Vellum; without it, badges simply never appear.
6. **Lock screen.** The Vellum lock screen is an overlay inside the launcher. Set a Vellum passcode in Settings → Lock Screen & Passcode if you want one (stored as a salted SHA-256 hash). Android's own lock remains the real device security.
7. **Store.** Open Vellum Store once while online so it can fetch the F-Droid index (around 19 MB compressed). Installing downloaded apps requires granting Vellum Store "install unknown apps" when Android asks.
8. **Extras (optional).** Open Vellum Extras for Vellum Bird, Vellum Video and Weather. It requests Internet only while you use those screens; there are no background services.

## Uninstalling

Every app is an ordinary Android package and can be uninstalled from Android Settings. Uninstalling the launcher removes the shared preferences and the settings provider; the companion apps keep working standalone with their local settings copy.
