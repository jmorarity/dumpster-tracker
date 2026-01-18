package com.dumpstertracker.app.data.api

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Singleton for network client configuration.
 * 
 * TODO: Revisit data access strategy - currently using unauthenticated Socrata access
 * which has lower rate limits (~1000 req/hour). Consider registering an app token
 * if throttling becomes an issue.
 */
object NetworkClient {

    private const val BASE_URL_SOCRATA = "https://data.seattle.gov/resource/"
    private const val BASE_URL_ARCGIS = "https://services.arcgis.com/ZOyb2t4B0UYuYNYH/arcgis/rest/services/SU_Permit_Data_Model_Relationships/FeatureServer/"
    private const val TIMEOUT_SECONDS = 30L

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(loggingInterceptor)
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    val socrataApi: SocrataApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL_SOCRATA)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(SocrataApiService::class.java)
    }

    val arcGisApi: ArcGisApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL_ARCGIS)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(ArcGisApiService::class.java)
    }
}
