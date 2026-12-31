package local.videocompressor

import local.videocompressor.core.ErrorText
import local.videocompressor.core.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    @Test fun 大きさの変化() {
        assertEquals("62% 減りました", Format.change(100, 38))
        assertEquals("25% 大きくなりました", Format.change(100, 125))
        assertEquals("ほとんど変わりませんでした", Format.change(1000, 999))
        assertEquals("ほとんど同じですが、少し大きくなりました", Format.change(1000, 1001))
    }

    @Test fun 数字の見せ方() {
        assertEquals("1.23 GB", Format.size(1_230_000_000))
        assertEquals("45.6 MB", Format.size(45_600_000))
        assertEquals("60fps", Format.fps(60.01f))
        assertEquals("59.9fps", Format.fps(59.94f))
        assertEquals("29.9fps", Format.fps(29.9f))
        assertEquals("12.3秒", Format.duration(12_300))
        assertEquals("2分5秒", Format.duration(125_000))
        assertEquals("1時間1分1秒", Format.duration(3_661_000))
        assertEquals("HEVC（H.265）", Format.codec("video/hevc"))
        assertEquals("2.0倍速", Format.speed(20_000, 10_000))
    }

    @Test fun 失敗の理由() {
        assertEquals(ErrorText.NO_SPACE, ErrorText.of(7001, noSpace = true))
        assertTrue(ErrorText.canRetry(4001))
        assertFalse(ErrorText.canRetry(7001))
        assertFalse(ErrorText.canRetry(2005))
    }
}
