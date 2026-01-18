package com.dumpstertracker.app.data.repository

import android.location.Location
import com.dumpstertracker.app.data.api.NetworkClient
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.model.DumpsterType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Repository for fetching and filtering dumpster locations from Socrata API.
 */
class DumpsterRepository {

    companion object {
        // Default radius filter in miles (matches Python mock)
        const val DEFAULT_RADIUS_MILES = 2.0
        
        // Seattle default location (Ballard/98117) as fallback
        const val SEATTLE_DEFAULT_LAT = 47.6882
        const val SEATTLE_DEFAULT_LNG = -122.3816
        
        // Meters per mile for distance calculation
        private const val METERS_PER_MILE = 1609.34
    }

    private val api = NetworkClient.socrataApi
    
    // Date formatters for converting ISO dates to short format
    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US)
    private val shortFormat = SimpleDateFormat("M/d/yy", Locale.US)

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
     * Convert ISO date string to short format (M/d/yy)
     */
    private fun formatDate(isoDate: String?): String? {
        if (isoDate == null) return null
        return try {
            val date = isoFormat.parse(isoDate)
            date?.let { shortFormat.format(it) }
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun fetchBuildingPermits(): List<DumpsterLocation> {
        return try {
            api.getBuildingPermits()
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

    private suspend fun fetchStreetUsePermits(): List<DumpsterLocation> {
        return try {
            api.getStreetUsePermits()
                .mapNotNull { permit ->
                    // GeoJSON Point coordinates are [longitude, latitude]
                    val lat = permit.location?.latitude
                    val lng = permit.location?.longitude
                    if (lat != null && lng != null) {
                        DumpsterLocation(
                            latitude = lat,
                            longitude = lng,
                            type = DumpsterType.STREET_USE,
                            address = permit.address,
                            description = permit.business ?: permit.applicationType,
                            status = null,  // Street use doesn't have status field
                            startDate = formatDate(permit.startDate),
                            endDate = formatDate(permit.endDate),
                            detailUrl = null  // No direct link for street use
                        )
                    } else null
                }
        } catch (e: Exception) {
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
}
