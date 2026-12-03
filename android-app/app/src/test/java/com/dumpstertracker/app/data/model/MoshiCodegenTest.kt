package com.dumpstertracker.app.data.model

import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        assertTrue(decoded!!.features.isEmpty())
        assertEquals(400, decoded.error?.code)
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
