package com.lankapos.app.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import java.io.File
import kotlin.math.max

/**
 * Downsamples, caches (LRU), and stores shop logos and product thumbnails safely in app-private storage
 * so receipts, Dashboard, Inventory, and POS grids stay locked at 60+ FPS even with 20,000+ products.
 */
object MediaStoreHelper {
    private val cacheSizeKb: Int = ((Runtime.getRuntime().maxMemory() / 1024L) / 10L).toInt().coerceIn(4 * 1024, 24 * 1024)
    private val bitmapCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun saveShopLogo(context: Context, uri: Uri, shopId: String): Result<String> =
        saveResizedImage(context, uri, "logos", "logo_${shopId.replace(Regex("[^a-zA-Z0-9_]"), "_")}.png", maxDim = 420, asPng = true)
            .onSuccess { invalidatePath(it) }

    fun saveProductImage(context: Context, uri: Uri, productKey: String): Result<String> =
        saveResizedImage(context, uri, "products", "prd_${productKey.replace(Regex("[^a-zA-Z0-9_]"), "_")}_${System.currentTimeMillis()}.jpg", maxDim = 360, asPng = false)
            .onSuccess { invalidatePath(it) }

    fun deleteFileIfExists(path: String) {
        if (path.isNotBlank()) {
            invalidatePath(path)
            runCatching { File(path).delete() }
        }
    }

    fun invalidatePath(path: String) {
        if (path.isBlank()) return
        val snapshot = bitmapCache.snapshot().keys.filter { it.startsWith("$path#") || it == path }
        snapshot.forEach { bitmapCache.remove(it) }
    }

    fun getCachedBitmap(path: String, maxPx: Int = 200): Bitmap? {
        if (path.isBlank()) return null
        val bmp = bitmapCache.get("$path#$maxPx")
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    /** Cached & downsampled bitmap load (safe to call on Dispatchers.IO; never recycle returned bitmap). */
    fun loadBitmap(path: String, maxPx: Int = 200): Bitmap? {
        if (path.isBlank()) return null
        val key = "$path#$maxPx"
        bitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        val decoded = decodeDownsampled(path, maxPx) ?: return null
        bitmapCache.put(key, decoded)
        return decoded
    }

    /** Uncached full bitmap load for PDF / thermal print rendering where the caller recycles it. */
    fun loadBitmapUncached(path: String): Bitmap? =
        if (path.isBlank()) null else runCatching {
            val f = File(path)
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        }.getOrNull()

    private fun decodeDownsampled(path: String, reqMaxPx: Int): Bitmap? = runCatching {
        val f = File(path)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        val rawMax = max(bounds.outWidth, bounds.outHeight)
        if (rawMax <= 0) return null
        var sample = 1
        while (rawMax / (sample * 2) >= reqMaxPx) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(f.absolutePath, opts)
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
