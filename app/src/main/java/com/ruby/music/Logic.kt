package com.ruby.music

import java.text.Normalizer
import kotlin.random.Random

/** Phần tính toán thuần, không đụng tới Android để test được. */
object Logic {
    const val REPEAT_OFF = 0
    const val REPEAT_ALL = 1
    const val REPEAT_ONE = 2

    private val marks = Regex("\\p{Mn}+")

    /** Bỏ dấu tiếng Việt và chuyển chữ thường để tìm kiếm. */
    fun plain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(marks, "")
            .lowercase()
            .replace('đ', 'd')

    fun matches(query: String, title: String, artist: String): Boolean {
        val q = plain(query.trim())
        return plain(title).contains(q) || plain(artist).contains(q)
    }

    fun time(ms: Int): String {
        val s = ms.coerceAtLeast(0) / 1000
        val h = s / 3600
        val m = s % 3600 / 60
        val sec = (s % 60).toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
    }

    /** Thứ tự phát. Khi ngẫu nhiên, bài đang chọn đứng đầu. */
    fun order(size: Int, current: Int, shuffle: Boolean, random: Random = Random.Default): List<Int> {
        val all = (0 until size).toList()
        if (!shuffle || current !in all) return all
        return listOf(current) + (all - current).shuffled(random)
    }

    /** Vị trí kế tiếp trong thứ tự phát, null nghĩa là hết danh sách. */
    fun step(pos: Int, size: Int, delta: Int, repeat: Int): Int? {
        if (size == 0) return null
        val next = pos + delta
        if (next in 0 until size) return next
        return if (repeat == REPEAT_OFF) null else Math.floorMod(next, size)
    }
}
