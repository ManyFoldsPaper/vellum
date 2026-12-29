# Contributing to Vellum

Thanks for helping improve Vellum. The project favours small, dependency-free changes that keep the iOS 4 look consistent and the APKs light.

## Ground rules

- **No Apple assets or code.** Do not add Apple images, fonts, sounds, icons, plists or decompiled code. Every icon, glyph, wallpaper and sound must be original and drawable from source (or clearly licensed with attribution in `THIRD_PARTY_NOTICES.md`).
- **No new runtime dependencies** unless there is a strong, discussed reason. The suite deliberately uses only the Android framework, Kotlin stdlib and `org.json` (part of Android).
- **Keep modules independent** except through `:design` and the signature-protected settings provider.
- **Test on a real device or Waydroid** before claiming a change works. See [docs/TESTING.md](docs/TESTING.md).
- **Update the docs** (at least `PROJECT_STATUS.md` and `CHANGELOG.md`) when behaviour changes.

## Building

```bash
export JAVA_HOME=/path/to/jdk-17
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleDebug :settings:assembleDebug :browser:assembleDebug \
          :store:assembleDebug :keyboard:assembleDebug :apps:assembleDebug :extras:assembleDebug
```

See [docs/BUILDING.md](docs/BUILDING.md) for signing and release builds.

## Code style

- Kotlin, 4-space indentation, explicit imports; follow the surrounding style in each file.
- Canvas views: avoid allocations in `onDraw` where practical; cache bitmaps/paints per size.
- Keep user-visible strings in English and avoid placeholder/TODO UI. If something is not implemented, say so honestly in the UI and docs.
- Never present a denied or unavailable Android operation as successful.

## Pull requests

1. Fork, create a topic branch and keep commits focused.
2. Describe what you changed and how you tested it (device/OS/version).
3. Note any limitations or follow-ups.
4. By contributing you agree your work is licensed under GPL-3.0-or-later.

## Reporting bugs

Use the issue templates. Include device/Android version, steps to reproduce, expected vs actual, and logcat snippets if relevant. For security issues follow [SECURITY.md](SECURITY.md) instead of opening a public issue.
