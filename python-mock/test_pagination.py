#!/usr/bin/env python3
"""
Test pagination logic for both Socrata and ArcGIS APIs.
Validates that offset-based pagination correctly retrieves ALL records.
"""
import requests
from datetime import datetime, timedelta

GREEN = "\033[92m"
RED = "\033[91m"
CYAN = "\033[96m"
RESET = "\033[0m"
BOLD = "\033[1m"

def ok(msg):   print(f"  {GREEN}✓{RESET} {msg}")
def fail(msg): print(f"  {RED}✗{RESET} {msg}")
def info(msg): print(f"  {CYAN}ℹ{RESET} {msg}")

SOCRATA_BASE = "https://data.seattle.gov/resource"
ARCGIS_BASE = ("https://services.arcgis.com/ZOyb2t4B0UYuYNYH/arcgis/rest/"
               "services/SU_Permit_Data_Model_Relationships/FeatureServer")

PAGE_SIZE = 2000  # Match what we'll use in the app

def test_socrata_pagination():
    print(f"\n{BOLD}TEST: Socrata Pagination ($offset){RESET}")
    three_years_ago = (datetime.now() - timedelta(days=3*365)).strftime("%Y-%m-%dT00:00:00")
    where = (
        f"permittypemapped IN ('Building','Demolition') "
        f"AND statuscurrent LIKE '%Issued%' "
        f"AND issueddate > '{three_years_ago}'"
    )
    url = f"{SOCRATA_BASE}/76t5-zqzr.json"

    # Get expected total
    cnt_params = {"$where": where, "$select": "count(*) as cnt"}
    total = int(requests.get(url, params=cnt_params, timeout=15).json()[0]["cnt"])
    info(f"Total records expected: {total}")

    # Paginate
    all_ids = set()
    offset = 0
    pages = 0
    while True:
        params = {"$where": where, "$limit": PAGE_SIZE, "$offset": offset, "$order": "permitnum"}
        r = requests.get(url, params=params, timeout=15)
        r.raise_for_status()
        batch = r.json()
        if not batch:
            break
        pages += 1
        for rec in batch:
            pn = rec.get("permitnum", f"unknown-{offset}")
            all_ids.add(pn)
        info(f"  Page {pages}: got {len(batch)} records (offset={offset})")
        if len(batch) < PAGE_SIZE:
            break
        offset += PAGE_SIZE

    fetched = len(all_ids)
    info(f"Total fetched via pagination: {fetched} in {pages} page(s)")
    if fetched >= total:
        ok(f"Pagination works! Got {fetched} / {total} records")
    else:
        fail(f"Pagination incomplete: {fetched} / {total}")


def test_arcgis_pagination():
    print(f"\n{BOLD}TEST: ArcGIS Pagination (resultOffset){RESET}")
    url = f"{ARCGIS_BASE}/2/query"

    three_years_ago = (datetime.now() - timedelta(days=3*365)).strftime("%Y-%m-%d %H:%M:%S")
    where = (
        f"USE_CODE = '31B' AND (PERMIT_STATUS = 'Issued' OR PERMIT_STATUS = 'Applied') "
        f"AND USE_END_DATE > TIMESTAMP '{three_years_ago}'"
    )

    # Get total count
    cnt_params = {"where": where, "returnCountOnly": "true", "f": "json"}
    total = requests.get(url, params=cnt_params, timeout=15).json().get("count", 0)
    info(f"Total records expected: {total}")

    # Paginate
    all_ids = set()
    offset = 0
    pages = 0
    while True:
        params = {
            "where": where,
            "outFields": "PERMIT_NUMBER",
            "f": "json",
            "resultRecordCount": PAGE_SIZE,
            "resultOffset": offset,
            "returnGeometry": "false"
        }
        r = requests.get(url, params=params, timeout=15)
        r.raise_for_status()
        data = r.json()
        features = data.get("features", [])
        if not features:
            break
        pages += 1
        for f in features:
            pn = f["attributes"].get("PERMIT_NUMBER", f"unknown-{offset}")
            all_ids.add(pn)
        info(f"  Page {pages}: got {len(features)} features (offset={offset})")
        if len(features) < PAGE_SIZE:
            break
        offset += PAGE_SIZE

    fetched = len(all_ids)
    info(f"Total fetched via pagination: {fetched} in {pages} page(s)")
    if fetched >= total:
        ok(f"Pagination works! Got {fetched} / {total} records")
    else:
        fail(f"Pagination incomplete: {fetched} / {total}")


if __name__ == "__main__":
    print(f"{BOLD}Pagination Validation{RESET}")
    print(f"Page size: {PAGE_SIZE}")
    test_socrata_pagination()
    test_arcgis_pagination()
    print(f"\n{GREEN}Done.{RESET}")
