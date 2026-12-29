# Security Policy

## Supported versions

| Version | Supported |
| --- | --- |
| 1.0.x | Yes |

## Reporting a vulnerability

Please **do not open a public issue** for security problems. Use GitHub's private vulnerability reporting on the repository (Security → Report a vulnerability) or contact the maintainer privately through GitHub.

Include the affected module, Android version, steps to reproduce and the impact you believe it has. We aim to acknowledge reports within a few days and to ship a fix or mitigation in the next release.

## Design notes relevant to security

- **Signature-protected settings provider.** Only apps signed with the same key and holding `com.vellum.permission.SETTINGS` can call `com.vellum.launcher.settings`. Third-party apps cannot read or modify Vellum preferences through it.
- **No network in the launcher, Settings, Keyboard or Vellum Apps.** The Keyboard has no `INTERNET` permission. The Launcher, Settings and Apps request no Internet permission.
- **Network users.** Vellum Browser, Vellum Store and Vellum Extras (Video and Weather) use the network only for their visible features. Browser TLS errors are cancelled and never bypassed; the browser refuses `mixed` content and has no "proceed anyway" path. Store downloads are restricted to the configured F-Droid repository and verified by SHA-256 before being handed to Android's package installer. Extras uses HTTPS only (`usesCleartextTraffic="false"`).
- **No dynamic code.** JavaScript runs only inside Android System WebView for web pages; the apps execute no downloaded code.
- **Passcode.** The optional Vellum passcode is stored as a salted SHA-256 hash in the launcher's private preferences. It is a convenience overlay, not a replacement for Android's own device lock.
- **Root helpers.** Optional root features exist only in Settings/Quick Access where explicitly described, are off by default and are invoked only by direct user action.
- **Backup files.** Backup/restore uses Android's document picker and plain JSON; treat backups as sensitive since they may include preferences (not passcode hashes or browsing data).
