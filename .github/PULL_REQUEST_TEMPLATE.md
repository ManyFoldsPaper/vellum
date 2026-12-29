## Summary

What does this change and why?

## Related issue

Closes #

## Type of change

- [ ] Bug fix
- [ ] New feature
- [ ] Visual polish / design system
- [ ] Documentation
- [ ] Build / CI / release
- [ ] Performance

## How it was tested

Be specific. State the device, Android version and runtime (physical device, emulator, or Waydroid). If something could not be tested, say so.

- Device / OS / runtime:
- Scenarios exercised:
- Not tested:

## Checklist

- [ ] I read `CONTRIBUTING.md`, `ARCHITECTURE.md` and `DECISIONS.md`.
- [ ] The change uses only the Android framework + `kotlin-stdlib` (no AndroidX, Compose, Material or new runtime dependencies unless agreed in an issue).
- [ ] All artwork is original or legally reusable; no Apple assets, code, fonts, sounds or copied third-party code.
- [ ] The code builds with `./gradlew :app:assembleDebug :settings:assembleDebug :browser:assembleDebug :store:assembleDebug :keyboard:assembleDebug`.
- [ ] I updated `PROJECT_STATUS.md`, `PROJECT_PLAN.md`, `ARCHITECTURE.md` or `DECISIONS.md` where the change affects them (or explained why not).
- [ ] If this changes a release workflow, signing, permissions or privacy behaviour, I updated `docs/`, `PRIVACY.md` or `SECURITY.md` accordingly.
- [ ] No signing keys, passwords, personal data or third-party reference recordings are included.
- [ ] Every user-visible operation reports real success/failure and never claims a denied Android operation succeeded.
