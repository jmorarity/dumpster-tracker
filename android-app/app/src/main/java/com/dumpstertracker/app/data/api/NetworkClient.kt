package com.dumpstertracker.app.data.api

import android.content.Context
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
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
    private const val CACHE_SIZE_BYTES = 10L * 1024L * 1024L // 10MB

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

    @Volatile
    private var initialized = false

    @Volatile
    private var okHttpClient: OkHttpClient? = null

    @Volatile
    private var moshi: Moshi? = null

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return

            val cacheDir = File(context.cacheDir, "http_cache")
            val cache = Cache(cacheDir, CACHE_SIZE_BYTES)

            okHttpClient = OkHttpClient.Builder()
                .cache(cache)
                .addInterceptor(loggingInterceptor)
                .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()

            moshi = Moshi.Builder()
                .add(KotlinJsonAdapterFactory())
                .build()

            initialized = true
        }
    }

    private fun requireClient(): OkHttpClient {
        check(initialized) { "NetworkClient.initialize(context) must be called before use" }
        return okHttpClient!!
    }

    private fun requireMoshi(): Moshi {
        check(initialized) { "NetworkClient.initialize(context) must be called before use" }
        return moshi!!
    }

    val socrataApi: SocrataApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL_SOCRATA)
            .client(requireClient())
            .addConverterFactory(MoshiConverterFactory.create(requireMoshi()))
            .build()
            .create(SocrataApiService::class.java)
    }

    val arcGisApi: ArcGisApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL_ARCGIS)
            .client(requireClient())
            .addConverterFactory(MoshiConverterFactory.create(requireMoshi()))
            .build()
            .create(ArcGisApiService::class.java)
    }
}
