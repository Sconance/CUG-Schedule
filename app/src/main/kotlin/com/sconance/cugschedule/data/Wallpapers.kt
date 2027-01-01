package com.sconance.cugschedule.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.net.toUri
import java.io.File
import java.util.UUID

/** IO thread only. Each table stores a key; copies can share the same private image. */
internal class Wallpapers(private val context: Context) {
    private val directory get() = context.noBackupFilesDir.resolve("wallpapers")

    // Never interpret preference values or document names as filesystem paths.
    private fun file(key: String) = directory.resolve(UUID.nameUUIDFromBytes(key.toByteArray()).toString() + ".png")

    fun importImage(uri: Uri): String {
        val key = "local:" + UUID.randomUUID()
        store(uri, key)
        return key
    }

    fun read(key: String, sample: Int = 1): Bitmap {
        val target = file(key)
        if (target.isFile) BitmapFactory.decodeFile(target.path, BitmapFactory.Options().apply { inSampleSize = sample })?.let { return it }
        // Beta 2 stored a document URI. Migrate lazily without changing existing table IDs.
        val uri = key.toUri()
        require(uri.scheme == "content")
        val image = store(uri, key)
        runCatching {
            context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return image
    }

    private fun store(uri: Uri, key: String): Bitmap {
        val resolver = context.contentResolver
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        requireNotNull(resolver.openInputStream(uri)).use { BitmapFactory.decodeStream(it, null, opts) }
        require(opts.outWidth > 0 && opts.outHeight > 0)
        opts.inJustDecodeBounds = false
        opts.inSampleSize = 1
        while (opts.outWidth.toLong() * opts.outHeight / opts.inSampleSize / opts.inSampleSize > 2_600_000L ||
            maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2880) opts.inSampleSize *= 2
        val image = requireNotNull(resolver.openInputStream(uri)).use {
            requireNotNull(BitmapFactory.decodeStream(it, null, opts))
        }
        directory.mkdirs()
        val temp = File.createTempFile("image-", ".tmp", directory)
        try {
            temp.outputStream().buffered().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(temp.renameTo(file(key)))
        } finally {
            temp.delete()
        }
        return image
    }

    fun prune(ids: Set<String>) {
        val files = directory.listFiles() ?: return
        val live = ids.mapNotNull { context.getSharedPreferences("display-$it", 0).getString("photo", null) }
            .mapTo(hashSetOf(), ::file)
        // Leave in-flight imports and unsaved settings drafts alone.
        val cutoff = System.currentTimeMillis() - 86_400_000L
        files.filter { it !in live && it.lastModified() < cutoff }.forEach { it.delete() }
    }
}
