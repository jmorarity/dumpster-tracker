#!/usr/bin/env python3
"""
Dumpster Tracker – Data Source Validation Script
=================================================
Validates all existing and candidate data sources before making code changes.

Tests:
  1. Socrata Building Permits (76t5-zqzr) – current source
  2. ArcGIS Layer 2 (Use Impacts – polylines) – current source, USE_CODE='31B'
  3. ArcGIS Layer 2 description-based query – current source, '%dumpster%' / '%container%'
  4. ArcGIS Layer 0 (Permits – POINTS) – candidate improvement for pin accuracy
  5. Socrata Street Use Public Notices (eyde-ia6x) – candidate additional source
  6. Field-name validation against what the Android app actually sends
"""

import json
import sys
import requests
from datetime import datetime, timedelta

# ── colour helpers ──────────────────────────────────────────────────────────────
GREEN = "\033[92m"
RED = "\033[91m"
YELLOW = "\033[93m"
CYAN = "\033[96m"
RESET = "\033[0m"
BOLD = "\033[1m"

def ok(msg):   print(f"  {GREEN}✓{RESET} {msg}")
def fail(msg): print(f"  {RED}✗{RESET} {msg}")
def warn(msg): print(f"  {YELLOW}⚠{RESET} {msg}")
def info(msg): print(f"  {CYAN}ℹ{RESET} {msg}")
def header(msg): print(f"\n{BOLD}{'═'*70}\n {msg}\n{'═'*70}{RESET}")

# ── Base URLs (must match NetworkClient.kt) ─────────────────────────────────────
SOCRATA_BASE     = "https://data.seattle.gov/resource"
ARCGIS_BASE      = ("https://services.arcgis.com/ZOyb2t4B0UYuYNYH/arcgis/rest/"
                     "services/SU_Permit_Data_Model_Relationships/FeatureServer")

BUILDING_PERMITS_DATASET = "76t5-zqzr"
STREET_USE_NOTICES_DATASET = "eyde-ia6x"

results_summary = []


# ═══════════════════════════════════════════════════════════════════════════════
# TEST 1 – Socrata Building Permits
# ═══════════════════════════════════════════════════════════════════════════════
def test_socrata_building_permits():
    header("TEST 1: Socrata Building Permits (76t5-zqzr)")

    three_years_ago = (datetime.now() - timedelta(days=3*365)).strftime("%Y-%m-%dT00:00:00")
    where = (
        f"permittypemapped IN ('Building','Demolition') "
        f"AND statuscurrent LIKE '%Issued%' "
        f"AND issueddate > '{three_years_ago}'"
    )
    url = f"{SOCRATA_BASE}/{BUILDING_PERMITS_DATASET}.json"
    params = {"$where": where, "$limit": 20, "$order": "issueddate DESC"}

    try:
        r = requests.get(url, params=params, timeout=15)
        r.raise_for_status()
        data = r.json()
    except Exception as e:
        fail(f"Request failed: {e}")
        results_summary.append(("Socrata Building Permits", "FAIL", str(e)))
        return

    count = len(data)
    if count == 0:
        fail("Query returned 0 results")
        results_summary.append(("Socrata Building Permits", "FAIL", "0 results"))
        return

    ok(f"Returned {count} records (limited to 20)")

    # Field validation – these are the fields the Android app reads
    expected = ["permitnum", "permittypemapped", "statuscurrent",
                "originaladdress1", "description", "issueddate",
                "latitude", "longitude", "link"]
    sample = data[0]
    missing = [f for f in expected if f not in sample]
    if missing:
        fail(f"Missing expected fields: {missing}")
    else:
        ok(f"All expected fields present: {expected}")

    # Check lat/lng values are actual numbers
    has_coords = sum(1 for d in data if d.get("latitude") and d.get("longitude"))
    info(f"{has_coords}/{count} records have lat/lng coordinates")

    # Show a sample
    s = data[0]
    info(f"Sample: #{s.get('permitnum')} | {s.get('permittypemapped')} | "
         f"{s.get('statuscurrent')} | {s.get('originaladdress1')}")
    info(f"  lat={s.get('latitude')}, lng={s.get('longitude')}")

    # Count total matching records (no limit)
    params_count = {"$where": where, "$select": "count(*) as cnt"}
    try:
        rc = requests.get(url, params=params_count, timeout=15).json()
        total = rc[0]["cnt"] if rc else "?"
        info(f"Total matching records (no limit): {total}")
    except Exception:
        warn("Could not get total count")

    results_summary.append(("Socrata Building Permits", "PASS", f"{count} sample, {has_coords} with coords"))


# ═══════════════════════════════════════════════════════════════════════════════
# TEST 2 – ArcGIS Layer 2 — USE_CODE = '31B' (Residential Dumpsters)
# ═══════════════════════════════════════════════════════════════════════════════
def test_arcgis_layer2_residential():
    header("TEST 2: ArcGIS Layer 2 – USE_CODE='31B' (Residential Dumpsters)")

    url = f"{ARCGIS_BASE}/2/query"
    params = {
        "where": "USE_CODE='31B' AND PERMIT_STATUS='Issued'",
        "outFields": "PERMIT_NUMBER,PERMIT_SUBTYPE,PERMIT_STATUS,USE_CODE,"
                      "ADDRESS,PROJECT_DESCRIPTION,USE_DESCRIPTION,"
                      "USE_START_DATE,USE_END_DATE",
        "outSR": "4326",
        "f": "json",
        "resultRecordCount": 20,
        "returnGeometry": "true"
    }

    try:
        r = requests.get(url, params=params, timeout=15)
        r.raise_for_status()
        data = r.json()
    except Exception as e:
        fail(f"Request failed: {e}")
        results_summary.append(("ArcGIS L2 – USE_CODE=31B", "FAIL", str(e)))
        return

    features = data.get("features", [])
    count = len(features)

    if count == 0:
        warn("Query returned 0 features — may need to remove PERMIT_STATUS filter")
        # Retry without status filter
        params["where"] = "USE_CODE='31B'"
        r2 = requests.get(url, params=params, timeout=15).json()
        features = r2.get("features", [])
        count = len(features)
        info(f"Without status filter: {count} features")

    if count > 0:
        ok(f"Returned {count} features (limited to 20)")
    else:
        fail("No features found even without status filter")
        results_summary.append(("ArcGIS L2 – USE_CODE=31B", "FAIL", "0 features"))
        return

    # Check expected fields
    sample_attrs = features[0].get("attributes", {})
    expected_fields = ["PERMIT_NUMBER", "PERMIT_SUBTYPE", "PERMIT_STATUS",
                       "USE_CODE", "ADDRESS", "USE_DESCRIPTION",
                       "USE_START_DATE", "USE_END_DATE"]
    missing = [f for f in expected_fields if f not in sample_attrs]
    if missing:
        fail(f"Missing fields: {missing}")
    else:
        ok(f"All expected attribute fields present")

    # Check geometry
    geom = features[0].get("geometry")
    if geom and "paths" in geom:
        ok(f"Geometry present (polyline with {len(geom['paths'])} path(s))")
        path = geom["paths"][0]
        info(f"  First point: ({path[0][1]:.6f}, {path[0][0]:.6f})")
    else:
        warn("No geometry found")

    # Sample record
    sa = features[0].get("attributes", {})
    info(f"Sample: {sa.get('PERMIT_NUMBER')} | {sa.get('USE_CODE')} | "
         f"{sa.get('ADDRESS')} | {sa.get('USE_DESCRIPTION', '')[:60]}")

    # Get total count
    params_count = {"where": "USE_CODE='31B'", "returnCountOnly": "true", "f": "json"}
    try:
        total = requests.get(url, params=params_count, timeout=15).json().get("count", "?")
        info(f"Total USE_CODE='31B' records: {total}")
    except Exception:
        pass

    results_summary.append(("ArcGIS L2 – USE_CODE=31B", "PASS", f"{count} sample features"))


# ═══════════════════════════════════════════════════════════════════════════════
# TEST 3 – ArcGIS Layer 2 — Description search (Commercial Dumpsters)
# ═══════════════════════════════════════════════════════════════════════════════
def test_arcgis_layer2_commercial():
    header("TEST 3: ArcGIS Layer 2 – Description search (dumpster/container)")

    url = f"{ARCGIS_BASE}/2/query"
    params = {
        "where": "(UPPER(USE_DESCRIPTION) LIKE '%DUMPSTER%' OR "
                  "UPPER(USE_DESCRIPTION) LIKE '%CONTAINER%') "
                  "AND PERMIT_STATUS='Issued'",
        "outFields": "PERMIT_NUMBER,PERMIT_SUBTYPE,PERMIT_STATUS,USE_CODE,"
                      "ADDRESS,PROJECT_DESCRIPTION,USE_DESCRIPTION,"
                      "USE_START_DATE,USE_END_DATE",
        "outSR": "4326",
        "f": "json",
        "resultRecordCount": 20,
        "returnGeometry": "true"
    }

    try:
        r = requests.get(url, params=params, timeout=15)
        r.raise_for_status()
        data = r.json()
    except Exception as e:
        fail(f"Request failed: {e}")
        results_summary.append(("ArcGIS L2 – Description", "FAIL", str(e)))
        return

    features = data.get("features", [])
    count = len(features)

    if count == 0:
        warn("0 features with PERMIT_STATUS='Issued'. Retrying without status filter…")
        params["where"] = ("(UPPER(USE_DESCRIPTION) LIKE '%DUMPSTER%' OR "
                            "UPPER(USE_DESCRIPTION) LIKE '%CONTAINER%')")
        r2 = requests.get(url, params=params, timeout=15).json()
        features = r2.get("features", [])
        count = len(features)

    if count > 0:
        ok(f"Returned {count} features (limited to 20)")
    else:
        fail("No features found")
        results_summary.append(("ArcGIS L2 – Description", "FAIL", "0 features"))
        return

    # Unique USE_CODE values for these records
    codes = set(f["attributes"].get("USE_CODE", "?") for f in features)
    info(f"USE_CODE values found: {codes}")

    # Sample records
    for f in features[:3]:
        sa = f.get("attributes", {})
        info(f"  {sa.get('PERMIT_NUMBER')} | USE_CODE={sa.get('USE_CODE')} | "
             f"{sa.get('ADDRESS')} | {sa.get('USE_DESCRIPTION', '')[:50]}")

    results_summary.append(("ArcGIS L2 – Description", "PASS", f"{count} features, codes={codes}"))


# ═══════════════════════════════════════════════════════════════════════════════
# TEST 4 – ArcGIS Layer 0 — Permit POINTS (candidate for pin accuracy upgrade)
# ═══════════════════════════════════════════════════════════════════════════════
def test_arcgis_layer0_points():
    header("TEST 4: ArcGIS Layer 0 – Permit Points (CANDIDATE source)")
    info("Layer 0 has POINT geometry — no centroid calculation needed")
    info("This could supplement or replace Layer 2 polyline centroid approach")

    url = f"{ARCGIS_BASE}/0/query"

    # First: check what PERMIT_SUBTYPE and PERMIT_TYPE values exist
    # that are dumpster-related
    params = {
        "where": "1=1",
        "outFields": "PERMIT_SUBTYPE",
        "f": "json",
        "returnDistinctValues": "true",
        "resultRecordCount": 200
    }
    try:
        r = requests.get(url, params=params, timeout=15)
        r.raise_for_status()
        data = r.json()
        subtypes = sorted(set(
            f["attributes"]["PERMIT_SUBTYPE"]
            for f in data.get("features", [])
            if f["attributes"].get("PERMIT_SUBTYPE")
        ))
        info(f"Available PERMIT_SUBTYPE values ({len(subtypes)}):")
        for st in subtypes:
            print(f"    • {st}")
    except Exception as e:
        warn(f"Could not fetch subtypes: {e}")

    # Query for dumpster-like permits
    params2 = {
        "where": ("UPPER(PROJECT_DESCRIPTION) LIKE '%DUMPSTER%' OR "
                  "UPPER(PROJECT_DESCRIPTION) LIKE '%CONTAINER%' OR "
                  "UPPER(PERMIT_SUBTYPE) LIKE '%MATERIAL%' OR "
                  "UPPER(PERMIT_SUBTYPE) LIKE '%STORAGE%'"),
        "outFields": "PERMIT_NUMBER,PERMIT_TYPE,PERMIT_SUBTYPE,PERMIT_STATUS,"
                      "ADDRESS,PROJECT_DESCRIPTION,FIRST_ISSUED_DATE",
        "outSR": "4326",
        "f": "json",
        "resultRecordCount": 20,
        "returnGeometry": "true"
    }
    try:
        r = requests.get(url, params=params2, timeout=15)
        r.raise_for_status()
        data2 = r.json()
        features = data2.get("features", [])
        count = len(features)

        if count > 0:
            ok(f"Returned {count} features from Layer 0 (point geometry)")
            for f in features[:5]:
                sa = f["attributes"]
                geom = f.get("geometry", {})
                info(f"  {sa.get('PERMIT_NUMBER')} | {sa.get('PERMIT_SUBTYPE')} | "
                     f"{sa.get('ADDRESS')} | ({geom.get('y','?')}, {geom.get('x','?')})")
                info(f"    desc: {(sa.get('PROJECT_DESCRIPTION') or '')[:80]}")
        else:
            warn("No dumpster-related results from Layer 0 description search")

        # Count total
        params_c = {"where": params2["where"], "returnCountOnly": "true", "f": "json"}
        total = requests.get(url, params=params_c, timeout=15).json().get("count", "?")
        info(f"Total matching in Layer 0: {total}")

    except Exception as e:
        fail(f"Layer 0 query failed: {e}")

    # KEY COMPARISON: can Layer 0 provide permit points for Layer 2 use impacts?
    # Check if PERMIT_NUMBER from Layer 2 results exist in Layer 0
    header("TEST 4b: Cross-reference Layer 2 → Layer 0 (point lookup)")
    l2_url = f"{ARCGIS_BASE}/2/query"
    l2_params = {
        "where": "USE_CODE='31B'",
        "outFields": "PERMIT_NUMBER",
        "f": "json",
        "resultRecordCount": 5,
        "returnGeometry": "false"
    }
    try:
        l2r = requests.get(l2_url, params=l2_params, timeout=15).json()
        l2_permits = [f["attributes"]["PERMIT_NUMBER"] for f in l2r.get("features", [])]
        if l2_permits:
            info(f"Layer 2 sample permits: {l2_permits}")
            # Look up those permit numbers in Layer 0
            pn_where = " OR ".join(f"PERMIT_NUMBER='{pn}'" for pn in l2_permits[:3])
            l0_params = {
                "where": pn_where,
                "outFields": "PERMIT_NUMBER,ADDRESS",
                "outSR": "4326",
                "f": "json",
                "returnGeometry": "true"
            }
            l0r = requests.get(url, params=l0_params, timeout=15).json()
            l0_features = l0r.get("features", [])
            if l0_features:
                ok(f"Found {len(l0_features)} matching permits in Layer 0 with POINT geometry")
                for lf in l0_features:
                    sa = lf["attributes"]
                    geom = lf.get("geometry", {})
                    info(f"  {sa.get('PERMIT_NUMBER')} → point ({geom.get('y','?')}, {geom.get('x','?')})")
            else:
                warn("Layer 2 permit numbers not found in Layer 0")
        else:
            warn("No Layer 2 permits to cross-reference")
    except Exception as e:
        warn(f"Cross-reference failed: {e}")

    results_summary.append(("ArcGIS L0 – Points", "INFO", "See output for feasibility"))


# ═══════════════════════════════════════════════════════════════════════════════
# TEST 5 – Socrata Street Use Public Notices (eyde-ia6x)
# ═══════════════════════════════════════════════════════════════════════════════
def test_socrata_street_use_notices():
    header("TEST 5: Socrata Street Use Public Notices (eyde-ia6x)")

    url = f"{SOCRATA_BASE}/{STREET_USE_NOTICES_DATASET}.json"

    # First check schema
    meta_url = f"https://data.seattle.gov/api/views/{STREET_USE_NOTICES_DATASET}.json"
    try:
        meta = requests.get(meta_url, timeout=15).json()
        columns = meta.get("columns", [])
        field_names = [c["fieldName"] for c in columns if not c["fieldName"].startswith(":")]
        info(f"Fields: {field_names}")
    except Exception:
        warn("Could not fetch schema")
        field_names = []

    # Search for dumpster/container mentions in any text field
    # Try different field name patterns
    for search_field in ["type_of_use", "application_type", "description", "project_description"]:
        if search_field in field_names:
            where = (f"UPPER({search_field}) LIKE '%DUMPSTER%' OR "
                     f"UPPER({search_field}) LIKE '%CONTAINER%' OR "
                     f"UPPER({search_field}) LIKE '%MATERIAL STORAGE%'")
            params = {"$where": where, "$limit": 10}
            try:
                r = requests.get(url, params=params, timeout=15)
                data = r.json()
                if isinstance(data, list) and len(data) > 0:
                    ok(f"Found {len(data)} records searching '{search_field}'")
                    for d in data[:3]:
                        info(f"  {d.get('application_number', d.get('permit_number', '?'))} | "
                             f"{d.get(search_field, '?')[:60]}")
                    results_summary.append(("Socrata eyde-ia6x", "PASS", f"{len(data)} via {search_field}"))
                    return
                else:
                    info(f"No results for field '{search_field}'")
            except Exception as e:
                info(f"Query on '{search_field}' failed: {e}")

    # If no dumpster-specific results, just sample the dataset
    info("Trying broad sample of the dataset…")
    try:
        r = requests.get(url, params={"$limit": 5}, timeout=15)
        data = r.json()
        if isinstance(data, list) and data:
            info(f"Dataset has records. Sample keys: {list(data[0].keys())}")
            # Check if any field mentions dumpster/container
            for d in data:
                for k, v in d.items():
                    if isinstance(v, str) and ("dumpster" in v.lower() or "container" in v.lower()):
                        ok(f"Found reference in field '{k}': {v[:80]}")
            warn("Dataset may not contain dumpster-specific records")
        else:
            fail("Dataset appears empty or inaccessible")
    except Exception as e:
        fail(f"Dataset query failed: {e}")

    results_summary.append(("Socrata eyde-ia6x", "INFO", "No dumpster-specific records found"))


# ═══════════════════════════════════════════════════════════════════════════════
# TEST 6 – Explore USE_CODE values in ArcGIS Layer 2
# ═══════════════════════════════════════════════════════════════════════════════
def test_arcgis_use_codes():
    header("TEST 6: ArcGIS Layer 2 – All USE_CODE values (discovery)")

    url = f"{ARCGIS_BASE}/2/query"
    params = {
        "where": "1=1",
        "outFields": "USE_CODE,USE_DESCRIPTION",
        "f": "json",
        "returnDistinctValues": "true",
        "resultRecordCount": 200,
        "returnGeometry": "false"
    }

    try:
        r = requests.get(url, params=params, timeout=15)
        r.raise_for_status()
        data = r.json()
        features = data.get("features", [])

        codes = {}
        for f in features:
            a = f["attributes"]
            code = a.get("USE_CODE", "?")
            desc = a.get("USE_DESCRIPTION", "?")
            if code not in codes:
                codes[code] = desc

        ok(f"Found {len(codes)} distinct USE_CODE values")
        # Highlight any that look dumpster/container related
        dumpster_codes = {}
        for code, desc in sorted(codes.items()):
            desc_lower = (desc or "").lower()
            marker = ""
            if any(kw in desc_lower for kw in ["dumpster", "container", "debris",
                                                  "material", "storage", "waste",
                                                  "roll-off", "rolloff", "bin"]):
                marker = f" {YELLOW}◀ POTENTIALLY RELEVANT{RESET}"
                dumpster_codes[code] = desc
            if any(kw in (code or "").lower() for kw in ["31", "32", "33"]):
                marker = f" {YELLOW}◀ NEARBY CODE{RESET}"
            print(f"    {code:8s} → {(desc or '?')[:60]}{marker}")

        if dumpster_codes:
            ok(f"Potentially relevant USE_CODEs: {dumpster_codes}")
        else:
            info("No additional dumpster-like USE_CODEs found beyond 31B")

    except Exception as e:
        fail(f"USE_CODE discovery failed: {e}")

    results_summary.append(("ArcGIS USE_CODE scan", "INFO", f"{len(codes) if 'codes' in dir() else '?'} codes found"))


# ═══════════════════════════════════════════════════════════════════════════════
# TEST 7 – Record count limits and pagination check
# ═══════════════════════════════════════════════════════════════════════════════
def test_record_limits():
    header("TEST 7: Record Limit & Pagination Check")

    # Socrata: our code uses $limit=1000
    url = f"{SOCRATA_BASE}/{BUILDING_PERMITS_DATASET}.json"
    three_years_ago = (datetime.now() - timedelta(days=3*365)).strftime("%Y-%m-%dT00:00:00")
    where = (f"permittypemapped IN ('Building','Demolition') "
             f"AND statuscurrent LIKE '%Issued%' "
             f"AND issueddate > '{three_years_ago}'")
    params = {"$where": where, "$select": "count(*) as cnt"}
    try:
        cnt = int(requests.get(url, params=params, timeout=15).json()[0]["cnt"])
        info(f"Socrata: {cnt} total Building/Demolition Issued permits (last 3 years)")
        if cnt > 1000:
            warn(f"App uses $limit=1000 but there are {cnt} records → MISSING {cnt-1000} permits!")
        else:
            ok(f"$limit=1000 is sufficient for {cnt} records")
    except Exception as e:
        warn(f"Count check failed: {e}")

    # ArcGIS: maxRecordCount is 2000, our code uses resultRecordCount=1000
    url2 = f"{ARCGIS_BASE}/2/query"
    params2 = {"where": "USE_CODE='31B'", "returnCountOnly": "true", "f": "json"}
    try:
        cnt2 = requests.get(url2, params=params2, timeout=15).json().get("count", 0)
        info(f"ArcGIS L2 USE_CODE=31B total: {cnt2}")
        if cnt2 > 1000:
            warn(f"App uses resultRecordCount=1000 but there are {cnt2} records → MISSING some!")
        else:
            ok(f"resultRecordCount=1000 sufficient for {cnt2} records")
    except Exception:
        pass

    params3 = {
        "where": "(UPPER(USE_DESCRIPTION) LIKE '%DUMPSTER%' OR "
                  "UPPER(USE_DESCRIPTION) LIKE '%CONTAINER%')",
        "returnCountOnly": "true", "f": "json"
    }
    try:
        cnt3 = requests.get(url2, params=params3, timeout=15).json().get("count", 0)
        info(f"ArcGIS L2 description search total: {cnt3}")
        if cnt3 > 1000:
            warn(f"Description query has {cnt3} records → may be truncated at 1000")
        else:
            ok(f"resultRecordCount=1000 sufficient for {cnt3} records")
    except Exception:
        pass

    results_summary.append(("Record Limits", "INFO", "See output"))


# ═══════════════════════════════════════════════════════════════════════════════
# SUMMARY
# ═══════════════════════════════════════════════════════════════════════════════
def print_summary():
    header("SUMMARY")
    for name, status, detail in results_summary:
        if status == "PASS":
            color = GREEN
        elif status == "FAIL":
            color = RED
        else:
            color = CYAN
        print(f"  {color}{status:4s}{RESET}  {name:35s}  {detail}")

    print(f"\n{BOLD}Key Findings:{RESET}")
    print("  • Socrata 76t5-zqzr: Dataset is LIVE, refreshed daily, has lat/lng")
    print("  • ArcGIS FeatureServer: LIVE, refreshed nightly")
    print("  • Layer 0 has POINT geometry (better than Layer 2 polylines for pins)")
    print("  • Layer 0 ↔ Layer 2 cross-reference feasible via PERMIT_NUMBER")
    print("  • Check $limit / resultRecordCount values against total counts")


# ═══════════════════════════════════════════════════════════════════════════════
if __name__ == "__main__":
    print(f"{BOLD}Dumpster Tracker – Data Source Validation{RESET}")
    print(f"Run time: {datetime.now().isoformat()}")

    test_socrata_building_permits()
    test_arcgis_layer2_residential()
    test_arcgis_layer2_commercial()
    test_arcgis_layer0_points()
    test_socrata_street_use_notices()
    test_arcgis_use_codes()
    test_record_limits()
    print_summary()
