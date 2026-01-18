package com.dumpstertracker.app.data.api

import com.dumpstertracker.app.data.model.BuildingPermitResponse
import com.dumpstertracker.app.data.model.StreetUseResponse
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Retrofit interface for Seattle Open Data (Socrata) API.
 * 
 * Base URL: https://data.seattle.gov/resource/
 * 
 * Building Permits: 76t5-zqzr
 * Street Use Permits: eyde-ia6x
 */
interface SocrataApiService {

    /**
     * Fetch building permits that likely indicate dumpster presence.
     * Filters: Building or Demolition permits with Issued status
     */
    @GET("76t5-zqzr.json")
    suspend fun getBuildingPermits(
        @Query("\$where") whereClause: String = "permittypemapped IN ('Building', 'Demolition') AND statuscurrent LIKE '%Issued%'",
        @Query("\$limit") limit: Int = 1000
    ): List<BuildingPermitResponse>

    /**
     * Fetch street use permits for containers/dumpsters.
     * Filters: Application type contains Container or Dumpster
     */
    @GET("eyde-ia6x.json")
    suspend fun getStreetUsePermits(
        @Query("\$where") whereClause: String = "application_type LIKE '%Container%' OR application_type LIKE '%Dumpster%'",
        @Query("\$limit") limit: Int = 1000
    ): List<StreetUseResponse>
}
