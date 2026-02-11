package com.dumpstertracker.app.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/**
 * Top-level response from ArcGIS FeatureService query
 */
@JsonClass(generateAdapter = true)
data class ArcGisResponse(
    @Json(name = "features") val features: List<ArcGisFeature> = emptyList()
)

/**
 * Individual feature from ArcGIS
 */
@JsonClass(generateAdapter = true)
data class ArcGisFeature(
    @Json(name = "attributes") val attributes: ArcGisAttributes,
    @Json(name = "geometry") val geometry: ArcGisGeometry? = null
)

/**
 * Attributes for a Street Use Permit
 * Maps to fields in SDOT.V_SU_PERMIT_USE_IMPACTS (Layer 2)
 */
@JsonClass(generateAdapter = true)
data class ArcGisAttributes(
    @Json(name = "PERMIT_NUMBER") val permitNumber: String? = null,
    @Json(name = "PERMIT_SUBTYPE") val permitSubtype: String? = null,
    @Json(name = "PERMIT_STATUS") val status: String? = null,
    @Json(name = "USE_CODE") val useCode: String? = null,
    @Json(name = "ADDRESS") val address: String? = null,
    @Json(name = "DESCRIPTION") val description: String? = null, // Sometimes PROJECT_DESCRIPTION or USE_DESCRIPTION
    @Json(name = "PROJECT_DESCRIPTION") val projectDescription: String? = null,
    @Json(name = "USE_DESCRIPTION") val useDescription: String? = null,
    @Json(name = "USE_START_DATE") val startDate: Long? = null, // Epoch ms
    @Json(name = "USE_END_DATE") val endDate: Long? = null      // Epoch ms
)

/**
 * Geometry object. For Layer 2, it is usually paths (Polyline).
 */
@JsonClass(generateAdapter = true)
data class ArcGisGeometry(
    // List of paths, where each path is a list of [lon, lat] coordinates
    @Json(name = "paths") val paths: List<List<List<Double>>>? = null
)
