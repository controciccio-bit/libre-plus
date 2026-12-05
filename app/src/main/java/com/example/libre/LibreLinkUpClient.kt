package com.example.libre

import com.squareup.moshi.JsonClass
import okhttp3.OkHttpClient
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
data class LibreLoginResponse(
    val status: Int,
    val data: LibreLoginData? = null
)

@JsonClass(generateAdapter = true)
data class LibreLoginData(
    val user: LibreUser? = null,
    val authTicket: LibreAuthTicket? = null,
    val redirect: Boolean? = null,
    val region: String? = null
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
    val status: Int,
    val data: List<LibrePatientConnection>? = null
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
    val status: Int,
    val data: LibreGraphData? = null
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
        @Header("Product") product: String = "llu.android",
        @Header("Version") version: String = "4.12.0",
        @Header("Accept") accept: String = "application/json",
        @Header("Content-Type") contentType: String = "application/json",
        @Header("User-Agent") userAgent: String = "Mozilla/5.0",
        @Body request: LibreLoginRequest
    ): LibreLoginResponse

    @GET("llu/connections")
    suspend fun getConnections(
        @Header("Product") product: String = "llu.android",
        @Header("Version") version: String = "4.12.0",
        @Header("Accept") accept: String = "application/json",
        @Header("Authorization") token: String,
        @Header("Account-Id") accountIdHash: String
    ): LibreConnectionsResponse

    @GET("llu/connections/{patientId}/graph")
    suspend fun getGraphData(
        @Path("patientId") patientId: String,
        @Header("Product") product: String = "llu.android",
        @Header("Version") version: String = "4.12.0",
        @Header("Accept") accept: String = "application/json",
        @Header("Authorization") token: String,
        @Header("Account-Id") accountIdHash: String
    ): LibreGraphResponse
}

object LibreLinkUpClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun baseUrlForRegion(region: String): String {
        return when (region.trim().uppercase()) {
            "US" -> "https://api-us.libreview.io/"
            "DE" -> "https://api-de.libreview.io/"
            "FR" -> "https://api-fr.libreview.io/"
            "EU2" -> "https://api-eu2.libreview.io/"
            "AP" -> "https://api-ap.libreview.io/"
            "AU" -> "https://api-au.libreview.io/"
            "JP" -> "https://api-jp.libreview.io/"
            "CA" -> "https://api-ca.libreview.io/"
            "AE" -> "https://api-ae.libreview.io/"
            else -> "https://api-eu.libreview.io/"
        }
    }

    fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun create(regionBaseUrl: String = "https://api-eu.libreview.io/"): LibreLinkUpApi {
        return Retrofit.Builder()
            .baseUrl(regionBaseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(LibreLinkUpApi::class.java)
    }
}
