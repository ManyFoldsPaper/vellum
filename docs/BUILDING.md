# Building Vellum

## Prerequisites

- **JDK 17** (`JAVA_HOME` must point to it; newer JDKs are not supported by this AGP version).
- **Android SDK** with platform 35, build-tools 35.0.0 and platform-tools. Point to it with `ANDROID_HOME` or a `local.properties` file containing `sdk.dir=/path/to/android-sdk` (not committed).
- **Gradle** — use the wrapper (`./gradlew`, Gradle 8.13).
- Linux or macOS is recommended; Windows works with the wrapper if `JAVA_HOME` is set.

Toolchain: AGP 8.7.3, Kotlin 2.0.21, compileSdk/targetSdk 35, minSdk 26, Java/Kotlin bytecode target 17. The only runtime dependency is `org.jetbrains.kotlin:kotlin-stdlib:2.0.21`.

## Modules

| Module | Type | APK |
| --- | --- | --- |
| `:design` | Android library | — |
| `:app` | application | `vellum-launcher` |
| `:settings` | application | `vellum-settings` |
| `:browser` | application | `vellum-browser` |
| `:store` | application | `vellum-store` |
| `:keyboard` | application | `vellum-keyboard` |
| `:apps` | application | `vellum-apps` |
| `:extras` | application | `vellum-extras` |

## Debug build

```bash
export JAVA_HOME=/path/to/jdk-17
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleDebug :settings:assembleDebug :browser:assembleDebug \
          :store:assembleDebug :keyboard:assembleDebug :apps:assembleDebug \
          :extras:assembleDebug --console=plain
```

APKs are written to `<module>/build/outputs/apk/debug/`. Debug builds are signed with the local debug keystore (`~/.android/debug.keystore`); if that keystore changes, uninstall old debug builds before reinstalling, because the settings provider requires identical signatures.

To build a single module, for example `./gradlew :apps:assembleDebug`.

## Release build and signing

Release variants are signed with `keystore/vellum.jks` and packaged by AGP (minification is deliberately left off in 1.0.0; every APK is still only about 0.7–0.9 MB because there are no libraries). The keystore and `keystore.properties`-style secrets are **never committed** (`.gitignore` excludes `keystore/` and `*.jks`).

Expected keystore details (configured in each module's `build.gradle.kts`):

| Setting | Value |
| --- | --- |
| Store file | `keystore/vellum.jks` (repo root) |
| Key alias | `vellum` |
| Store/key password | environment variable `VELLUM_STORE_PASSWORD`, falling back to the project default for local offline builds |

To create a compatible key from scratch:

```bash
mkdir -p keystore
keytool -genkeypair -v -keystore keystore/vellum.jks -alias vellum \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass "$VELLUM_STORE_PASSWORD" -keypass "$VELLUM_STORE_PASSWORD" \
        -dname "CN=Vellum, O=ManyFoldsPaper, C=IN"
```

Then build all seven signed APKs:

```bash
export VELLUM_STORE_PASSWORD='…'
./gradlew :app:assembleRelease :settings:assembleRelease :browser:assembleRelease \
          :store:assembleRelease :keyboard:assembleRelease :apps:assembleRelease \
          :extras:assembleRelease --console=plain
```

Every APK must be signed with the same key. Without that, companion apps fall back to their local settings copy and cannot share settings with the launcher.

## Staging a release locally

```bash
VERSION=1.0.0
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk             dist/vellum-launcher-$VERSION.apk
cp settings/build/outputs/apk/release/settings-release.apk   dist/vellum-settings-$VERSION.apk
cp browser/build/outputs/apk/release/browser-release.apk     dist/vellum-browser-$VERSION.apk
cp store/build/outputs/apk/release/store-release.apk         dist/vellum-store-$VERSION.apk
cp keyboard/build/outputs/apk/release/keyboard-release.apk   dist/vellum-keyboard-$VERSION.apk
cp apps/build/outputs/apk/release/apps-release.apk           dist/vellum-apps-$VERSION.apk
cp extras/build/outputs/apk/release/extras-release.apk       dist/vellum-extras-$VERSION.apk
(cd dist && sha256sum *.apk > SHA256SUMS)
```

Verify signatures with `apksigner` from build-tools:

```bash
apksigner verify --verbose --print-certs dist/vellum-launcher-$VERSION.apk
```

## Continuous integration and releases

- `.github/workflows/ci.yml` builds all seven debug APKs on every push and pull request.
- `.github/workflows/release.yml` runs on tags matching `v*`. It decodes `VELLUM_KEYSTORE_BASE64` into `keystore/vellum.jks`, builds signed release APKs using `VELLUM_STORE_PASSWORD`, stages `dist/`, writes `SHA256SUMS`, verifies signatures with `apksigner`, and publishes a GitHub Release using `docs/release-notes/<tag>.md` as the body.

Repository secrets required for a release:

| Secret | Value |
| --- | --- |
| `VELLUM_KEYSTORE_BASE64` | `base64 -w0 keystore/vellum.jks` |
| `VELLUM_STORE_PASSWORD` | the keystore password |

To cut a release: update `CHANGELOG.md` and `docs/release-notes/vX.Y.Z.md`, commit, `git tag vX.Y.Z`, `git push origin vX.Y.Z`.

## Project layout

```
app/        Launcher (HomeView, LockView, Spotlight, QuickAccess, provider, badge service)
design/     Shared library (Ui, Theme, Icons, Glyphs, Wallpaper, Passcode, Prefs/SettingsClient)
settings/   Settings app
browser/    Browser
store/      Store
keyboard/   Keyboard IME
apps/       Notes, Calculator, Calendar, Compass
extras/     Vellum Bird, Vellum Video, Weather (optional APK)
docs/       Guides, screenshots, release notes
tools/      Icon generator and helper scripts
keystore/   Local signing key (not committed)
```
