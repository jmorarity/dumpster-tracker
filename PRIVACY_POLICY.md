# Privacy Policy for Dumpster Tracker (Seattle)

**Last updated:** December 3, 2026

Dumpster Tracker ("the App") is a free, open-source utility that displays publicly available municipal permit data on a map. This privacy policy explains what information the App accesses and how it is handled.

## Information the App Does NOT Collect

- **No personal information.** The App does not ask for your name, email, phone number, or any other personal identifier.
- **No user accounts.** There is no sign-up, login, or registration.
- **No analytics or tracking.** The App does not use Google Analytics, Firebase Analytics, or any other analytics or tracking technology.
- **No advertising.** The App contains no ads and does not integrate with any advertising network.
- **No data sharing.** No personal information is sold, shared, or transmitted to third parties. See [Network Requests](#network-requests) for the unauthenticated requests described below.

## Information the App Accesses

### Device Location (Optional)

The App requests access to your device's location **solely** to center the map on your current position and to show nearby dumpster permit locations. Location data is:

- Never sent to the App's own servers — the App has no backend and no user accounts.
- Not included in any permit query: the radius filter is applied **on your device**, against the locally cached dataset, not by asking a server for "permits near me".
- Not written to the App's database or any app-owned file. Your coordinates are held in memory while the App runs, and Android may keep them in the saved instance state used to restore the screen after the process is killed. They are discarded when the App's data is cleared.
- Not sent to the map tile server. Tiles are requested for the map squares needed to draw the viewport, which reflects where you have navigated rather than a coordinate passed in the request. If you tap the recenter button, the viewport moves to your position and the tiles for that area are fetched; the tile server learns which squares you viewed, as it would for any pan.
- **Fully optional** — if you deny location permission, or grant only approximate location, the App uses a central Seattle default (or your approximate position) and remains fully functional.

The App accepts either precise or approximate location; it does not require precise location to work. It does not request background location, and it does not record, track, or build a history of where you have been.

### Network Requests

The App makes unauthenticated network requests to the following **public data sources** to fetch permit information and map tiles:

- **City of Seattle Open Data Portal** (`data.seattle.gov`) — building and demolition permits issued in roughly the last three years, in a single filtered query.
- **ArcGIS FeatureServer** (`services.arcgis.com`) — SDOT street use permits matching the dumpster/container use codes and currently issued or applied for, in a single filtered query.
- **OpenStreetMap tile servers** (`tile.openstreetmap.org`) — map imagery.
- **OpenMapTiles** (`fonts.openmaptiles.org`) — map label fonts.
- **Android platform geocoding**, only when a permit has no geometry at all and the App needs a fallback position for it. The platform geocoder may itself use a network service, depending on device and network, and is handled under Google's or the device vendor's privacy terms rather than this policy.

**No personal information is included in any network request.** The App does not send your device location, an account identifier, or an advertising identifier to any of these services, and no API keys or app tokens are used.

Two details worth being precise about:

- **Permit queries are not location-specific.** The App downloads the permit subsets described above and filters them by radius on-device, so the data providers do not learn where you are looking.
- **Like any HTTP request, these requests reveal your IP address to the service being contacted**, and the map tile and font services see which map squares were requested. The App does not add anything to that, but it cannot prevent the recipient from logging what any web request inherently exposes. The permit sources are public government data services and the tile/font providers are volunteer- and community-funded open-source projects; see their own policies for how they handle request logs.

No other third parties are contacted. The App contains no analytics SDK, no advertising SDK, no crash-reporting SDK, and no social or attribution SDK.

### On-Device Storage

The App caches permit data in a local database (Room/SQLite) on your device to reduce network usage and improve performance. It also keeps a standard HTTP cache of the responses it has downloaded.

Both caches contain only public municipal permit records and map tiles. Neither contains your location or any personal information, and both can be cleared at any time through your device's app settings (Settings → Apps → Dumpster Tracker → Storage → Clear storage).

## Children's Privacy

The App is not directed at children and does not collect any personal information from any user, including children under the age of 13. There are no accounts, no user-generated content, no messaging, and no advertising. Because no personal information is collected, stored, or shared, the App is designed to comply with the Children's Online Privacy Protection Act (COPPA) and similar regulations.

## Changes to This Policy

If this privacy policy is updated, the revised version will be posted in this repository with an updated date. Continued use of the App after changes constitutes acceptance of the revised policy.

## Contact

If you have questions about this privacy policy, contact:

**Email:** splittheaardvark@proton.me
