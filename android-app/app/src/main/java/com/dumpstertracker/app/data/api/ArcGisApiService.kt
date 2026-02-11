package com.dumpstertracker.app.data.api

import com.dumpstertracker.app.data.model.ArcGisResponse
import com.dumpstertracker.app.data.model.ArcGisPointResponse
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Retrofit interface for ArcGIS FeatureServer (SDOT Street Use Permits).
 * Base URL: https://services.arcgis.com/ZOyb2t4B0UYuYNYH/arcgis/rest/services/SU_Permit_Data_Model_Relationships/FeatureServer/
 */
interface ArcGisApiService {

    /**
     * Query Layer 2 (Use Impacts) for dumpsters.
     * Uses WGS84 output (outSR=4326).
     */
    @GET("2/query")
    suspend fun queryPermits(
        @Query("where") where: String,
        @Query("outFields") outFields: String = "PERMIT_NUMBER,PERMIT_SUBTYPE,PERMIT_STATUS,USE_CODE,ADDRESS,PROJECT_DESCRIPTION,USE_DESCRIPTION,USE_START_DATE,USE_END_DATE",
        @Query("returnGeometry") returnGeometry: Boolean = true,
        @Query("outSR") outSR: String = "4326",
        @Query("f") format: String = "json",
        @Query("resultRecordCount") limit: Int = 2000,
        @Query("resultOffset") offset: Int = 0
    ): ArcGisResponse

    /**
     * Query Layer 0 (Permits) for POINT geometry.
     * Used to look up accurate point coordinates for permits found via Layer 2.
     */
    @GET("0/query")
    suspend fun queryPermitPoints(
        @Query("where") where: String,
        @Query("outFields") outFields: String = "PERMIT_NUMBER",
        @Query("returnGeometry") returnGeometry: Boolean = true,
        @Query("outSR") outSR: String = "4326",
        @Query("f") format: String = "json",
        @Query("resultRecordCount") limit: Int = 2000,
        @Query("resultOffset") offset: Int = 0
    ): ArcGisPointResponse
}
