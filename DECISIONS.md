# Design & Engineering Decisions

Records of the significant choices made while building Vellum, with the reasoning and the trade-offs accepted. Format: **Decision — Why — Consequence**.

## D1. Pure Android framework, no AndroidX/Compose/Material
- **Decision:** Build every screen with framework `View`s, custom `Canvas` drawing and `Activity`s. Only runtime dependency is `kotlin-stdlib`.
- **Why:** The visual target is pixel-styled iOS 4 chrome that Material/Compose fight against; avoiding AndroidX keeps APKs tiny (≈1–1.5 MB), removes transitive libraries, and gives complete control over drawing and touch.
- **Consequence:** No `RecyclerView`, `Fragment`, `ViewModel`, `ActivityResultContracts`, `FileProvider`, `BiometricPrompt` etc. We use custom scrolling Canvas views, `ScrollView`, `startActivityForResult`, and direct `PackageInstaller`/`ContentResolver` APIs. Min SDK is 26, so every API used has a runtime check or is guarded.

## D2. Multi-module split, single signing key
- **Decision:** `:design` (library) + `:app`, `:settings`, `:browser`, `:store`, `:keyboard`, `:apps`, `:extras` (apps).
- **Why:** Companion apps remain installable/usable separately while sharing the visual system and the settings provider. Separate apps also mean a crash or memory pressure in the browser/store doesn't take down the Home screen.
- **Consequence:** Cross-app settings need a formal IPC (see D3), package visibility rules must be declared (`<queries>`), and all seven APKs must be signed with the same key for the signature permission and provider access. Extras lives in its own APK (D20) so optional features never inflate the core suite.

## D3. Settings ownership via signature-protected ContentProvider
- **Decision:** The launcher owns `SharedPreferences("vellum_prefs")`. It exports a `ContentProvider` (`com.vellum.launcher.settings`) guarded by `com.vellum.permission.SETTINGS` (`signature`) with two `call()` methods: `getAll` and `put`. Writes broadcast `com.vellum.SETTINGS_CHANGED` inside the launcher process. Companion apps use `SettingsClient` with a local `vellum_local_prefs` fallback.
- **Why:** Avoids deprecated `sharedUserId` and unreliable multi-process `SharedPreferences`. Signed permission ensures only Vellum-signed apps can read or write settings. Local fallback keeps each companion app functional standalone (e.g., someone installs only the browser or keyboard).
- **Consequence:** If the user installs a companion app signed with a different key, it can't reach the provider and silently falls back to local prefs — documented. The provider is `exported=true` because Android requires it for cross-app access; protection is the signature permission. `SettingsClient` caches snapshots for 1.5 s and invalidates on every write; companion apps re-read on resume.

## D4. Original procedural assets only
- **Decision:** Built-in icons, glyphs, wallpapers, keycaps, switches and dialog chrome are drawn in code at runtime. No Apple artwork, fonts, sounds or extracted assets are included. Launcher icons are generated as PNGs by `tools/gen_app_icons.py`.
- **Why:** Legal safety and a single consistent rendering pipeline that auto-scales to any density. The user explicitly required original or legally reusable assets.
- **Consequence:** Icons may differ slightly from the originals in details; all six wallpapers are original compositions "inspired by" period styles. The AOSP/Android "Roboto"/sans-serif and `serif` system fonts are used (Apache-2.0), never Apple fonts.

## D5. Lock screen is a launcher overlay, not a keyguard replacement
- **Decision:** `LockView` lives inside `LauncherActivity` as a full-screen overlay. It locks on first launch (if enabled), on `ACTION_SCREEN_OFF` (immediately or after the configured interval), and via Quick Access. Slide-to-unlock then optional 4-digit passcode. Android's own keyguard is left fully functional.
- **Why:** A third-party app cannot safely replace the system keyguard without root/hacky device-admin exploits; disabling it would weaken real security and break on most devices. The requirement says to implement the closest safe alternative and document the limitation.
- **Consequence:** On boot or after leaving Vellum, Android's own PIN/pattern/biometric prompt still appears. Vellum's lock only protects the launcher surface. `LockView` reads `Passcode` hashes from launcher prefs; companion apps can verify a passcode through `Passcode.verifyClient`, but only the launcher can enable/clear it. `LOCK_TIMEOUT` is implemented as "if you return before this time after screen-off, skip the lock" — honest and simple.
- **Passcode storage:** salted SHA-256 (16-byte random salt, hex) with no plaintext retained. A 4-digit code is trivially brute-forceable if someone can read app-private storage on a rooted device; this is documented and is the reason it's only an optional convenience lock.

## D6. Quick Access in iOS 4 visual language, honest controls
- **Decision:** Because iOS 4 predates Control Center, design a dark glossy pull-up-style panel opened from the status bar area / a Home gesture, with Wi‑Fi, Bluetooth, Rotation Lock, Brightness, Flashlight, Volume, Lock and Settings tiles plus brightness/volume sliders.
- **Why:** The user asked for Quick Access in period visual language and not to fake denied operations.
- **Consequence (Android 13 realities):**
  - Wi‑Fi: direct `setWifiEnabled` is not allowed for third-party apps on API 29+; tapping opens Android's own Internet/Wi‑Fi panel (`Settings.Panel.ACTION_INTERNET_CONNECTIVITY` / Wi‑Fi) and the UI says so honestly. If that panel intent is unavailable, it opens Wi‑Fi settings.
  - Bluetooth: on API 33+ enabling/disabling requires the system panel (`ACTION_BLUETOOTH` / `BluetoothAdapter.ACTION_REQUEST_ENABLE`), and `BLUETOOTH_CONNECT` is requested at runtime; tapping opens the system dialog/panel or settings.
  - Rotation lock and auto-brightness/brightness writes require `WRITE_SETTINGS` (`Settings.System.canWrite`); if missing, the app opens `ACTION_MANAGE_WRITE_SETTINGS` and does not pretend the change happened.
  - Flashlight uses `CameraManager.setTorchMode` with the `CAMERA` runtime permission requested in-place; failures show a toast.
  - Volume uses `AudioManager` (real change).
  - Lock sends `EXTRA_LOCK` to the launcher to show `LockView` immediately.
  - Settings opens Vellum Settings (`com.vellum.settings`), falling back to system Settings with a toast if not installed.

## D7. Store data source: public F-Droid index, streaming + compact cache
- **Decision:** Use `{repo}/index-v1.jar` from `https://f-droid.org/repo` as the only app source. Download the jar, stream `index-v1.json` with `JsonReader`, keep only needed fields, and cache a compact gzip catalog; refresh after 24 h or on Refresh. Verify downloaded APK SHA-256 against the index; install through `PackageInstaller` (full-install session) with user confirmation handled by Android.
- **Why:** Google Play has no public install API for third-party stores; Aurora Store was examined only as architectural research, never copied or used to bypass Play protections. F-Droid is a public, signed, redistributable catalog with real APKs and hashes. The full index is ~82 MB JSON, so loading it into `JSONObject` would risk OOM on low-RAM devices — streaming is required.
- **Consequence:** No ratings (index has none), no editorial "featured" data (Featured tab builds real sections: recently updated, deterministic hero, categories). App availability depends on F-Droid and network. Third-party repositories may work if they use the same index schema, but are untested. Wi‑Fi-only defers sync on metered networks. Unknown-sources permission is requested via Android settings and the user may need to tap Install again after granting.
- **Version choice:** Latest package = highest `versionCode` (using `suggestedVersionCode` when present and found in the package list). Update detection compares installed `longVersionCode`.

## D8. Store APK installation via PackageInstaller, no FileProvider
- **Decision:** Stream the downloaded APK into a `PackageInstaller.Session`, commit with a mutable `PendingIntent` to a non-exported `InstallResultReceiver`, and reconcile with `SessionCallback`.
- **Why:** Avoids FileProvider/AndroidX and `ACTION_VIEW` file URIs; the system always shows its own install confirmation, preserving user consent. SHA-256 is computed while writing and checked before opening the session.
- **Consequence:** User taps Install, grants unknown-source permission if asked, returns and taps Install again. The app only reports success when Android reports `STATUS_SUCCESS`.

## D9. Browser: system WebView, strict TLS, lightweight tabs
- **Decision:** One reused `WebView`; other tabs store URL/title/back-forward stacks and reload when selected. Never call `handler.proceed()` on SSL errors; show an in-app period error page with Retry. Disable mixed content, file access, geolocation, popups. Download via `DownloadManager` into the app's external Downloads folder. File chooser through `ACTION_GET_CONTENT`.
- **Why:** System WebView is the only sensible engine without shipping Chromium; reusing one WebView drastically reduces memory on low-RAM devices; refusing SSL bypass is a hard security requirement.
- **Consequence:** Tab switching doesn't preserve form/scroll state or per-tab WebView history, javascript `window.open` popups are declined, and pages relying on mixed content may render partially. A dark "Start Page" provides bookmarks/history when no URL is loaded. `BROWSER_HOME` is loaded for the first tab of a fresh session.

## D10. Keyboard: custom IME view, privacy by construction
- **Decision:** Draw the entire keyboard in a custom `View` returned from `InputMethodService.onCreateInputView()`; no fullscreen extract mode; commit on touch-up if the finger is still over the same key; long-press space pastes clipboard; no Internet permission, no keystroke logs.
- **Why:** Full visual control (iOS 4-style glossy keys) and privacy. The IME needs no network to function.
- **Consequence:** No gesture typing, no long-press alt symbols on letter keys, no key preview magnification beyond the popup letter. Emoji come from the system emoji font. Layout support covers Latin QWERTY/AZERTY/QWERTZ only. The keyboard view handles touch/pointer events only: injected/hardware key events are not routed through it, so external keyboards may not work with Vellum Keyboard (documented limitation; prioritized after 1.0.0). `showInputMethodPicker()` from a normal activity may be restricted on newer Android versions; setup falls back to the system input-method settings screen.

## D11. Badges via NotificationListenerService
- **Decision:** `BadgeService` counts active notifications per package, skipping group summaries and ongoing notifications, and broadcasts updates. If notification access isn't granted, the badge map is simply empty (no badges).
- **Why:** There is no public API to query unread counts of arbitrary apps; the notification listener is the standard safe mechanism. Skipping ongoing/group notifications approximates unread counts without false positives.
- **Consequence:** Badges reflect currently posted notifications, not persistent app badges (e.g., cleared notifications reduce the count). Requires the user to grant Notification access; the launcher works fully without it. The service is exported with `BIND_NOTIFICATION_LISTENER_SERVICE` as required by Android.

## D12. Workspace persistence as JSON in settings
- **Decision:** Store home pages, dock, folders, hidden items, icon overrides and labels as JSON strings in the launcher's prefs. Reconcile with installed apps on package changes and on settings refresh.
- **Why:** Simple atomic snapshots, easy backup/restore (allow-listed keys), and no database dependency.
- **Consequence:** Large app sets mean rewriting one JSON string (small, < a few hundred KB). Removing an app from the launcher hides it; uninstalling removes it and cleans folders. Reconciliation handles installed/uninstalled packages and new default apps.

## D13. Backup/restore via Storage Access Framework
- **Decision:** Use `ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT` and plain JSON; no storage permissions. Validate structure, types, JSON sub-objects, and cap files at 2 MB.
- **Why:** Works on API 26+ without permissions, lets users store backups anywhere (including cloud providers), and keeps the format inspectable.
- **Consequence:** Restore only accepts files with `"app":"vellum"` and skips invalid values. Backup intentionally excludes app data, history, catalog cache, installed apps and APKs. Passcode salt+hash are included so a restored backup preserves the passcode (documented).

## D14. Waydroid for device testing (no AVD)
- **Decision:** Test on the user's **Waydroid** container (Android 13 / API 33, x86_64, 1920×1040 @ 225 dpi) over adb; never run the Android Emulator/AVD because it crashed the host in earlier use. Run Waydroid in multi-window mode so each app is a normal KDE window.
- **Why:** User environment constraint and better desktop integration.
- **Consequence:** Test device is Android 13, not 15 (targetSdk 35), and has no Google Play services. Some API-35-specific behaviors cannot be verified here; Waydroid freezes the container when no app window is open and needs `waydroid app launch <pkg>` (or opening a window) to wake. Validation status per feature is tracked in PROJECT_STATUS.md and docs/TESTING.md.
- **adb connection:** `adb connect <waydroid container ip>:5555` (usually `192.168.240.112:5555`, shown by `waydroid status` / `ip neigh show dev waydroid0`).

## D15. Signing & release process
- **Decision:** Release APKs are signed with a project keystore at `keystore/vellum.jks`, which is **git-ignored**. Local builds read `VELLUM_STORE_PASSWORD` (falling back to the historical development default). GitHub Actions decodes `VELLUM_KEYSTORE_BASE64` and uses `VELLUM_STORE_PASSWORD` secrets for tag releases; PR/push CI builds debug APKs only. Tags `v*` trigger a GitHub Release with the seven APKs and `SHA256SUMS`.
- **Why:** Never commit private keys; CI can reproduce signed releases; users building from source can use their own keystore.
- **Consequence:** Contributors without the project key can build debug APKs or sign with their own key (all application modules must use the same key for settings sync). The default development password in `build.gradle` is not a secret and must not be used for a production identity; rotate the keystore and GitHub secrets if the release key is ever compromised. GitHub Releases produced locally and by CI are byte-different in signature only if keys differ; the documented releases use the project key.

## D16. Root is optional and never required
- **Decision:** No root requirement; `RootUtil`/`RootIntegration` only detect `su` and provide limited optional appops helpers. Settings shows detection status and an opt-in preference; it never claims to grant root, modify system partitions or hide root.
- **Why:** Most users don't have root; faking root features would be dishonest. The user asked not to report denied operations as successful.
- **Consequence:** On non-rooted devices everything works through public APIs. On rooted devices detection may prompt the root manager; denial is reported as "Denied".

## D17. English-only, GPL-3.0, no telemetry
- **Decision:** UI strings are English; project licence GPL-3.0; zero analytics/telemetry; network only in Browser (pages/search), Store (catalog/APK/icons/screenshots), Vellum Video (Sepia Search API and the PeerTube page you open) and Weather (Open-Meteo geocoding and forecast).
- **Why:** Matches the scope of v1.0.0, keeps the project open, and minimizes privacy surface. Third-party notices (Kotlin stdlib Apache-2.0, Android SDK/AOSP components, F-Droid data, PeerTube/Sepia Search, Open-Meteo CC BY 4.0) are listed in THIRD_PARTY_NOTICES.md.
- **Consequence:** Adding translations later requires externalizing hard-coded canvas strings (many are drawn directly, not from resources).

## D18. Tablet/landscape layout
- **Decision:** Detect tablet by smallest width ≥ 600dp, with manual "Phone"/"Tablet" override. iPad-era grid: portrait 4×5, landscape 5×4, dock up to 6 icons. Phones: 4 columns, dock 4. Settings and other apps use scale based on the smaller dimension, with a max-width grouped table column.
- **Why:** Waydroid desktop window is tablet-sized (1920×1040) and the design brief called for iPad-style support.
- **Consequence:** Landscape phones use the phone grid with adjusted rows; rotation is handled via `configChanges` and re-layout in `onSizeChanged`/`onConfigurationChanged` rather than activity recreation.


## D19. Companion apps split: one APK with four activities (`:apps`)
- **Decision:** Put Notes, Calculator, Calendar and Compass in one small APK (`com.vellum.apps`) with four exported launcher activities, each declaring its own label and icon, instead of four separate APKs/packages.
- **Why:** They share the design system and are each only a few hundred lines; one APK keeps install, update and release plumbing simple while every app still gets its own icon, label and recents entry. A single package also avoids four near-empty APKs in the release.
- **Consequence:** Uninstalling one of the four removes all four, and they share process-level state in recents if launched back-to-back. Each activity is directly launchable from the Home grid via its explicit component in `VirtualApps.all`; installing the APK adds its activities to the launcher's reconcile list. No permissions are requested.

## D20. Optional features isolated in a separate Extras APK (`:extras`)
- **Decision:** Keep Vellum Bird, Vellum Video and Weather in a separate application package (`com.vellum.extras`, own APK) that is not required by the core suite. It has no services, widgets, providers, receivers or scheduled jobs; network access happens only inside active screens over HTTPS (`usesCleartextTraffic="false"`).
- **Why:** The core requirement is that extras must not raise the launcher's idle cost. Separate package + no background components means Vellum Extras costs nothing unless one of its screens is open. It also keeps the core APKs free of the `INTERNET` permission.
- **Consequence:** Users install one extra APK to get the extras; the launcher shows a single "Extras" icon that opens a hub. The game is original (procedural Canvas art, own physics; no assets/code copied from Flappy Bird or any other game) to respect copyright. Video uses the public Sepia Search API and displays each video's PeerTube page; Vellum hosts nothing. Weather uses Open-Meteo without an API key and displays CC BY 4.0 attribution.

## D21. Vellum Bird game loop: simple original physics on a custom View
- **Decision:** Implement the game loop on a single custom `View` with `Choreographer`/`postOnAnimation`-style frame updates, gravity + flap impulse in scaled points per second, pipe gaps that shrink slowly with score, AABB collision with forgiving margins, Canvas-drawn bird, pipes, clouds, parallax skyline and day/night tint. Best score stored in private prefs.
- **Why:** Zero dependencies, small code, smooth enough on software rendering, and fully original art/code.
- **Consequence:** No sound effects or music, no sprite art; difficulty tuning is deliberately gentle for one-thumb play on a phone or desktop window. Gameplay is verified on Waydroid; performance on low-end physical devices was not measured.

## D22. Launcher motion and Settings transitions
- **Decision:** Implement launcher motion in `HomeView` itself: launch zooms the icon toward its real position before starting the activity; return-from-app plays an ease-out on resume when the activity was paused and the lock screen is not showing; folders spring open with `OvershootInterpolator`; page edges rubber-band with an overshoot; pressed icons/dock items dim. Settings picks a push/pop direction per navigation and slides the new page in while shifting/fading the old one; dialogs animate pop-in (alerts, prompts) or slide-up (action sheets).
- **Why:** Motion is a large part of the iOS 4 feel; doing it with `ValueAnimator` on the existing Canvas views avoids new dependencies and respects the existing PAGE_ANIM preference for users who want less motion.
- **Consequence:** PAGE_ANIM off (`reduceMotion`) skips or minimizes zoom/slide/rubber-band animations. Launch zoom adds ~240 ms before an app starts; if the target activity is missing the launcher falls back to a toast. Return-from-app only shows when the launcher comes back to the foreground.

## D23. Verified-scope honesty and release state
- **Decision:** Report only what was observed on Waydroid Android 13. Mark everything else compile-verified in `PROJECT_STATUS.md`/`docs/TESTING.md`, and keep known issues (hardware key events in the keyboard, Waydroid WebView ANR slowness, Notes editor repaint quirk on Waydroid) visible rather than fixed by claim.
- **Why:** The project owner explicitly required that nothing be claimed as tested without testing and that denied/failed operations never be reported as successful.
- **Consequence:** Version 1.0.0 ships with a documented verification matrix and limitations; physical-device coverage and the keyboard hardware-event gap are the first items for the next milestone.
