package com.dumpstertracker.app.data.api

import com.dumpstertracker.app.data.model.BuildingPermitResponse
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Retrofit interface for Seattle Open Data (Socrata) API.
 * 
 * Base URL: https://data.seattle.gov/resource/
 * 
 * Building Permits: 76t5-zqzr (Active)
 * 
 * NOTE: Street Use Permits have been migrated to ArcGIS.
 * See ArcGisApiService for dumpster/container permit queries.
 */
interface SocrataApiService {

    /**
     * Fetch building permits that likely indicate dumpster presence.
     * Filters: Building or Demolition permits with Issued status
     * Date filter should be passed dynamically to limit to recent permits.
     */
    @GET("76t5-zqzr.json")
    suspend fun getBuildingPermits(
        @Query("\$where") whereClause: String,
        @Query("\$limit") limit: Int = 2000,
        @Query("\$offset") offset: Int = 0,
        @Query("\$order") order: String = "permitnum"
    ): List<BuildingPermitResponse>
}
