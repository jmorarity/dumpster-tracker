package com.dumpstertracker.app.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/**
 * Represents a dumpster location from either Building Permits or Street Use datasets.
 */
data class DumpsterLocation(
    val latitude: Double,
    val longitude: Double,
    val type: DumpsterType,
    val description: String? = null
)

enum class DumpsterType {
    BUILDING_PERMIT,  // Orange marker - inferred from building/demolition permits
    STREET_USE        // Blue marker - direct container/dumpster permits
}

/**
 * Raw response from Building Permits API (dataset 76t5-zqzr)
 */
@JsonClass(generateAdapter = true)
data class BuildingPermitResponse(
    @Json(name = "permittypemapped") val permitType: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "latitude") val latitude: String? = null,
    @Json(name = "longitude") val longitude: String? = null,
    @Json(name = "description") val description: String? = null
)

/**
 * Raw response from Street Use API (dataset eyde-ia6x)
 * Handles nested location object
 */
@JsonClass(generateAdapter = true)
data class StreetUseResponse(
    @Json(name = "application_type") val applicationType: String? = null,
    @Json(name = "location") val location: LocationObject? = null,
    @Json(name = "use_description") val useDescription: String? = null
)

@JsonClass(generateAdapter = true)
data class LocationObject(
    @Json(name = "latitude") val latitude: String? = null,
    @Json(name = "longitude") val longitude: String? = null
)
