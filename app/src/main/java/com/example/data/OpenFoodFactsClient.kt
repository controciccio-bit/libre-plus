package com.example.data

import com.example.data.MiniJson.optDoubleOrNull
import com.example.data.MiniJson.optInt
import com.example.data.MiniJson.optObject
import com.example.data.MiniJson.optString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

data class OpenFoodFactsProduct(
    val barcode: String,
    val productName: String,
    val carbsPer100g: Double,
    val servingSizeText: String = ""
)

object OpenFoodFactsClient {
    const val NOT_FOUND_MESSAGE = "Prodotto non trovato — inserisci i carboidrati manualmente."
    const val OFFLINE_MESSAGE = "Ricerca codice a barre non disponibile offline — inserisci i carboidrati manualmente."

    fun normalizeBarcode(raw: String): String = raw.filter { it.isDigit() }.trim()

    fun carbsForPortion(carbsPer100g: Double, portionGrams: Double): Int {
        if (carbsPer100g < 0.0 || portionGrams <= 0.0) return 0
        return ((carbsPer100g * portionGrams) / 100.0).roundToInt().coerceIn(0, 600)
    }

    fun parseProductJson(barcode: String, rawJson: String): Result<OpenFoodFactsProduct> = runCatching {
        val cleanBarcode = normalizeBarcode(barcode)
        require(cleanBarcode.length >= 6) { "Inserisci un codice a barre valido." }
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { NOT_FOUND_MESSAGE }

        val root = MiniJson.parseObject(trimmed)
        val status = root.optInt("status", 0)
        require(status == 1) { NOT_FOUND_MESSAGE }

        val product = root.optObject("product") ?: error(NOT_FOUND_MESSAGE)
        val name = product.optString("product_name").trim()
            .ifBlank { product.optString("product_name_it").trim() }
            .ifBlank { "Prodotto ($cleanBarcode)" }
            .take(100)

        val nutriments = product.optObject("nutriments") ?: error(NOT_FOUND_MESSAGE)
        val carbsPer100g = nutriments.optDoubleOrNull("carbohydrates_100g")
            ?.takeIf { !it.isNaN() && it in 0.0..100.0 }
            ?: error(NOT_FOUND_MESSAGE)

        val servingSize = product.optString("serving_size").trim().take(40)
        OpenFoodFactsProduct(
            barcode = cleanBarcode,
            productName = name,
            carbsPer100g = carbsPer100g,
            servingSizeText = servingSize
        )
    }

    suspend fun lookupProduct(rawBarcode: String): Result<OpenFoodFactsProduct> = withContext(Dispatchers.IO) {
        val barcode = normalizeBarcode(rawBarcode)
        if (barcode.length < 6) {
            return@withContext Result.failure(IllegalArgumentException("Codice a barre troppo corto (min. 6 cifre)."))
        }
        runCatching {
            val endpoint = URL(
                "https://world.openfoodfacts.org/api/v2/product/$barcode.json?fields=product_name,product_name_it,nutriments,serving_size"
            )
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "GlucoPulsePersonal/1.0 (Android personal app)")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    error(NOT_FOUND_MESSAGE)
                }
                if (code !in 200..299) {
                    error(OFFLINE_MESSAGE)
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseProductJson(barcode, body).getOrThrow()
            } finally {
                conn.disconnect()
            }
        }
    }
}
