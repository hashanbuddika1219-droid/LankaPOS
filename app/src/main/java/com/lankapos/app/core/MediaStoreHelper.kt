package com.lankapos.app.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import kotlin.math.max

/**
 * Downsamples and stores shop logos and product thumbnails safely in app-private storage
 * so receipts, Dashboard, and POS grids stay crisp and memory-safe even on budget phones.
 */
object MediaStoreHelper {
    fun saveShopLogo(context: Context, uri: Uri, shopId: String): Result<String> =
        saveResizedImage(context, uri, "logos", "logo_${shopId.replace(Regex("[^a-zA-Z0-9_]"), "_")}.png", maxDim = 420, asPng = true)

    fun saveProductImage(context: Context, uri: Uri, productKey: String): Result<String> =
        saveResizedImage(context, uri, "products", "prd_${productKey.replace(Regex("[^a-zA-Z0-9_]"), "_")}_${System.currentTimeMillis()}.jpg", maxDim = 360, asPng = false)

    fun deleteFileIfExists(path: String) {
        if (path.isNotBlank()) runCatching { File(path).delete() }
    }

    fun loadBitmap(path: String): Bitmap? =
        if (path.isBlank()) null else runCatching {
            val f = File(path)
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        }.getOrNull()

    private fun saveResizedImage(
        context: Context,
        uri: Uri,
        dirName: String,
        fileName: String,
        maxDim: Int,
        asPng: Boolean
    ): Result<String> = runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: error("Could not open selected image.")
        val scale = maxDim.toFloat() / max(raw.width, raw.height).coerceAtLeast(1).toFloat()
        val resized = if (scale < 1f) {
            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
                .also { if (it !== raw) raw.recycle() }
        } else raw
        val dir = File(context.filesDir, dirName).apply { mkdirs() }
        val out = File(dir, fileName)
        out.outputStream().use { os ->
            if (asPng) resized.compress(Bitmap.CompressFormat.PNG, 100, os)
            else resized.compress(Bitmap.CompressFormat.JPEG, 82, os)
        }
        resized.recycle()
        out.absolutePath
    }
}
