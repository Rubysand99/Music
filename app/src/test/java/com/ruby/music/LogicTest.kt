package com.ruby.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun timKhongDau() {
        assertTrue(Logic.matches("duong", "Đường Về", ""))
        assertTrue(Logic.matches("son tung", "Lạc Trôi", "Sơn Tùng M-TP"))
    }

    @Test fun dinhDangThoiGian() {
        assertEquals("0:05", Logic.time(5_000))
        assertEquals("3:07", Logic.time(187_000))
        assertEquals("1:00:01", Logic.time(3_601_000))
    }

    @Test fun chuyenBai() {
        assertEquals(1, Logic.step(0, 3, 1, Logic.REPEAT_OFF))
        assertNull(Logic.step(2, 3, 1, Logic.REPEAT_OFF))
        assertEquals(0, Logic.step(2, 3, 1, Logic.REPEAT_ALL))
        assertEquals(2, Logic.step(0, 3, -1, Logic.REPEAT_ALL))
        assertNull(Logic.step(0, 0, 1, Logic.REPEAT_ALL))
    }

    @Test fun ngauNhienGiuBaiDangChonODau() {
        val o = Logic.order(10, 4, true)
        assertEquals(4, o.first())
        assertEquals((0..9).toList(), o.sorted())
    }
}
