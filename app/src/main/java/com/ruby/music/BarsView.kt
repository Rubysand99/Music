package com.ruby.music

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/** Các cột sóng nhạc nhấp nhô khi đang phát. Chỉ là hiệu ứng trang trí. */
class BarsView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.ACCENT }

    var playing = false
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val count = 24
        val slot = width / count.toFloat()
        val time = System.currentTimeMillis() / 180.0
        for (i in 0 until count) {
            val level = if (playing) 0.15 + 0.85 * abs(sin(time * (1 + i % 5 * 0.23) + i * 0.9)) else 0.1
            val h = (height * level).toFloat()
            canvas.drawRoundRect(i * slot + slot * 0.2f, height - h, (i + 1) * slot - slot * 0.2f, height.toFloat(), slot, slot, paint)
        }
        // Khoảng 25 khung hình mỗi giây, chỉ khi view đang hiện
        if (playing && isShown) postInvalidateDelayed(40)
    }
}
