package com.dumpstertracker.app.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/**
 * Top-level response from ArcGIS FeatureService query
 */
@JsonClass(generateAdapter = true)
data class ArcGisResponse(
    // Nullable: ArcGIS omits the field entirely on some error/rejected payloads,
    // and "absent" must not be confused with "this page has no rows".
    @param:Json(name = "features") val features: List<ArcGisFeature>? = null,
    @param:Json(name = "error") val error: ArcGisError? = null,
    @param:Json(name = "exceededTransferLimit") val exceededTransferLimit: Boolean = false
)

/**
 * Error envelope ArcGIS returns instead of `features` when a query is rejected.
 * Without this the payload decodes to an empty feature list and looks like
 * "no permits found" rather than a failed request.
 */
@JsonClass(generateAdapter = true)
data class ArcGisError(
    @param:Json(name = "code") val code: Int? = null,
    @param:Json(name = "message") val message: String? = null
)

/**
 * Individual feature from ArcGIS
 */
@JsonClass(generateAdapter = true)
data class ArcGisFeature(
    @param:Json(name = "attributes") val attributes: ArcGisAttributes,
    @param:Json(name = "geometry") val geometry: ArcGisGeometry? = null
)

/**
 * Attributes for a Street Use Permit
 * Maps to fields in SDOT.V_SU_PERMIT_USE_IMPACTS (Layer 2)
 */
@JsonClass(generateAdapter = true)
data class ArcGisAttributes(
    @param:Json(name = "PERMIT_NUMBER") val permitNumber: String? = null,
    @param:Json(name = "PERMIT_SUBTYPE") val permitSubtype: String? = null,
    @param:Json(name = "PERMIT_STATUS") val status: String? = null,
    @param:Json(name = "USE_CODE") val useCode: String? = null,
    @param:Json(name = "ADDRESS") val address: String? = null,
    @param:Json(name = "DESCRIPTION") val description: String? = null, // Sometimes PROJECT_DESCRIPTION or USE_DESCRIPTION
    @param:Json(name = "PROJECT_DESCRIPTION") val projectDescription: String? = null,
    @param:Json(name = "USE_DESCRIPTION") val useDescription: String? = null,
    @param:Json(name = "USE_START_DATE") val startDate: Long? = null, // Epoch ms
    @param:Json(name = "USE_END_DATE") val endDate: Long? = null      // Epoch ms
)

/**
 * Geometry object. For Layer 2, it is usually paths (Polyline).
 */
@JsonClass(generateAdapter = true)
data class ArcGisGeometry(
    // List of paths, where each path is a list of [lon, lat] coordinates
    @param:Json(name = "paths") val paths: List<List<List<Double>>>? = null
)

/**
 * Top-level response from ArcGIS Layer 0 (point geometry).
 */
@JsonClass(generateAdapter = true)
data class ArcGisPointResponse(
    @param:Json(name = "features") val features: List<ArcGisPointFeature> = emptyList(),
    @param:Json(name = "error") val error: ArcGisError? = null,
    @param:Json(name = "exceededTransferLimit") val exceededTransferLimit: Boolean = false
)

/**
 * Individual feature with POINT geometry from Layer 0.
 */
@JsonClass(generateAdapter = true)
data class ArcGisPointFeature(
    @param:Json(name = "attributes") val attributes: ArcGisPointAttributes,
    @param:Json(name = "geometry") val geometry: ArcGisPointGeometry? = null
)

/**
 * Minimal attributes for Layer 0 point lookup (just the join key).
 */
@JsonClass(generateAdapter = true)
data class ArcGisPointAttributes(
    @param:Json(name = "PERMIT_NUMBER") val permitNumber: String? = null
)

/**
 * POINT geometry (x/y) from Layer 0.
 */
@JsonClass(generateAdapter = true)
data class ArcGisPointGeometry(
    @param:Json(name = "x") val x: Double? = null,  // longitude
    @param:Json(name = "y") val y: Double? = null   // latitude
)
