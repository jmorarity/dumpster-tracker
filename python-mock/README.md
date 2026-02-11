# Dumpster Tracker - Python Mock

This is the original Python prototype that generates a static HTML map showing dumpster locations in Seattle.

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
- **Blue trash icons**: Street use permits for containers/dumpsters

## Data Sources

- Seattle Open Data Portal (`data.seattle.gov`)
  - Building Permits: Dataset `76t5-zqzr`
- SDOT Street Use Permits via ArcGIS FeatureServer (Layer 0 + Layer 2)

> **Note:** The Socrata dataset `eyde-ia6x` (Street Use Public Notices)
> was evaluated but found to contain no dumpster-specific records.
> Street use dumpster data is now sourced from the ArcGIS FeatureServer.
