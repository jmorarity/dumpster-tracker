# Dumpster Tracker

A free, open-source Android app for finding dumpsters and storage containers near active construction sites in Seattle. Built with Kotlin, MapLibre GL, and Material Design 3.

## Screenshots

_Coming soon_

## Features

- **Full-screen map** with pan, zoom, and clustered markers (MapLibre GL + OpenStreetMap tiles — no API key required)
- **Three marker types**:
  - 🟠 **Amber** — Building / demolition permits
  - 🟩 **Teal** — Residential street use dumpsters
  - 🟦 **Indigo** — Commercial / construction street use dumpsters
- **GPS location** with blue dot and one-tap recenter
- **Offline-first** — Room-based cache loads instantly from the last snapshot; the map re-fetches on open or when the search radius changes, and only when that snapshot is more than six hours old
- **Configurable** — filter by layer, search radius (5 / 10 / 20 mi), and hide expired permits
- **Material Design 3** with full light and dark theme support
- **Edge-to-edge** layout with proper system bar insets
- **No accounts, no ads, no tracking** — see [Privacy Policy](PRIVACY_POLICY.md)

## Project Structure

```
dumpster-tracker/
├── android-app/           # Android mobile app (Kotlin / Gradle)
│   └── app/               # Main app module
├── python-mock/           # Original Python prototype
│   ├── tracker.py         # Map generation script
│   └── pyproject.toml     # Poetry dependencies
├── PRIVACY_POLICY.md      # Privacy policy (Play Store / COPPA)
├── LICENSE                # MIT
└── README.md
```

## Getting Started

### Requirements

- Android Studio (latest stable)
- JDK 17–21 (Gradle 8.14 does not run on JDK 25)
- Android SDK 36 — both `compileSdk` and `targetSdk`
- Minimum Android 11 (API 30)
- No API key required

> The Gradle wrapper pins Gradle 8.14.8 with a verified distribution checksum.
> Build from a clean checkout with `cd android-app && ./gradlew assembleDebug`.

### Build & Run

1. Open the `android-app/` folder in Android Studio
2. Sync Gradle dependencies
3. Build and run on a device or emulator

> **Note:** The app uses public OpenStreetMap tile servers suitable for hobby / personal use.
> For production apps with higher traffic, consider a tile provider like MapTiler or self-hosting tiles.

## Data Sources

| Source | Dataset | What it provides |
|--------|---------|------------------|
| [Seattle Open Data](https://data.seattle.gov) | Building Permits `76t5-zqzr` (Socrata API) | Building & demolition permits with lat/lng |
| [SDOT ArcGIS FeatureServer](https://services.arcgis.com/ZOyb2t4B0UYuYNYH/arcgis/rest/services/SU_Permit_Data_Model_Relationships/FeatureServer) | Layer 2 — Use Impacts | Street use permit polylines, USE_CODE, descriptions |
| [SDOT ArcGIS FeatureServer](https://services.arcgis.com/ZOyb2t4B0UYuYNYH/arcgis/rest/services/SU_Permit_Data_Model_Relationships/FeatureServer) | Layer 0 — Permit Points | Accurate point geometry for pin placement |

## License

MIT — see [LICENSE](LICENSE). The municipal permit data it displays is
published by the City of Seattle and King County under their own open data
terms.

## Privacy

Dumpster Tracker has no accounts, no analytics, no advertising, and no tracking. Your location is used on-device to sort the map around you and is never sent to us or stored off the device; the only requests leaving the app carry your search radius and the current map area. The full policy spells out exactly what each request contains.

Full policy: **[PRIVACY_POLICY.md](PRIVACY_POLICY.md)**

Contact: splittheaardvark@proton.me

## Python Prototype

See [python-mock/README.md](python-mock/README.md) for the original Python map-generation prototype.

## Changelog

### 2.0.2
- **Restored a buildable project** — `gradlew`, `gradlew.bat` and the wrapper jar were missing from the repo, so a fresh clone could not build. Gradle is now 8.14.8 with a pinned, verified `distributionSha256Sum`.
- **Targets API 36** — Google Play requires API 36 for new apps and updates. AGP 8.13.2, Gradle 8.14.8, Kotlin 2.3.21 and Room 2.8.5 round out the toolchain; `targetSdk` 36 makes edge-to-edge mandatory, so insets now also account for display cutouts and landscape navigation bars.
- **Switched annotation processing to KSP2** — Room and Moshi codegen now run through KSP instead of kapt, so `@JsonClass(generateAdapter = true)` finally produces adapters and Moshi no longer needs the reflection `KotlinJsonAdapterFactory`. Room schemas are exported to `app/schemas/` for review.
- **Fixed data loss on refresh** — a transient network error used to empty the cached dataset and report success. A refresh that fails, returns nothing from a source, or shrinks the dataset by more than half is now rejected and the previous cache is kept. The guard now works per source, so a healthy dataset can no longer mask one that fell over.
- **Fixed a refresh that could hang or lie** — the "refreshing" flag was shared between concurrent refreshes, so a cancelled one could clear it and the map could report success for data that never arrived.
- **Fixed pagination truncation** — the Socrata page cap was measured on mapped rows rather than raw rows, and ArcGIS treated a missing `features` payload as a normal end-of-data page. Layer 0 lookups could also stop at the page cap without saying so; they now fail loudly.
- **Fixed the map ignoring a move** — after the first GPS fix the radius filter stayed centred on where the app was launched, so walking or driving out of range left the map stale. Later fixes now re-centre it, and the first fix respects the six-hour cache instead of forcing a network fetch.
- **Fixed `targetSdk` 36 layout gaps** — side insets were applied to physical left/right, which mirrored them wrongly in RTL locales, and the OpenStreetMap attribution line was unreachable behind the SDK's own info button. Both are now correct and visible, as the OSM tile policy requires.
- **Fixed silent ArcGIS failures** — the error envelope and `exceededTransferLimit` were not modelled, so a rejected query looked like "no permits found" and pagination ran on the wrong signal.
- **Fixed permit dates off by a day** — ArcGIS returns dates as epoch millis at UTC midnight, which were formatted with a local-zone formatter, so every street use permit west of UTC displayed one day early and expiry was compared against a shifted date. Socrata timestamps were also matched against two hard-coded patterns; the date component is now parsed directly instead of enumerating timestamp variants. Both paths, the query bounds and the expiry check are centralised in `PermitDates` and evaluated in UTC.
- **Fixed missing rows from colliding permit numbers** — both sources used the bare permit number as the primary key, so a Socrata and an SDOT permit sharing a number collided and one row was silently dropped on insert. IDs are now prefixed by source.
- **Stale cache is now expired after six hours** — the cache timestamp was written on every row and never read, so a week-old snapshot looked identical to a fresh one. Launch now re-fetches once the newest row is older than six hours, keeping the old snapshot if that refresh fails.
- **Fixed the async geocoder** — the API 33+ path called the deprecated synchronous overload on an IO thread, so the version check around it did nothing but suppress a warning. It now uses the async listener with a five-second bound, so one unresponsive lookup can no longer stall the whole refresh. Moshi's `@Json` annotations also now explicitly target constructor parameters, preserving the placement codegen already relied on.
- Cache replacement is atomic, so an interrupted write can no longer leave a half-empty database.
- Added `.gitattributes` so the wrapper keeps LF endings and its executable bit.

### 2.0.1
- Opted out of the advertising ID, as required by Play policy.
- Re-released with `versionCode` 5.

### 2.0 (2026-02-10)
- **Material Design 3 overhaul** — green-seed M3 color scheme, semantic marker palette (amber / teal / indigo), custom shape appearances, MapCard and BottomSheet styles.
- **Light and dark theme support** via `Theme.Material3.DayNight.NoActionBar` with full `values-night` color and theme overrides.
- **Consolidated Options bottom sheet** — layer toggles, search radius chips, expired-permit switch, and About row all in one place; removed always-visible legend card that overlapped the status bar.
- **Edge-to-edge layout** with `ViewCompat` system bar insets so UI elements never overlap the status bar, navigation bar, or gesture area.
- **Fixed map snap-back** — GPS updates now silently move the blue dot without resetting camera position or zoom; only the first fix auto-centers.
- **Privacy policy** added for Google Play Store compliance (COPPA-compliant, no data collection).
- **Status card auto-hides** after data loads instead of leaving a persistent empty card on screen.
- Android Studio lint warnings resolved (redundant qualifiers, KTX `toUri()`, `@SuppressLint`).

### 1.2 (2026-02-10)
- Fixed record truncation: paginated Socrata and ArcGIS queries now fetch all records instead of silently capping at 1,000.
- Added USE_CODE='31' (construction/commercial) alongside '31B' (residential), capturing ~14,500 additional dumpster permits.
- Accurate pin placement via ArcGIS Layer 0 POINT geometry cross-reference (replaces polyline centroid, ~130 m improvement).
- Fixed USE_CODE classification so commercial (31) and residential (31B) dumpsters render with correct legend colors.
- Removed unused eyde-ia6x dataset references and dead model classes.

### 1.1 (2026-01-19)
- Added Room-based cache + OkHttp disk cache so the map loads instantly from cached data and refreshes silently in the background.
- Improved ArcGIS pin placement by computing polyline centroids with Geocoder fallback when geometry is missing.
- Switched to foreground-only 10 s location updates and separated recenter button behavior so the map follows the last-known GPS point.

### 1.0 (2026-01-18)
- Initial release.
