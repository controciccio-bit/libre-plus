package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

object ImageBitmapHelper {

    fun createTempPhotoFile(context: Context): File {
        val dir = File(context.cacheDir, "meal_photos").apply {
            if (!exists()) mkdirs()
        }
        return File(dir, "meal_${System.currentTimeMillis()}.jpg")
    }

    suspend fun loadScaledBitmap(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int = 1024
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val rawBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = max(info.size.width, info.size.height)
                    if (longest > maxDimensionPx) {
                        val ratio = maxDimensionPx.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (info.size.width * ratio).toInt().coerceAtLeast(1),
                            (info.size.height * ratio).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            } ?: return@withContext null

            val longest = max(rawBitmap.width, rawBitmap.height)
            if (longest <= maxDimensionPx) {
                rawBitmap
            } else {
                val ratio = maxDimensionPx.toFloat() / longest.toFloat()
                Bitmap.createScaledBitmap(
                    rawBitmap,
                    (rawBitmap.width * ratio).toInt().coerceAtLeast(1),
                    (rawBitmap.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            }
        }.getOrNull()
    }
}
