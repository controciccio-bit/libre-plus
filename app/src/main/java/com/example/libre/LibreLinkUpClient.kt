package com.example.libre

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class LibreLoginRequest(
    val email: String,
    val password: String
)

@JsonClass(generateAdapter = true)
data class LibreApiError(
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class LibreLoginResponse(
    val status: Int = -1,
    val data: LibreLoginData? = null,
    val error: LibreApiError? = null
)

@JsonClass(generateAdapter = true)
data class LibreLoginData(
    val user: LibreUser? = null,
    val authTicket: LibreAuthTicket? = null,
    val redirect: Boolean? = null,
    val region: String? = null,
    val minimumVersion: String? = null
)

@JsonClass(generateAdapter = true)
data class LibreUser(
    val id: String? = null,
    val email: String? = null
)

@JsonClass(generateAdapter = true)
data class LibreAuthTicket(
    val token: String? = null,
    val expires: Long? = null
)

@JsonClass(generateAdapter = true)
data class LibreConnectionsResponse(
    val status: Int = -1,
    val data: List<LibrePatientConnection>? = null,
    val error: LibreApiError? = null
)

@JsonClass(generateAdapter = true)
data class LibrePatientConnection(
    val patientId: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val targetLow: Int? = null,
    val targetHigh: Int? = null,
    val glucoseMeasurement: LibreGraphMeasurement? = null
)

@JsonClass(generateAdapter = true)
data class LibreGraphResponse(
    val status: Int = -1,
    val data: LibreGraphData? = null,
    val error: LibreApiError? = null
)

@JsonClass(generateAdapter = true)
data class LibreGraphData(
    val connection: LibrePatientConnection? = null,
    val graphData: List<LibreGraphMeasurement>? = null
)

@JsonClass(generateAdapter = true)
data class LibreGraphMeasurement(
    val FactoryTimestamp: String? = null,
    val Timestamp: String? = null,
    val Value: Double? = null,
    val ValueInMgDl: Int? = null,
    val TrendArrow: Int? = null,
    val TrendMessage: String? = null
)

interface LibreLinkUpApi {

    @POST("llu/auth/login")
    suspend fun login(
        @Header("product") product: String = LibreLinkUpClient.PRODUCT_ANDROID,
        @Header("version") version: String = LibreLinkUpClient.activeVersion,
        @Header("Accept") accept: String = "application/json",
        @Header("Content-Type") contentType: String = "application/json",
        @Header("Cache-Control") cacheControl: String = "no-cache",
        @Header("User-Agent") userAgent: String = "LibreLinkUp/${LibreLinkUpClient.activeVersion} (Android)",
        @Body request: LibreLoginRequest
    ): Response<LibreLoginResponse>

    @GET("llu/connections")
    suspend fun getConnections(
        @Header("product") product: String = LibreLinkUpClient.PRODUCT_ANDROID,
        @Header("version") version: String = LibreLinkUpClient.activeVersion,
        @Header("Accept") accept: String = "application/json",
        @Header("Cache-Control") cacheControl: String = "no-cache",
        @Header("User-Agent") userAgent: String = "LibreLinkUp/${LibreLinkUpClient.activeVersion} (Android)",
        @Header("Authorization") token: String,
        @Header("Account-Id") accountIdHash: String
    ): Response<LibreConnectionsResponse>

    @GET("llu/connections/{patientId}/graph")
    suspend fun getGraphData(
        @Path("patientId") patientId: String,
        @Header("product") product: String = LibreLinkUpClient.PRODUCT_ANDROID,
        @Header("version") version: String = LibreLinkUpClient.activeVersion,
        @Header("Accept") accept: String = "application/json",
        @Header("Cache-Control") cacheControl: String = "no-cache",
        @Header("User-Agent") userAgent: String = "LibreLinkUp/${LibreLinkUpClient.activeVersion} (Android)",
        @Header("Authorization") token: String,
        @Header("Account-Id") accountIdHash: String
    ): Response<LibreGraphResponse>
}

object LibreLinkUpClient {
    const val PRODUCT_ANDROID = "llu.android"
    const val DEFAULT_LLU_VERSION = "4.17.0"
    const val GLOBAL_BASE_URL = "https://api.libreview.io/"

    @Volatile
    var activeVersion: String = DEFAULT_LLU_VERSION

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val loginResponseAdapter = moshi.adapter(LibreLoginResponse::class.java)
    private val connectionsResponseAdapter = moshi.adapter(LibreConnectionsResponse::class.java)

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun baseUrlForRegion(region: String): String {
        val code = region.trim().uppercase()
        return when (code) {
            "", "AUTO", "GLOBAL" -> GLOBAL_BASE_URL
            "US", "DE", "FR", "EU", "EU2", "AP", "AU", "JP", "CA", "AE", "LA", "RU", "CN" ->
                "https://api-${code.lowercase()}.libreview.io/"
            else -> {
                if (code.matches(Regex("[A-Z0-9]{2,5}"))) {
                    "https://api-${code.lowercase()}.libreview.io/"
                } else {
                    GLOBAL_BASE_URL
                }
            }
        }
    }

    fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun parseLoginErrorBody(rawBody: String?): LibreLoginResponse? {
        if (rawBody.isNullOrBlank()) return null
        return runCatching { loginResponseAdapter.fromJson(rawBody) }.getOrNull()
    }

    fun parseConnectionsErrorBody(rawBody: String?): LibreConnectionsResponse? {
        if (rawBody.isNullOrBlank()) return null
        return runCatching { connectionsResponseAdapter.fromJson(rawBody) }.getOrNull()
    }

    fun create(regionBaseUrl: String = GLOBAL_BASE_URL): LibreLinkUpApi {
        return Retrofit.Builder()
            .baseUrl(regionBaseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(LibreLinkUpApi::class.java)
    }
}
