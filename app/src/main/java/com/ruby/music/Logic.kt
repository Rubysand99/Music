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

    /** Thêm bài vào cuối playlist, không thêm trùng. */
    fun add(songs: List<Long>, id: Long): List<Long> = if (id in songs) songs else songs + id

    /** Hệ số thu nhỏ ảnh (lũy thừa của 2) mà cạnh vẫn không nhỏ hơn [target]. */
    fun sampleSize(side: Int, target: Int): Int {
        var sample = 1
        while (side / (sample * 2) >= target) sample *= 2
        return sample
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
