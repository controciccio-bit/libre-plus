package com.example.data

import com.example.data.MiniJson.optArray
import com.example.data.MiniJson.optBoolean
import com.example.data.MiniJson.optInt
import com.example.data.MiniJson.optString

data class FavoriteMeal(
    val id: String,
    val name: String,
    val carbsGrams: Int,
    val defaultExtendedEnabled: Boolean = false,
    val immediatePercent: Int = 60,
    val durationHours: Int = 2
) {
    fun splitLabelIt(): String? = if (defaultExtendedEnabled) {
        "$immediatePercent%/${100 - immediatePercent}% • ${durationHours}h"
    } else null
}

object FavoriteMealsCodec {
    const val MAX_FAVORITE_MEALS = 30

    fun encode(meals: List<FavoriteMeal>): String {
        val list = meals
            .filter { it.name.isNotBlank() && it.carbsGrams in 1..600 }
            .take(MAX_FAVORITE_MEALS)
            .map { meal ->
                linkedMapOf<String, Any?>(
                    "id" to meal.id.trim().ifBlank { "fav_${meal.name.hashCode()}" }.take(64),
                    "name" to meal.name.trim().take(60),
                    "carbsGrams" to meal.carbsGrams.coerceIn(1, 600),
                    "defaultExtendedEnabled" to meal.defaultExtendedEnabled,
                    "immediatePercent" to meal.immediatePercent.coerceIn(0, 100),
                    "durationHours" to meal.durationHours.coerceIn(1, 3)
                )
            }
        return MiniJson.encode(linkedMapOf("items" to list))
    }

    fun decode(raw: String?): List<FavoriteMeal> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val root = MiniJson.parseObject(raw)
            val arr = root.optArray("items") ?: return emptyList()
            decodeList(arr)
        }.getOrDefault(emptyList())
    }

    fun encodeAsList(meals: List<FavoriteMeal>): List<Map<String, Any?>> = meals
        .filter { it.name.isNotBlank() && it.carbsGrams in 1..600 }
        .take(MAX_FAVORITE_MEALS)
        .map { meal ->
            linkedMapOf<String, Any?>(
                "id" to meal.id.trim().ifBlank { "fav_${meal.name.hashCode()}" }.take(64),
                "name" to meal.name.trim().take(60),
                "carbsGrams" to meal.carbsGrams.coerceIn(1, 600),
                "defaultExtendedEnabled" to meal.defaultExtendedEnabled,
                "immediatePercent" to meal.immediatePercent.coerceIn(0, 100),
                "durationHours" to meal.durationHours.coerceIn(1, 3)
            )
        }

    fun decodeList(arr: List<Any?>?): List<FavoriteMeal> {
        if (arr == null) return emptyList()
        return arr.mapIndexedNotNull { idx, item ->
            @Suppress("UNCHECKED_CAST")
            val obj = item as? Map<String, Any?> ?: return@mapIndexedNotNull null
            val name = obj.optString("name").trim().take(60)
            val carbs = obj.optInt("carbsGrams", -1)
            if (name.isEmpty() || carbs !in 1..600) return@mapIndexedNotNull null
            FavoriteMeal(
                id = obj.optString("id").trim().ifBlank { "fav_$idx" }.take(64),
                name = name,
                carbsGrams = carbs,
                defaultExtendedEnabled = obj.optBoolean("defaultExtendedEnabled", false),
                immediatePercent = obj.optInt("immediatePercent", 60).coerceIn(0, 100),
                durationHours = obj.optInt("durationHours", 2).coerceIn(1, 3)
            )
        }.take(MAX_FAVORITE_MEALS)
    }
}
