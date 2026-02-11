import pandas as pd
import folium
import requests
from sodapy import Socrata
from geopy.distance import geodesic
from folium.plugins import MarkerCluster
import sys

# --- CONFIGURATION ---
CENTER_98117 = (47.6882, -122.3816)
RADIUS_MILES = 2.0
DOMAIN = "data.seattle.gov"

# VERIFIED 2026 DATASET IDS
STREET_USE_ID = "eyde-ia6x" 
BUILDING_PERMITS_ID = "76t5-zqzr"

client = Socrata(DOMAIN, None)

def validate_schema(dataset_id, required_fields):
    """Checks the dataset metadata to find current API field names."""
    print(f"Checking schema for {dataset_id}...")
    url = f"https://{DOMAIN}/api/views/{dataset_id}.json"
    response = requests.get(url)
    if response.status_code != 200:
        print(f"Error: Could not retrieve metadata for {dataset_id}")
        return None
    
    # Extract API field names (different from display labels)
    columns = response.json().get('columns', [])
    api_fields = [col['fieldName'] for col in columns]
    
    # Check for matches/near-matches
    found_fields = {}
    for req in required_fields:
        if req in api_fields:
            found_fields[req] = req
        else:
            # Fallback for common variations (e.g., 'status' vs 'statuscurrent')
            matches = [f for f in api_fields if req in f]
            if matches:
                found_fields[req] = matches[0]
                print(f"  Note: Mapping requested '{req}' to actual field '{matches[0]}'")
            else:
                print(f"  CRITICAL: Required field '{req}' not found in {dataset_id}!")
                return None
    return found_fields

def fetch_data(dataset_id, mapping, where_clause):
    print(f"Fetching data from {dataset_id}...")
    # Replace generic names in where_clause with actual mapped field names
    for generic, actual in mapping.items():
        where_clause = where_clause.replace(generic, actual)
    
    results = client.get(dataset_id, where=where_clause, limit=1000)
    df = pd.DataFrame(results)
    
    if df.empty: return df

    # Coordinate extraction logic (Handling nested 'location' objects if present)
    loc_field = mapping.get('location', 'location')
    if loc_field in df.columns and isinstance(df[loc_field].iloc[0], dict):
        df['lat'] = df[loc_field].apply(lambda x: float(x.get('latitude')) if x else None)
        df['lon'] = df[loc_field].apply(lambda x: float(x.get('longitude')) if x else None)
    else:
        df['lat'] = pd.to_numeric(df.get(mapping.get('latitude', 'latitude')), errors='coerce')
        df['lon'] = pd.to_numeric(df.get(mapping.get('longitude', 'longitude')), errors='coerce')
    
    return df.dropna(subset=['lat', 'lon'])

# --- MAIN EXECUTION ---

# Define what we need for each dataset
b_reqs = ['permittypemapped', 'status', 'latitude', 'longitude']
d_reqs = ['application_type', 'location']

b_map = validate_schema(BUILDING_PERMITS_ID, b_reqs)
d_map = validate_schema(STREET_USE_ID, d_reqs)

if not b_map or not d_map:
    print("Schema validation failed. Script aborted.")
    sys.exit()

# Fetch with mapped names
df_b = fetch_data(BUILDING_PERMITS_ID, b_map, "permittypemapped IN ('Building', 'Demolition') AND status LIKE '%Issued%'")
df_d = fetch_data(STREET_USE_ID, d_map, "application_type LIKE '%Container%' OR application_type LIKE '%Dumpster%'")

# Radius Filter
def apply_radius(df):
    if df.empty: return df
    return df[df.apply(lambda r: geodesic(CENTER_98117, (r['lat'], r['lon'])).miles <= RADIUS_MILES, axis=1)]

df_b_filtered = apply_radius(df_b)
df_d_filtered = apply_radius(df_d)

# --- VISUALIZATION ---
m = folium.Map(location=CENTER_98117, zoom_start=14)
mc = MarkerCluster().add_to(m)

# Markers for Building Permits (Inferred)
for _, row in df_b_filtered.iterrows():
    folium.Marker([row['lat'], row['lon']], icon=folium.Icon(color='orange')).add_to(mc)

# Markers for Street Use (Direct)
for _, row in df_d_filtered.iterrows():
    folium.Marker([row['lat'], row['lon']], icon=folium.Icon(color='blue', icon='trash')).add_to(mc)

m.save("validated_dumpster_map.html")
print(f"Map generated with {len(df_b_filtered) + len(df_d_filtered)} verified points.")
