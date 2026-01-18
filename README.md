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

The Android app displays a Google Map centered on your GPS location with clustered markers showing:
- **Orange markers**: Building/demolition permits (inferred dumpster locations)
- **Blue markers**: Street use permits for containers/dumpsters

### Requirements
- Android Studio (latest)
- Android SDK 35 (compileSdk)
- Minimum Android 11 (API 30)
- Google Maps API key

### Setup

1. Open `android-app/` folder in Android Studio
2. Get a Google Maps API key from [Google Cloud Console](https://console.cloud.google.com/)
3. Enable "Maps SDK for Android" in your Google Cloud project
4. Add your API key to `android-app/gradle.properties`:
   ```
   MAPS_API_KEY=your_actual_api_key_here
   ```
5. Build and run on device/emulator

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
