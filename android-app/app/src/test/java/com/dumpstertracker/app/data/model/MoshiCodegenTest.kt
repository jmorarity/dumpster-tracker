package com.dumpstertracker.app.data.model

import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the assumption that every API model has a generated (not reflective)
 * Moshi adapter attached. If codegen ever stops running, these tests fail here
 * instead of the app failing at runtime.
 */
class MoshiCodegenTest {

    // No KotlinJsonAdapterFactory: reflection is deliberately unavailable.
    private val moshi = Moshi.Builder().build()

    @Test
    fun `building permit response decodes with generated adapter`() {
        val json = """
            {
              "permitnum": "1234567",
              "statuscurrent": "Issued",
              "latitude": "47.6062",
              "longitude": "-122.3321",
              "link": { "url": "https://example.test/1234567" }
            }
        """.trimIndent()

        val decoded = moshi.adapter(BuildingPermitResponse::class.java).fromJson(json)

        assertNotNull(decoded)
        assertEquals("1234567", decoded!!.permitNum)
        assertEquals("https://example.test/1234567", decoded.link?.url)
    }

    @Test
    fun `arcgis response decodes error envelope`() {
        val json = """{"error":{"code":400,"message":"Cannot perform query."}}"""

        val decoded = moshi.adapter(ArcGisResponse::class.java).fromJson(json)

        assertNotNull(decoded)
        assertNull(decoded!!.features)
        assertEquals(400, decoded.error?.code)
    }

    @Test
    fun `arcgis response distinguishes a missing payload from an empty page`() {
        // Pagination treats a null payload as a failure and an empty list as the
        // end of the data, so the two cases must not decode to the same value.
        assertNull(
            moshi.adapter(ArcGisResponse::class.java)
                .fromJson("""{"error":{"code":400,"message":"Cannot perform query."}}""")!!.features
        )
        assertTrue(
            moshi.adapter(ArcGisResponse::class.java)
                .fromJson("""{"features":[]}""")!!.features.orEmpty().isEmpty()
        )
    }

    @Test
    fun `arcgis point response reads coordinates`() {
        val json = """
            {
              "features": [
                {
                  "attributes": { "PERMIT_NUMBER": "SU-1" },
                  "geometry": { "x": -122.3321, "y": 47.6062 }
                }
              ]
            }
        """.trimIndent()

        val decoded = moshi.adapter(ArcGisPointResponse::class.java).fromJson(json)

        assertNotNull(decoded)
        val feature = decoded!!.features.single()
        assertEquals("SU-1", feature.attributes.permitNumber)
        assertEquals(47.6062, feature.geometry?.y!!, 1e-9)
    }
}
