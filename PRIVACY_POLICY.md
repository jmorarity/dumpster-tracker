# Privacy Policy for Dumpster Tracker (Seattle)

**Last updated:** February 10, 2026

Dumpster Tracker ("the App") is a free, open-source utility that displays publicly available municipal permit data on a map. This privacy policy explains what information the App accesses and how it is handled.

## Information the App Does NOT Collect

- **No personal information.** The App does not ask for your name, email, phone number, or any other personal identifier.
- **No user accounts.** There is no sign-up, login, or registration.
- **No analytics or tracking.** The App does not use Google Analytics, Firebase Analytics, or any other analytics or tracking technology.
- **No advertising.** The App contains no ads and does not integrate with any advertising network.
- **No data sharing.** No data of any kind is sold, shared, or transmitted to third parties.

## Information the App Accesses

### Device Location (Optional)

The App requests access to your device's location **solely** to center the map on your current position and to show nearby dumpster permit locations. Location data is:

- Processed **entirely on your device** — it is never transmitted to any server, API, or third party.
- Used only to query a **local on-device database** for nearby results and to display a blue dot on the map.
- **Never stored persistently** — location data is held in memory only while the App is in the foreground and is discarded when the App is closed.
- **Fully optional** — if you deny location permission, the App defaults to a central Seattle location and remains fully functional.

### Network Requests

The App makes network requests to the following **public data sources** to fetch permit information and map tiles:

- **City of Seattle Open Data Portal** (data.seattle.gov) — publicly available municipal permit datasets.
- **King County GIS** (gismaps.kingcounty.gov) — publicly available parcel/address data.
- **OpenStreetMap tile servers** (tile.openstreetmap.org) — map imagery.
- **OpenMapTiles** (fonts.openmaptiles.org) — map label fonts.

These requests contain only geographic coordinates (latitude/longitude of the map viewport or search area) and standard HTTP headers. **No personal information is included in any network request.**

### On-Device Storage

The App caches permit data in a local database (Room/SQLite) on your device to reduce network usage and improve performance. This cache contains only public municipal permit records and can be cleared at any time through your device's app settings.

## Children's Privacy

The App does not collect any personal information from any user, including children under the age of 13. Because no personal data is collected, stored, or shared, the App complies with the Children's Online Privacy Protection Act (COPPA) and similar regulations.

## Changes to This Policy

If this privacy policy is updated, the revised version will be posted in this repository with an updated date. Continued use of the App after changes constitutes acceptance of the revised policy.

## Contact

If you have questions about this privacy policy, contact:

**Email:** splittheaardvark@proton.me
