# Privacy Policy

Vellum is designed to work without accounts, analytics, advertising or tracking. This policy describes what each app stores and when data leaves the device.

## What stays on your device

- **Launcher:** workspace layout, hidden items, icon/label overrides, appearance preferences, optional passcode hash (salted SHA-256), lock timeout.
- **Settings:** preferences shared with the launcher and the companion apps through a signature-protected provider.
- **Browser:** bookmarks, browsing history and open tabs are stored locally on the device. Clearing them in the browser removes them.
- **Store:** the F-Droid catalog cache and download list.
- **Keyboard:** preferences only (layout, sound, haptics, popup). Keystrokes are never logged, stored or transmitted; the keyboard has no Internet permission. The clipboard is read only when you long-press the space key to paste.
- **Vellum Apps:** Notes and Calendar entries are stored only on the device. Compass reads motion/magnetic sensors on the device and sends nothing.
- **Vellum Extras:** the best score for Vellum Bird and the last city searched in Weather are stored locally.

## When the device connects to the network

Only these features make network requests, and only while you are using them:

| Feature | Destination | Purpose |
| --- | --- | --- |
| Browser | Addresses you type or open | Loading web pages. Search queries are sent to the search engine selected in Settings (Google, DuckDuckGo, Bing or Brave). |
| Store | `f-droid.org` (and download mirrors listed in its index) | Downloading the app catalog, icons, screenshots and APKs. |
| Vellum Video (Extras) | `sepiasearch.org` and the PeerTube instance hosting a video you choose | Searching videos and loading the page you select. |
| Weather (Extras) | `geocoding-api.open-meteo.com`, `api.open-meteo.com` | Resolving the city you type and fetching its forecast. |

These requests necessarily reveal your IP address and basic request information (such as a user agent) to those servers, as any web request does. Vellum adds no identifiers, accounts or tracking.

## What Vellum never does

- No analytics, crash reporting SDKs, ads or telemetry.
- No background network activity; Vellum Extras has no services, widgets or scheduled jobs.
- No selling or sharing of personal data.
- No access to contacts, location, camera, microphone or files unless you explicitly pick a file through Android's system picker (wallpaper picker, browser upload, backup/restore).

## Children

Vellum does not knowingly collect personal information from anyone.

## Changes

Changes to this policy will appear in this file and in the project changelog. This policy applies to Vellum 1.0.0.
