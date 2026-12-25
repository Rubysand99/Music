package com.ruby.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.Executors

/** Đọc ảnh bìa nhúng trong file nhạc, chạy ở luồng phụ và giữ lại trong bộ nhớ đệm. */
object Covers {
    const val SMALL = 160
    const val MEDIUM = 320
    const val LARGE = 800

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val missing = HashSet<Long>()
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    private val worker = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun cached(id: Long, size: Int): Bitmap? = cache.get("$id:$size")

    /** Gọi từ luồng chính. [done] cũng chạy trên luồng chính, nhận null nếu bài không có ảnh. */
    fun load(context: Context, song: Song, size: Int, done: (Bitmap?) -> Unit) {
        val key = "${song.id}:$size"
        cache.get(key)?.let { return done(it) }
        if (song.id in missing) return done(null)
        waiting[key]?.let {
            it += done
            return
        }
        waiting[key] = mutableListOf(done)
        val app = context.applicationContext
        worker.execute {
            val bitmap = runCatching { read(app, song, size) }.getOrNull()
            main.post {
                if (bitmap == null) missing += song.id else cache.put(key, bitmap)
                waiting.remove(key)?.forEach { it(bitmap) }
            }
        }
    }

    private fun read(context: Context, song: Song, size: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, song.uri)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val options = BitmapFactory.Options()
            options.inSampleSize = Logic.sampleSize(minOf(bounds.outWidth, bounds.outHeight), size)
            val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
            // Cắt vuông ở giữa để ảnh không bị méo
            val side = minOf(full.width, full.height)
            val square = Bitmap.createBitmap(full, (full.width - side) / 2, (full.height - side) / 2, side, side)
            return if (side > size) Bitmap.createScaledBitmap(square, size, size, true) else square
        } finally {
            retriever.release()
        }
    }
}
