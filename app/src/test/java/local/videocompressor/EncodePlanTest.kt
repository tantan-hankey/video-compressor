package local.videocompressor

import local.videocompressor.core.EncodePlan
import local.videocompressor.core.EncodePlan.H264
import local.videocompressor.core.EncodePlan.HEVC
import local.videocompressor.core.Hdr
import local.videocompressor.core.Preset
import local.videocompressor.core.VideoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncodePlanTest {
    /** 元のデータ量が十分に大きい動画（上限にかからない） */
    private fun video(w: Int, h: Int, fps: Float?, bitrate: Long = 100_000_000) = VideoInfo(
        "video/avc", w, h, fps, durationMs = 10_000, sizeBytes = bitrate * 10 / 8,
        hdr = Hdr.NONE, hasAudio = false, audioBitrate = 0,
    )

    private fun assertMbps(expected: Double, actual: Int) = assertEquals(expected, actual / 1e6, expected * 0.05)

    @Test fun 約束した目安どおりになる() {
        assertMbps(8.0, EncodePlan.videoBitrate(video(1920, 1080, 60f), Preset.CLEAN, HEVC))
        assertMbps(5.2, EncodePlan.videoBitrate(video(1920, 1080, 30f), Preset.CLEAN, HEVC))
        assertMbps(22.6, EncodePlan.videoBitrate(video(3840, 2160, 60f), Preset.CLEAN, HEVC))
        assertMbps(14.7, EncodePlan.videoBitrate(video(3840, 2160, 30f), Preset.CLEAN, HEVC))
        assertMbps(3.0, EncodePlan.videoBitrate(video(1920, 1080, 60f), Preset.SMALL, HEVC))
        assertMbps(2.0, EncodePlan.videoBitrate(video(3840, 2160, 30f), Preset.SMALL, HEVC))
    }

    @Test fun 縦長でも横長でも同じ() {
        for (preset in Preset.entries) assertEquals(
            EncodePlan.videoBitrate(video(1920, 1080, 60f), preset, HEVC),
            EncodePlan.videoBitrate(video(1080, 1920, 60f), preset, HEVC),
        )
        assertEquals(720 to 1280, EncodePlan.targetSize(video(1080, 1920, 60f), Preset.SMALL))
        assertEquals(1280 to 720, EncodePlan.targetSize(video(1920, 1080, 60f), Preset.SMALL))
    }

    @Test fun 元より解像度を上げない() {
        assertNull(EncodePlan.targetShortSide(video(854, 480, 30f), Preset.SMALL))
        assertNull(EncodePlan.targetShortSide(video(1280, 720, 30f), Preset.SMALL))
        assertNull(EncodePlan.targetShortSide(video(3840, 2160, 30f), Preset.CLEAN))
        assertEquals(854 to 480, EncodePlan.targetSize(video(854, 480, 30f), Preset.SMALL))
    }

    @Test fun 元のデータ量を超えない() {
        assertEquals(4_000_000, EncodePlan.videoBitrate(video(1920, 1080, 60f, 4_000_000), Preset.CLEAN, HEVC))
        assertEquals(4_000_000, EncodePlan.videoBitrate(video(1920, 1080, 60f, 4_000_000), Preset.CLEAN, H264))
    }

    @Test fun H264は多めにする() {
        assertMbps(8.0 * 1.3, EncodePlan.videoBitrate(video(1920, 1080, 60f), Preset.CLEAN, H264))
    }

    @Test fun fpsが分からないときは30とみなす() {
        assertEquals(
            EncodePlan.videoBitrate(video(1920, 1080, 30f), Preset.CLEAN, HEVC),
            EncodePlan.videoBitrate(video(1920, 1080, null), Preset.CLEAN, HEVC),
        )
    }

    @Test fun 小さめはきれいより小さい() {
        for ((w, h) in listOf(640 to 360, 1280 to 720, 1920 to 1080, 3840 to 2160)) for (fps in listOf(24f, 30f, 60f, 240f)) {
            val v = video(w, h, fps)
            assertTrue(EncodePlan.videoBitrate(v, Preset.SMALL, HEVC) < EncodePlan.videoBitrate(v, Preset.CLEAN, HEVC))
        }
    }
}
