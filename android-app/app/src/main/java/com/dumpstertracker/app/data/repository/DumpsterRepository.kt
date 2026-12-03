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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Raised when a refresh produced data too incomplete to replace the cache with.
 * The previously cached snapshot is left untouched.
 */
class CacheUnusableException(message: String) : IOException(message)

/** One source's contribution to a refresh. */
private data class SourceSnapshot(
    val source: String,
    val idPrefix: String,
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

        /**
         * Row IDs are prefixed with their source. Before this, a Socrata permit
         * number and an SDOT permit number that happened to match collided on
         * the primary key and one of them was silently overwritten.
         */
        private const val ID_PREFIX_BUILDING = "bp"
        private const val ID_PREFIX_STREET_USE = "su"

        private const val SOURCE_BUILDING_PERMITS = "Seattle building permits"
        private const val SOURCE_STREET_USE = "SDOT street use permits"

        /** Every prefix [buildSnapshot] can produce; used to scope cache comparisons. */
        private val KNOWN_ID_PREFIXES = setOf(ID_PREFIX_BUILDING, ID_PREFIX_STREET_USE)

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

        /**
         * How long a snapshot stays authoritative. Permit data changes on the
         * order of days, so refetching on every cold start is wasteful.
         */
        private const val CACHE_TTL_MILLIS = 6L * 60L * 60L * 1000L

        /**
         * Upper bound on a single reverse-geocode. The API 33+ listener is not
         * guaranteed to fire, and one unresponsive lookup must not stall refresh.
         */
        private const val GEOCODE_TIMEOUT_MILLIS = 5_000L

        fun isExpired(location: DumpsterLocation): Boolean = PermitDates.isExpired(
            endDate = location.endDate,
            startDate = location.startDate,
            isBuildingPermit = location.type == DumpsterType.BUILDING_PERMIT
        )
    }

    init {
        NetworkClient.initialize(context.applicationContext)
    }

    private val api = NetworkClient.socrataApi
    private val arcGisApi = NetworkClient.arcGisApi
    private val geocoder by lazy { Geocoder(context, Locale.US) }
    private val dumpsterDatabase = DumpsterDatabase.getInstance(context)
    private val dumpsterDao = dumpsterDatabase.dumpsterDao()

    /** True when the cached snapshot is old enough to be worth re-fetching. */
    suspend fun isCacheStale(): Boolean = withContext(Dispatchers.IO) {
        val newest = dumpsterDao.newestUpdate() ?: return@withContext true
        System.currentTimeMillis() - newest > CACHE_TTL_MILLIS
    }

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
        // De-duplicate within each source before judging it: Room's REPLACE
        // conflict strategy would drop the duplicates anyway, so counting them
        // would let a source look healthier than the rows it actually stores.
        val sourceIds = sources.associate { source ->
            source.idPrefix to source.locations.mapTo(mutableSetOf()) { it.id }
        }
        val fetchedUniqueCount = sources.flatMap { source -> source.locations.map { it.id } }
            .toSet()
            .size

        // Only rows this build can produce are comparable; a cache left over
        // from a build that used different ID prefixes must not veto a refresh.
        val cachedIds = SnapshotGuard.countBySource(dumpsterDao.allIds())
            .filterKeys { it in KNOWN_ID_PREFIXES }
        val cachedCount = cachedIds.values.sum()

        val rejection = SnapshotGuard.rejectionReason(
            sourceIds = sourceIds,
            cachedIds = cachedIds,
            fetchedUniqueCount = fetchedUniqueCount,
            cachedCount = cachedCount
        )
        if (rejection != null) {
            throw CacheUnusableException("Refusing to replace cache: $rejection")
        }

        // One row per ID: REPLACE would otherwise keep an arbitrary winner.
        return sources.flatMap { it.locations }.distinctBy { it.id }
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

    private suspend fun fetchBuildingPermits(): SourceSnapshot {
        return try {
            val threeYearsAgoStr = PermitDates.threeYearsAgoIsoDate()

            val whereClause = "permittypemapped IN ('Building', 'Demolition') AND statuscurrent LIKE '%Issued%' AND issueddate >= '$threeYearsAgoStr'"

            val allPermits = mutableListOf<DumpsterLocation>()
            var offset = 0
            var pagesFetched = 0
            var truncated = false

            for (page in 1..MAX_PAGES) {
                val batch = api.getBuildingPermits(
                    whereClause = whereClause,
                    limit = SOCRATA_PAGE_SIZE,
                    offset = offset
                )
                pagesFetched = page

                allPermits += batch.mapNotNull { permit ->
                    val lat = permit.latitude?.toDoubleOrNull()
                    val lng = permit.longitude?.toDoubleOrNull()
                    if (lat != null && lng != null) {
                        // Namespaced: a Socrata permit number and an SDOT permit
                        // number are different identifiers from different systems.
                        val id = permit.permitNum?.let { "${ID_PREFIX_BUILDING}-$it" }
                            ?: "$ID_PREFIX_BUILDING-${permit.address.orEmpty()}-${permit.issuedDate.orEmpty()}-$lat-$lng"

                        DumpsterLocation(
                            id = id,
                            latitude = lat,
                            longitude = lng,
                            type = DumpsterType.BUILDING_PERMIT,
                            address = permit.address,
                            description = permit.description ?: permit.permitType,
                            status = permit.status,
                            startDate = PermitDates.shortFromIso(permit.issuedDate),
                            endDate = PermitDates.shortFromIso(permit.expiresDate),
                            detailUrl = permit.link?.url
                        )
                    } else null
                }

                // Judge on the raw page size: a page whose rows were all dropped
                // for missing coordinates still means more rows are waiting, so
                // stopping on the mapped count would silently truncate.
                if (batch.size < SOCRATA_PAGE_SIZE) break
                offset += SOCRATA_PAGE_SIZE
                if (page == MAX_PAGES) truncated = true
            }

            if (truncated) {
                // Silently caching a capped snapshot would hide the rest of the
                // dataset, so treat it as a failed refresh instead.
                throw IOException("Socrata result truncated at the $MAX_PAGES page cap")
            }

            android.util.Log.d("DumpsterRepo", "Socrata: fetched ${allPermits.size} building permits ($pagesFetched page(s))")
            SourceSnapshot(SOURCE_BUILDING_PERMITS, ID_PREFIX_BUILDING, allPermits)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("DumpsterRepo", "Error fetching building permits", e)
            throw e
        }
    }

    private suspend fun fetchStreetUsePermits(): SourceSnapshot = coroutineScope {
        try {
            val threeYearsAgoStr = PermitDates.threeYearsAgoArcGisTimestamp()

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
                    val id = attributes.permitNumber?.let { "$ID_PREFIX_STREET_USE-$it" }
                        ?: "$ID_PREFIX_STREET_USE-${attributes.address.orEmpty()}-${attributes.useDescription.orEmpty()}-$lat-$lng"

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
                        startDate = PermitDates.shortFromEpochMillis(attributes.startDate),
                        endDate = PermitDates.shortFromEpochMillis(attributes.endDate),
                        detailUrl = null
                    )
                } else null
            }

            SourceSnapshot(SOURCE_STREET_USE, ID_PREFIX_STREET_USE, locations)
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
            pagesFetched = page

            // A null `features` field is a missing payload, not an empty result.
            val features = response.features
                ?: throw IOException("ArcGIS response for page $page had no features field")

            allFeatures += features

            // ArcGIS signals "more rows exist" with exceededTransferLimit; a short
            // page alone is not proof, and a full page alone is not either. Only
            // an explicit "no more rows" ends the loop, so an empty page with the
            // flag still set is retried once past the offset rather than trusted.
            if (!response.exceededTransferLimit) return allFeatures
            if (features.isEmpty() && page > 1) {
                throw IOException("ArcGIS kept signalling more rows but page $page was empty")
            }
            offset += ARCGIS_PAGE_SIZE
        }

        throw IOException("ArcGIS result truncated at the $MAX_PAGES page cap")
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

                    if (!response.exceededTransferLimit) break
                    if (page == MAX_PAGES) {
                        throw IOException("Layer 0 point lookup truncated at the $MAX_PAGES page cap")
                    }
                    if (response.features.isEmpty()) break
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

    private suspend fun geocodeAddress(address: String): Pair<Double, Double>? {
        return try {
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // The listener is not guaranteed to fire if the platform request
                // stalls; bound it so one address cannot hang the whole refresh.
                withTimeoutOrNull(GEOCODE_TIMEOUT_MILLIS) {
                    suspendCancellableCoroutine { continuation ->
                        geocoder.getFromLocationName(
                            address,
                            1,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<android.location.Address>) {
                                    continuation.resume(addresses.firstOrNull())
                                }

                                override fun onError(errorMessage: String?) {
                                    continuation.resume(null)
                                }
                            }
                        )
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                withContext(Dispatchers.IO) {
                    geocoder.getFromLocationName(address, 1)?.firstOrNull()
                }
            }

            val lat = result?.latitude
            val lng = result?.longitude
            if (lat != null && lng != null) Pair(lat, lng) else null
        } catch (e: CancellationException) {
            throw e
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
