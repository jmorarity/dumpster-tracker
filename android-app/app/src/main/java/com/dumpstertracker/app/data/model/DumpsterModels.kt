package com.dumpstertracker.app.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/**
 * Represents a dumpster location from either Building Permits or Street Use datasets.
 */
data class DumpsterLocation(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val type: DumpsterType,
    val address: String? = null,
    val description: String? = null,
    val status: String? = null,
    val startDate: String? = null,  // Issued date or comment period start
    val endDate: String? = null,    // Expires date or comment period end
    val detailUrl: String? = null   // Link to full permit details
)

enum class DumpsterType {
    BUILDING_PERMIT,      // Orange marker - Building/Demolition permits
    STREET_USE_RESIDENTIAL, // Blue marker - ROW-STORAGE / Residential containers
    STREET_USE_COMMERCIAL   // Green marker - Commercial dumpsters
}

/**
 * Raw response from Building Permits API (dataset 76t5-zqzr)
 */
@JsonClass(generateAdapter = true)
data class BuildingPermitResponse(
    @Json(name = "permitnum") val permitNum: String? = null,
    @Json(name = "permittypemapped") val permitType: String? = null,
    @Json(name = "statuscurrent") val status: String? = null,
    @Json(name = "latitude") val latitude: String? = null,
    @Json(name = "longitude") val longitude: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "originaladdress1") val address: String? = null,
    @Json(name = "issueddate") val issuedDate: String? = null,
    @Json(name = "expiresdate") val expiresDate: String? = null,
    @Json(name = "link") val link: LinkObject? = null
)

/**
 * Link object from Socrata API
 */
@JsonClass(generateAdapter = true)
data class LinkObject(
    @Json(name = "url") val url: String? = null
)

/**
 * Raw response from Street Use API (dataset 64p7-33q3)
 * Updated to use SDOT Street Use Permit Data Model
 */
@JsonClass(generateAdapter = true)
data class StreetUseResponse(
    // New fields for dataset 64p7-33q3
    @Json(name = "permit_type") val permitType: String? = null,
    @Json(name = "permit_subtype") val permitSubtype: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "issue_date") val issueDate: String? = null,
    @Json(name = "expiration_date") val expirationDate: String? = null,
    @Json(name = "latitude") val latitude: String? = null,
    @Json(name = "longitude") val longitude: String? = null,
    @Json(name = "original_address_1") val address: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "permit_alias") val permitAlias: String? = null,
    
    // Legacy fields (eyde-ia6x)
    @Json(name = "application_type") val applicationType: String? = null,
    @Json(name = "location") val location: GeoJsonPoint? = null,
    @Json(name = "start_of_public_comment_period") val oldStartDate: String? = null
)

/**
 * GeoJSON Point object - coordinates are [longitude, latitude]
 */
@JsonClass(generateAdapter = true)
data class GeoJsonPoint(
    @Json(name = "type") val type: String? = null,
    @Json(name = "coordinates") val coordinates: List<Double>? = null
) {
    val longitude: Double? get() = coordinates?.getOrNull(0)
    val latitude: Double? get() = coordinates?.getOrNull(1)
}
