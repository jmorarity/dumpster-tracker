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
- Building Permits: Dataset `76t5-zqzr`
- Street Use Permits: Dataset `eyde-ia6x`

## Python Mock

See [python-mock/README.md](python-mock/README.md) for the original prototype.

## TODO / Future Improvements

- [ ] Add Socrata app token for higher rate limits
- [ ] Implement schema validation (dynamic field name mapping)
- [ ] Add offline caching for locations
- [ ] User-configurable radius filter
- [ ] Search/filter by permit type
- [ ] Detailed permit info on marker tap
