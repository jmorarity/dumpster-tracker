# Dumpster Tracker - Python Mock

This is the original Python prototype that generates a static HTML map showing
inferred dumpster locations in Seattle.

## Setup

```bash
poetry install
```

## Run

```bash
poetry run python tracker.py
```

## Output

Generates `validated_dumpster_map.html` with clustered markers:

- **Orange markers**: Building/demolition permits (inferred dumpster locations)

Only building permits are drawn. The prototype used to render a second,
blue marker set for SDOT street use permits, but the Socrata dataset behind it
(`eyde-ia6x`) turned out to hold no dumpster-specific records, so those markers
were dropped. Street use permits are an Android-app-only feature, fetched from
the ArcGIS FeatureServer instead — see `android-app/.../ArcGisApiService.kt`.

## Data Sources

- Seattle Open Data Portal (`data.seattle.gov`)
  - Building Permits: Dataset `76t5-zqzr`
- SDOT Street Use Permits via ArcGIS FeatureServer (Layer 0 + Layer 2) —
  fetched by the Android app, not by this prototype

> **Note:** The Socrata dataset `eyde-ia6x` (Street Use Public Notices)
> was evaluated but found to contain no dumpster-specific records.
> `test_data_sources.py` records the full validation results.
