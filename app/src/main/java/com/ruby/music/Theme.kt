package com.ruby.music

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/** Một tông nền tối: chuyển màu từ [top] xuống [bottom]. */
data class Tone(val name: String, val top: Int, val bottom: Int)

object Theme {
    val ACCENT = Color.rgb(255, 120, 160)

    val tones = listOf(
        Tone("Đen tuyền", Color.rgb(0, 0, 0), Color.rgb(0, 0, 0)),
        Tone("Xám than", Color.rgb(38, 38, 44), Color.rgb(14, 14, 16)),
        Tone("Xanh đêm", Color.rgb(20, 38, 72), Color.rgb(6, 10, 22)),
        Tone("Tím than", Color.rgb(48, 26, 72), Color.rgb(12, 7, 20)),
        Tone("Xanh rêu", Color.rgb(14, 54, 48), Color.rgb(5, 16, 14)),
        Tone("Đỏ rượu", Color.rgb(68, 18, 34), Color.rgb(18, 6, 10)),
    )

    fun gradient(top: Int, bottom: Int) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom))
}
