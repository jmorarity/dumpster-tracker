package com.dumpstertracker.app.data.repository

import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.os.Build
import androidx.room.withTransaction
import com.dumpstertracker.app.data.api.NetworkClient
import com.dumpstertracker.app.data.local.DumpsterDatabase
import com.dumpstertracker.app.data.local.DumpsterLocationEntity
import com.dumpstertracker.app.data.model.ArcGisGeometry
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.model.DumpsterType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Raised when a refresh produced data too incomplete to replace the cache with.
 * The previously cached snapshot is left untouched.
 */
class CacheUnusableException(message: String) : IOException(message)

/** One source's contribution to a refresh. */
private data class SourceSnapshot(
    val source: String,
    val locations: List<DumpsterLocation>
)

/**
 * Repository for fetching, caching, and filtering dumpster locations.
 */
class DumpsterRepository(private val context: Context) {

    companion object {
        // Default radius filter in miles
        const val DEFAULT_RADIUS_MILES = 5.0

        // Seattle default location (Ballard/98117) as fallback
        const val SEATTLE_DEFAULT_LAT = 47.6882
        const val SEATTLE_DEFAULT_LNG = -122.3816

        private const val METERS_PER_MILE = 1609.34

        private const val SOURCE_BUILDING_PERMITS = "Seattle building permits"
        private const val SOURCE_STREET_USE = "SDOT street use permits"

        /** Page size for Socrata API requests. */
        private const val SOCRATA_PAGE_SIZE = 2000

        /** Page size for ArcGIS API requests (server max is 2000). */
        private const val ARCGIS_PAGE_SIZE = 2000

        /** Permit numbers per Layer 0 WHERE clause, to stay within URL limits. */
        private const val POINT_LOOKUP_CHUNK_SIZE = 200

        /** Page size for Layer 0 point lookups. */
        private const val POINT_LOOKUP_PAGE_SIZE = 2000

        /** Safety cap to prevent infinite pagination loops. */
        private const val MAX_PAGES = 50

        fun isExpired(location: DumpsterLocation): Boolean {
            val dateFormat = SimpleDateFormat("M/d/yy", Locale.US)
            val currentDate = Date()

            location.endDate?.let { endDateStr ->
                try {
                    val date = dateFormat.parse(endDateStr)
                    if (date?.before(currentDate) == true) {
                        return true
                    }
                    return false
                } catch (_: Exception) {
                    // Ignore parse errors and fall back to start date check
                }
            }

            if (location.type == DumpsterType.BUILDING_PERMIT) {
                location.startDate?.let { startDateStr ->
                    try {
                        val issueDate = dateFormat.parse(startDateStr)
                        if (issueDate != null) {
                            val threeYearsAgo = java.util.Calendar.getInstance().apply {
                                time = currentDate
                                add(java.util.Calendar.YEAR, -3)
                            }.time

                            if (issueDate.before(threeYearsAgo)) {
                                return true
                            }
                        }
                    } catch (_: Exception) {
                        // Ignore parse errors
                    }
                }
            }

            return false
        }
    }

    init {
        NetworkClient.initialize(context.applicationContext)
    }

    private val api = NetworkClient.socrataApi
    private val arcGisApi = NetworkClient.arcGisApi
    private val geocoder by lazy { Geocoder(context, Locale.US) }
    private val dumpsterDatabase = DumpsterDatabase.getInstance(context)
    private val dumpsterDao = dumpsterDatabase.dumpsterDao()

    fun observeDumpsters(
        centerLat: Double,
        centerLng: Double,
        radiusMiles: Double = DEFAULT_RADIUS_MILES
    ): Flow<List<DumpsterLocation>> {
        return dumpsterDao.observeAll().map { entities ->
            entities
                .map { it.toDomain() }
                .filter { isWithinRadius(it, centerLat, centerLng, radiusMiles) }
        }
    }

    /**
     * Refresh data from network and store it in the local cache.
     *
     * The cache is only replaced by a snapshot that looks complete; any failure
     * leaves the previous snapshot in place so the map never empties out because
     * of a transient upstream error.
     */
    suspend fun refreshDumpsters(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val sources = coroutineScope {
                val buildingPermits = async { fetchBuildingPermits() }
                val streetUsePermits = async { fetchStreetUsePermits() }
                listOf(buildingPermits.await(), streetUsePermits.await())
            }

            val locations = buildSnapshot(sources)
            replaceCache(locations)

            Result.success(Unit)
        } catch (e: CancellationException) {
            // A cancelled refresh (e.g. the ViewModel went away) must not be
            // reported as a data error, and must not be swallowed either.
            throw e
        } catch (e: Exception) {
            android.util.Log.w("DumpsterRepo", "Refresh failed, keeping cached data", e)
            Result.failure(e)
        }
    }

    /**
     * Validate the per-source results and flatten them into the rows to cache.
     */
    private suspend fun buildSnapshot(sources: List<SourceSnapshot>): List<DumpsterLocation> {
        val combined = sources.flatMap { it.locations }
        val rejection = SnapshotGuard.rejectionReason(
            sourceSizes = sources.map { it.locations.size },
            cachedCount = dumpsterDao.count(),
            fetchedCount = combined.size
        )
        if (rejection != null) {
            val failedSources = sources.filter { it.locations.isEmpty() }.map { it.source }
            throw CacheUnusableException(
                if (failedSources.isEmpty()) {
                    "Refusing to replace cache: $rejection"
                } else {
                    "No data returned from ${failedSources.joinToString()}"
                }
            )
        }
        return combined
    }

    /**
     * Swap the cached snapshot for [locations] in a single transaction, so a
     * crash mid-write can't leave the database empty or half-populated.
     */
    private suspend fun replaceCache(locations: List<DumpsterLocation>) = withContext(NonCancellable) {
        val entities = locations.map { it.toEntity() }
        dumpsterDatabase.withTransaction {
            dumpsterDao.clearAll()
            dumpsterDao.upsertAll(entities)
        }
        android.util.Log.d("DumpsterRepo", "Cached ${entities.size} dumpster locations")
    }

    /**
     * Convert ISO date string to short format (M/d/yy).
     * Handles both with and without milliseconds.
     */
    private fun formatDate(isoDate: String?): String? {
        if (isoDate.isNullOrEmpty()) return null
        return try {
            val date = try {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US).parse(isoDate)
            } catch (_: Exception) {
                try {
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(isoDate)
                } catch (_: Exception) {
                    null
                }
            }
            date?.let { SimpleDateFormat("M/d/yy", Locale.US).format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchBuildingPermits(): SourceSnapshot {
        return try {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val threeYearsAgo = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.YEAR, -3)
            }.time
            val threeYearsAgoStr = dateFormat.format(threeYearsAgo)

            val whereClause = "permittypemapped IN ('Building', 'Demolition') AND statuscurrent LIKE '%Issued%' AND issueddate >= '$threeYearsAgoStr'"

            val allPermits = mutableListOf<DumpsterLocation>()
            var offset = 0

            for (page in 1..MAX_PAGES) {
                val batch = api.getBuildingPermits(
                    whereClause = whereClause,
                    limit = SOCRATA_PAGE_SIZE,
                    offset = offset
                )

                allPermits += batch.mapNotNull { permit ->
                    val lat = permit.latitude?.toDoubleOrNull()
                    val lng = permit.longitude?.toDoubleOrNull()
                    if (lat != null && lng != null) {
                        val id = permit.permitNum
                            ?: "building-${permit.address.orEmpty()}-${permit.issuedDate.orEmpty()}-${lat}-${lng}"

                        DumpsterLocation(
                            id = id,
                            latitude = lat,
                            longitude = lng,
                            type = DumpsterType.BUILDING_PERMIT,
                            address = permit.address,
                            description = permit.description ?: permit.permitType,
                            status = permit.status,
                            startDate = formatDate(permit.issuedDate),
                            endDate = formatDate(permit.expiresDate),
                            detailUrl = permit.link?.url
                        )
                    } else null
                }

                if (batch.size < SOCRATA_PAGE_SIZE) break
                offset += SOCRATA_PAGE_SIZE
            }

            val pagesFetched = (offset / SOCRATA_PAGE_SIZE) + 1
            if (pagesFetched >= MAX_PAGES && allPermits.size >= MAX_PAGES * SOCRATA_PAGE_SIZE) {
                // Silently caching a capped snapshot would hide the rest of the
                // dataset, so treat it as a failed refresh instead.
                throw IOException("Socrata result truncated at the $MAX_PAGES page cap")
            }

            android.util.Log.d("DumpsterRepo", "Socrata: fetched ${allPermits.size} building permits ($pagesFetched page(s))")
            SourceSnapshot(SOURCE_BUILDING_PERMITS, allPermits)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("DumpsterRepo", "Error fetching building permits", e)
            throw e
        }
    }

    private suspend fun fetchStreetUsePermits(): SourceSnapshot = coroutineScope {
        try {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            val threeYearsAgo = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.YEAR, -3)
            }.time
            val threeYearsAgoStr = dateFormat.format(threeYearsAgo)

            val dumpsterDeferred = async {
                fetchAllArcGisPages(
                    where = "USE_CODE IN ('31','31B') AND (PERMIT_STATUS = 'Issued' OR PERMIT_STATUS = 'Applied') AND USE_END_DATE > TIMESTAMP '$threeYearsAgoStr'"
                ).map { feature ->
                    // 31B = residential dumpster/storage, 31 = construction/commercial
                    val type = if (feature.attributes.useCode == "31B")
                        DumpsterType.STREET_USE_RESIDENTIAL
                    else
                        DumpsterType.STREET_USE_COMMERCIAL
                    feature to type
                }
            }

            val containerDeferred = async {
                fetchAllArcGisPages(
                    where = "(USE_DESCRIPTION LIKE '%dumpster%' OR USE_DESCRIPTION LIKE '%container%') AND (PERMIT_STATUS = 'Issued' OR PERMIT_STATUS = 'Applied') AND USE_END_DATE > TIMESTAMP '$threeYearsAgoStr'"
                ).map { feature -> feature to DumpsterType.STREET_USE_COMMERCIAL }
            }

            val dumpsters = dumpsterDeferred.await()
            val containers = containerDeferred.await()

            val allPermits = (dumpsters + containers)
                .distinctBy { (feature, _) -> feature.attributes.permitNumber }

            // Batch-query Layer 0 for accurate POINT coordinates
            val permitNumbers = allPermits.mapNotNull { (feature, _) -> feature.attributes.permitNumber }
            val pointLookup = fetchPermitPoints(permitNumbers)
            android.util.Log.d("DumpsterRepo", "Layer 0 point lookup: ${pointLookup.size}/${permitNumbers.size} permits have points")

            val locations = allPermits.mapNotNull { (feature, dumpsterType) ->
                val attributes = feature.attributes
                val geometry = feature.geometry

                // Prefer Layer 0 point > polyline centroid > geocoded address
                val coords = attributes.permitNumber?.let { pointLookup[it] }
                    ?: calculateCentroid(geometry)
                    ?: attributes.address?.let { geocodeAddress(it) }

                val lat = coords?.first
                val lng = coords?.second

                if (lat != null && lng != null) {
                    val id = attributes.permitNumber
                        ?: "street-${attributes.address.orEmpty()}-${attributes.useDescription.orEmpty()}-${lat}-${lng}"

                    DumpsterLocation(
                        id = id,
                        latitude = lat,
                        longitude = lng,
                        type = dumpsterType,
                        address = attributes.address,
                        description = attributes.useDescription
                            ?: attributes.projectDescription
                            ?: attributes.description
                            ?: attributes.permitSubtype,
                        status = attributes.status,
                        startDate = attributes.startDate?.let { epochMs -> Date(epochMs).let { d -> SimpleDateFormat("M/d/yy", Locale.US).format(d) } },
                        endDate = attributes.endDate?.let { epochMs -> Date(epochMs).let { d -> SimpleDateFormat("M/d/yy", Locale.US).format(d) } },
                        detailUrl = null
                    )
                } else null
            }

            SourceSnapshot(SOURCE_STREET_USE, locations)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("DumpsterRepo", "Error fetching from ArcGIS", e)
            throw e
        }
    }

    /**
     * Fetch all pages from an ArcGIS query using resultOffset pagination.
     */
    private suspend fun fetchAllArcGisPages(where: String): List<com.dumpstertracker.app.data.model.ArcGisFeature> {
        val allFeatures = mutableListOf<com.dumpstertracker.app.data.model.ArcGisFeature>()
        var offset = 0
        var pagesFetched = 0

        for (page in 1..MAX_PAGES) {
            val response = arcGisApi.queryPermits(
                where = where,
                limit = ARCGIS_PAGE_SIZE,
                offset = offset
            )
            response.error?.let { error ->
                throw IOException("ArcGIS query rejected (${error.code}): ${error.message}")
            }
            allFeatures += response.features
            pagesFetched = page

            // ArcGIS signals "more rows exist" with exceededTransferLimit; a short
            // page alone is not proof, and a full page alone is not either.
            if (!response.exceededTransferLimit) break
            if (response.features.isEmpty()) break
            offset += ARCGIS_PAGE_SIZE
        }

        if (pagesFetched >= MAX_PAGES) {
            throw IOException("ArcGIS result truncated at the $MAX_PAGES page cap")
        }

        android.util.Log.d("DumpsterRepo", "ArcGIS: fetched ${allFeatures.size} features for query ($pagesFetched page(s))")
        return allFeatures
    }

    /**
     * Batch-query Layer 0 for POINT coordinates keyed by PERMIT_NUMBER.
     * Chunks permit numbers to stay within URL length limits and maxRecordCount.
     */
    private suspend fun fetchPermitPoints(permitNumbers: List<String>): Map<String, Pair<Double, Double>> {
        if (permitNumbers.isEmpty()) return emptyMap()

        val pointMap = mutableMapOf<String, Pair<Double, Double>>()
        val uniquePermits = permitNumbers.distinct()

        // Process in chunks of 200 to avoid overly long WHERE clauses. A full
        // matching chunk can exceed the per-request record cap, so page through
        // each chunk instead of assuming one response holds everything.
        for (chunk in uniquePermits.chunked(POINT_LOOKUP_CHUNK_SIZE)) {
            try {
                val whereClause = "PERMIT_NUMBER IN (${chunk.joinToString(",") { "'$it'" }})"
                var offset = 0

                for (page in 1..MAX_PAGES) {
                    val response = arcGisApi.queryPermitPoints(
                        where = whereClause,
                        limit = POINT_LOOKUP_PAGE_SIZE,
                        offset = offset
                    )
                    response.error?.let { error ->
                        throw IOException("Layer 0 query rejected (${error.code}): ${error.message}")
                    }

                    for (feature in response.features) {
                        val pn = feature.attributes.permitNumber ?: continue
                        val geom = feature.geometry ?: continue
                        val lat = geom.y ?: continue
                        val lng = geom.x ?: continue
                        pointMap[pn] = Pair(lat, lng)
                    }

                    if (!response.exceededTransferLimit || response.features.isEmpty()) break
                    offset += POINT_LOOKUP_PAGE_SIZE
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("DumpsterRepo", "Layer 0 point lookup failed for chunk", e)
            }
        }

        return pointMap
    }

    private fun isWithinRadius(
        location: DumpsterLocation,
        centerLat: Double,
        centerLng: Double,
        radiusMiles: Double
    ): Boolean {
        val results = FloatArray(1)
        Location.distanceBetween(
            centerLat, centerLng,
            location.latitude, location.longitude,
            results
        )
        val distanceMeters = results[0]
        val distanceMiles = distanceMeters / METERS_PER_MILE
        return distanceMiles <= radiusMiles
    }

    private fun calculateCentroid(geometry: ArcGisGeometry?): Pair<Double, Double>? {
        val paths = geometry?.paths ?: return null
        var totalLat = 0.0
        var totalLng = 0.0
        var count = 0

        for (path in paths) {
            for (point in path) {
                val lng = point.getOrNull(0)
                val lat = point.getOrNull(1)
                if (lat != null && lng != null) {
                    totalLat += lat
                    totalLng += lng
                    count++
                }
            }
        }

        return if (count > 0) {
            Pair(totalLat / count, totalLng / count)
        } else {
            null
        }
    }

    private fun geocodeAddress(address: String): Pair<Double, Double>? {
        return try {
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                geocoder.getFromLocationName(address, 1)?.firstOrNull()
            } else {
                @Suppress("DEPRECATION")
                val legacy = geocoder.getFromLocationName(address, 1)
                legacy?.firstOrNull()
            }

            val lat = result?.latitude
            val lng = result?.longitude
            if (lat != null && lng != null) Pair(lat, lng) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun DumpsterLocation.toEntity(): DumpsterLocationEntity {
        return DumpsterLocationEntity(
            id = id,
            latitude = latitude,
            longitude = longitude,
            type = type.name,
            address = address,
            description = description,
            status = status,
            startDate = startDate,
            endDate = endDate,
            detailUrl = detailUrl,
            updatedAt = System.currentTimeMillis()
        )
    }

    private fun DumpsterLocationEntity.toDomain(): DumpsterLocation {
        return DumpsterLocation(
            id = id,
            latitude = latitude,
            longitude = longitude,
            type = DumpsterType.valueOf(type),
            address = address,
            description = description,
            status = status,
            startDate = startDate,
            endDate = endDate,
            detailUrl = detailUrl
        )
    }
}
