# Dumpster Tracker

A municipal spatial analysis tool for tracking dumpster deployments in Seattle, with both a Python prototype and an Android mobile app.

## Project Structure

```
dumpster-tracker/
├── android-app/          # Android mobile application (Kotlin/Gradle)
│   └── app/              # Main app module
└── python-mock/          # Original Python prototype
    ├── tracker.py        # Map generation script
    └── pyproject.toml    # Poetry dependencies
```

## Android App

The Android app displays a MapLibre map (open-source, no API key required) centered on your GPS location with clustered markers showing:
- **Orange markers**: Building/demolition permits (inferred dumpster locations)
- **Blue markers**: Street use permits for containers/dumpsters

### Requirements
- Android Studio (latest)
- Android SDK 35 (compileSdk)
- Minimum Android 11 (API 30)
- No API key required (uses OpenStreetMap tiles)

### Setup

1. Open `android-app/` folder in Android Studio
2. Sync Gradle dependencies
3. Build and run on device/emulator

**Note:** The app uses public OpenStreetMap tile servers for hobby/personal use.
For production apps with higher traffic, consider using a tile provider like
MapTiler (free tier available) or self-hosting tiles.

### Data Sources

- Seattle Open Data Portal (`data.seattle.gov`)
  - Building Permits: Dataset `76t5-zqzr` (via Socrata API)
- SDOT Street Use Permits (via ArcGIS FeatureServer)
  - Layer 2: Use Impacts (polyline geometry, USE_CODE, descriptions)
  - Layer 0: Permit Points (point geometry for accurate pin locations)

## Python Mock

See [python-mock/README.md](python-mock/README.md) for the original prototype.

## Changelog

### 1.0 (2026-01-18)
- Initial Release
### 1.2 (2026-02-10)
- Fixed record truncation: paginated Socrata and ArcGIS queries now fetch all records instead of silently capping at 1,000.
- Added USE_CODE='31' (construction/commercial) alongside '31B' (residential), capturing ~14,500 additional dumpster permits.
- Accurate pin placement via ArcGIS Layer 0 POINT geometry cross-reference (replaces polyline centroid, ~130 m improvement).
- Fixed USE_CODE classification so commercial (31) and residential (31B) dumpsters render with correct legend colors.
- Removed unused eyde-ia6x dataset references and dead model classes.
### 1.1 (2026-01-19)
- Added Room-based cache + OkHttp disk cache so the map loads instantly from cached data and refreshes silently in the background.
- Improved ArcGIS pin placement by computing polyline centroids with Geocoder fallback when geometry is missing.
- Switched to foreground-only 10 s location updates and separated recenter button behavior so the map follows the last-known GPS point.
