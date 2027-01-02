package com.sconance.cugschedule.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.core.content.edit
import androidx.core.graphics.get
import androidx.core.graphics.scale
import com.sconance.cugschedule.data.Wallpapers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

internal data class WallFrame(val image: Bitmap, val hue: Float)

internal object WallpaperCache {
    private val frames = object : LruCache<String, WallFrame>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: WallFrame) = value.image.allocationByteCount
    }
    private val lock = Mutex()
    fun peek(uri: String, blur: Int): WallFrame? = frames.get("$blur:$uri")
    fun clear() = frames.evictAll()

    suspend fun prepare(context: Context, uri: String, blur: Int): WallFrame = withContext(Dispatchers.IO) {
        lock.withLock {
            val key = "$blur:$uri"
            frames.get(key)?.let { return@withLock it }
            val id = UUID.nameUUIDFromBytes(key.toByteArray())
            val file = File(context.cacheDir, "wall-$id.png")
            val prefs = context.getSharedPreferences("wall-hues", 0)
            val cached = if (blur > 0 && file.isFile && prefs.contains(uri)) BitmapFactory.decodeFile(file.path) else null
            val frame = if (cached != null) WallFrame(cached, prefs.getFloat(uri, 0f)) else {
                val sample = Integer.highestOneBit(1 + blur)
                val source = Wallpapers(context).read(uri, sample)
                val hue = if (prefs.contains(uri)) prefs.getFloat(uri, 0f) else {
                    val thumb = source.scale(32, 32)
                    val weights = FloatArray(36)
                    val hsv = FloatArray(3)
                    repeat(1024) { i ->
                        android.graphics.Color.colorToHSV(thumb[i % 32, i / 32], hsv)
                        weights[(hsv[0] / 10).toInt() % 36] += hsv[1] * hsv[2]
                    }
                    if(thumb!==source) thumb.recycle()
                    (weights.indices.maxBy { weights[it] } * 10f + 5f).also {
                        prefs.edit { putFloat(uri, it) }
                    }
                }
                val width = (source.width * sample / (1 + blur)).coerceAtLeast(1)
                val height = (source.height * sample / (1 + blur)).coerceAtLeast(1)
                var result = source
                while (result.width > width || result.height > height) {
                    val previous=result
                    result = previous.scale(maxOf(width, previous.width / 2), maxOf(height, previous.height / 2))
                    if(previous!==result) previous.recycle()
                }
                if (blur > 0) runCatching {
                    val tmp = File.createTempFile("wall-", ".tmp", context.cacheDir)
                    try {
                        tmp.outputStream().buffered().use { check(result.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                        check(tmp.renameTo(file))
                    } finally { tmp.delete() }
                    context.cacheDir.listFiles { f -> f.name.startsWith("wall-") && f.extension == "png" }
                        ?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }
                }
                WallFrame(result, hue)
            }
            frame.image.prepareToDraw()
            frames.put(key, frame)
            frame
        }
    }
}
