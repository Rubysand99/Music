package com.ruby.music

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

data class Song(val id: Long, val title: String, val artist: String, val duration: Int) {
    /** Chuỗi không dấu dùng để tìm kiếm, chỉ tính một lần. */
    val key: String by lazy { Logic.plain("$title\n$artist") }

    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    companion object {
        fun load(context: Context): List<Song> {
            val columns = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION,
            )
            // Bỏ nhạc chuông, thông báo, báo thức
            val where = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            val songs = mutableListOf<Song>()
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, where, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE",
            )?.use { c ->
                while (c.moveToNext()) {
                    val artist = c.getString(2)?.takeUnless { it == MediaStore.UNKNOWN_STRING }
                    songs += Song(c.getLong(0), c.getString(1) ?: "Không tên", artist ?: "Không rõ ca sĩ", c.getInt(3))
                }
            }
            return songs
        }
    }
}
