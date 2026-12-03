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
    BUILDING_PERMIT,        // Amber marker - Building/Demolition permits
    STREET_USE_RESIDENTIAL, // Teal marker - ROW-STORAGE / Residential containers
    STREET_USE_COMMERCIAL   // Indigo marker - Commercial dumpsters
}

/**
 * Raw response from Building Permits API (dataset 76t5-zqzr)
 */
@JsonClass(generateAdapter = true)
data class BuildingPermitResponse(
    @param:Json(name = "permitnum") val permitNum: String? = null,
    @param:Json(name = "permittypemapped") val permitType: String? = null,
    @param:Json(name = "statuscurrent") val status: String? = null,
    @param:Json(name = "latitude") val latitude: String? = null,
    @param:Json(name = "longitude") val longitude: String? = null,
    @param:Json(name = "description") val description: String? = null,
    @param:Json(name = "originaladdress1") val address: String? = null,
    @param:Json(name = "issueddate") val issuedDate: String? = null,
    @param:Json(name = "expiresdate") val expiresDate: String? = null,
    @param:Json(name = "link") val link: LinkObject? = null
)

/**
 * Link object from Socrata API
 */
@JsonClass(generateAdapter = true)
data class LinkObject(
    @param:Json(name = "url") val url: String? = null
)
