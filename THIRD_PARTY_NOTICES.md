# Third-party notices

Vellum's own source code and original artwork are licensed under **GPL-3.0-or-later** (see `LICENSE`). The following third-party components and services are used:

## Runtime components

| Component | Use | Licence |
| --- | --- | --- |
| Kotlin standard library (`org.jetbrains.kotlin:kotlin-stdlib:2.0.21`) | Language runtime bundled into every APK | Apache License 2.0 |
| Android framework (`org.json`, `android.*`) | System APIs provided by the device | Apache License 2.0 (Android Open Source Project) |

No other libraries are bundled. Vellum uses no AndroidX, Compose, Material Components, image-loading or networking libraries.

## Data sources and services (not bundled)

| Service | Used by | Notes / terms |
| --- | --- | --- |
| **F-Droid** (`f-droid.org` index) | Vellum Store | Public catalog of free/open-source Android apps. Vellum is a client; app metadata and APKs belong to their respective authors and are downloaded directly from F-Droid. F-Droid is operated by the F-Droid project; no affiliation. |
| **PeerTube / Sepia Search** (`sepiasearch.org`, `joinpeertube.org`) | Vellum Video (Extras) | Public search index for the PeerTube federation. Searches and video pages are loaded from those servers; videos belong to their uploaders. No affiliation with Framasoft. |
| **Open-Meteo** (`open-meteo.com`) | Weather (Extras) | Free weather API; data are provided under CC BY 4.0. Weather screens display "Weather data by Open-Meteo.com (CC BY 4.0)". API terms: https://open-meteo.com/en/terms |
| **Android System WebView** | Browser, Store, Video | Renderer supplied by the device; subject to the device's WebView licence. |

## Design references

- **NewPipe** (GPL-3.0) served only as high-level architectural inspiration for the Vellum Video feature (search, list and play inside one shell). No NewPipe source code, resources or assets are included.
- **Aurora Store** was reviewed only at a high level for store-client architecture ideas. No code was copied, and Vellum does not bypass Google Play protections.
- **iOS 4** screenshots provided by the project owner were used only as visual references; no Apple assets, icons, fonts, sounds or code are included.

## Notices

"F-Droid" is a trademark of the F-Droid project. "PeerTube" and "Framasoft" are trademarks of their respective owners. "Open-Meteo" is a service of its respective operator. Vellum is not affiliated with or endorsed by any of them, or by Apple Inc.
