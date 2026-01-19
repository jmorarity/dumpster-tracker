package com.dumpstertracker.app.data.repository

import android.location.Location
import com.dumpstertracker.app.data.api.NetworkClient
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.model.DumpsterType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Repository for fetching and filtering dumpster locations from multiple data sources:
 * - Seattle Open Data (Socrata): Building Permits
 * - ArcGIS FeatureServer: Street Use Permits (SDOT)
 */
class DumpsterRepository {

    companion object {
        // Default radius filter in miles
        const val DEFAULT_RADIUS_MILES = 5.0
        
        // Seattle default location (Ballard/98117) as fallback
        const val SEATTLE_DEFAULT_LAT = 47.6882
        const val SEATTLE_DEFAULT_LNG = -122.3816
        
        // Meters per mile for distance calculation
        private const val METERS_PER_MILE = 1609.34
    }

    private val api = NetworkClient.socrataApi
    private val arcGisApi = NetworkClient.arcGisApi

    /**
     * Fetch all dumpster locations from both data sources.
     * Filters results to within [radiusMiles] of [centerLat]/[centerLng].
     */
    suspend fun getDumpsterLocations(
        centerLat: Double,
        centerLng: Double,
        radiusMiles: Double = DEFAULT_RADIUS_MILES
    ): Result<List<DumpsterLocation>> = withContext(Dispatchers.IO) {
        try {
            // Fetch both datasets in parallel
            val buildingPermitsDeferred = async { fetchBuildingPermits() }
            val streetUseDeferred = async { fetchStreetUsePermits() }

            val buildingPermits = buildingPermitsDeferred.await()
            val streetUse = streetUseDeferred.await()

            // Combine and filter by radius
            val allLocations = (buildingPermits + streetUse)
                .filter { isWithinRadius(it, centerLat, centerLng, radiusMiles) }

            Result.success(allLocations)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Convert ISO date string to short format (M/d/yy).
     * Handles both with and without milliseconds.
     */
    private fun formatDate(isoDate: String?): String? {
        if (isoDate.isNullOrEmpty()) return null
        return try {
            // SimpleDateFormat is not thread-safe, so we create instances locally.
            // Try with millis first, then without.
            val date = try {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US).parse(isoDate)
            } catch (e: Exception) {
                try {
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).parse(isoDate)
                } catch (e2: Exception) {
                    null
                }
            }
            date?.let { SimpleDateFormat("M/d/yy", Locale.US).format(it) }
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun fetchBuildingPermits(): List<DumpsterLocation> {
        return try {
            // Filter to permits issued within the last 3 years
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val threeYearsAgo = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.YEAR, -3)
            }.time
            val threeYearsAgoStr = dateFormat.format(threeYearsAgo)
            
            val whereClause = "permittypemapped IN ('Building', 'Demolition') AND statuscurrent LIKE '%Issued%' AND issueddate >= '$threeYearsAgoStr'"
            
            api.getBuildingPermits(whereClause)
                .mapNotNull { permit ->
                    val lat = permit.latitude?.toDoubleOrNull()
                    val lng = permit.longitude?.toDoubleOrNull()
                    if (lat != null && lng != null) {
                        DumpsterLocation(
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
        } catch (e: Exception) {
            emptyList()
        }
    }

    private suspend fun fetchStreetUsePermits(): List<DumpsterLocation> = coroutineScope {
        try {
            // Fetch both residential and commercial dumpsters in parallel from ArcGIS
            // USE_CODE 31B = "Stand dumpster in right-of-way"
            // Include both 'Issued' and 'Applied' permits (active and pending)
            // Filter by end date to permits within last 3 years (local filter hides expired)
            // ArcGIS requires TIMESTAMP format for date comparisons
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            val threeYearsAgo = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.YEAR, -3)
            }.time
            val threeYearsAgoStr = dateFormat.format(threeYearsAgo)
            
            val dumpsterDeferred = async { 
                arcGisApi.queryPermits(
                    where = "USE_CODE = '31B' AND (PERMIT_STATUS = 'Issued' OR PERMIT_STATUS = 'Applied') AND USE_END_DATE > TIMESTAMP '$threeYearsAgoStr'"
                ).features.map { feature -> feature to DumpsterType.STREET_USE_RESIDENTIAL }
            }
            
            // Also search for container-related permits via description
            val containerDeferred = async { 
                arcGisApi.queryPermits(
                    where = "(USE_DESCRIPTION LIKE '%dumpster%' OR USE_DESCRIPTION LIKE '%container%') AND (PERMIT_STATUS = 'Issued' OR PERMIT_STATUS = 'Applied') AND USE_END_DATE > TIMESTAMP '$threeYearsAgoStr'"
                ).features.map { feature -> feature to DumpsterType.STREET_USE_COMMERCIAL }
            }
            
            val dumpsters = dumpsterDeferred.await()
            val containers = containerDeferred.await()
            
            // Combine and deduplicate by permit number
            val allPermits = (dumpsters + containers)
                .distinctBy { (feature, _) -> feature.attributes.permitNumber }
            
            allPermits.mapNotNull { (feature, dumpsterType) ->
                val attributes = feature.attributes
                val geometry = feature.geometry
                
                // Get the first point of the first path
                val firstPath = geometry?.paths?.firstOrNull()
                val firstPoint = firstPath?.firstOrNull()
                
                val lng = firstPoint?.getOrNull(0)
                val lat = firstPoint?.getOrNull(1)
                
                if (lat != null && lng != null) {
                    DumpsterLocation(
                        latitude = lat,
                        longitude = lng,
                        type = dumpsterType,
                        address = attributes.address,
                        description = attributes.useDescription 
                            ?: attributes.projectDescription 
                            ?: attributes.description 
                            ?: attributes.permitSubtype,
                        status = attributes.status,
                        startDate = attributes.startDate?.let { epochMs -> java.util.Date(epochMs).let { d -> SimpleDateFormat("M/d/yy", Locale.US).format(d) } },
                        endDate = attributes.endDate?.let { epochMs -> java.util.Date(epochMs).let { d -> SimpleDateFormat("M/d/yy", Locale.US).format(d) } },
                        detailUrl = null 
                    )
                } else null
            }
        } catch (e: Exception) {
            android.util.Log.e("DumpsterRepo", "Error fetching from ArcGIS", e)
            emptyList()
        }
    }

    /**
     * Check if a location is within the specified radius using Android's Location.distanceBetween.
     */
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

    /**
     * Check if a permit has expired by comparing endDate to current date.
     * For building permits without an end date, check if issued more than 3 years ago.
     * Note: The 3-year filter is also applied at the API level, so this is a local refinement.
     */
    fun isExpired(location: DumpsterLocation): Boolean {
        val dateFormat = SimpleDateFormat("M/d/yy", Locale.US)
        val currentDate = java.util.Date()
        
        // Check if endDate is in the past
        location.endDate?.let { endDateStr ->
            try {
                val date = dateFormat.parse(endDateStr)
                if (date?.before(currentDate) == true) {
                    return true
                }
                // If we have a valid end date that's in the future, not expired
                return false
            } catch (e: Exception) {
                // Ignore parse errors, fall through to startDate check
            }
        }
        
        // For permits without end date (mainly building permits), 
        // check if issued more than 3 years ago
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
                } catch (e: Exception) {
                    // Ignore parse errors
                }
            }
        }
        
        return false
    }
}
