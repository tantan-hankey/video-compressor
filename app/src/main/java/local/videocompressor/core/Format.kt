package local.videocompressor.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 画面に出す言葉への変換（Android に依らない部分） */
object Format {
    fun size(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.2f GB".format(Locale.US, bytes / 1e9)
        bytes >= 1_000_000 -> "%.1f MB".format(Locale.US, bytes / 1e6)
        else -> "%.0f KB".format(Locale.US, bytes / 1e3)
    }

    fun bitrate(bps: Long): String =
        if (bps <= 0) "不明" else "%.1f Mbps".format(Locale.US, bps / 1e6)

    fun duration(ms: Long): String {
        if (ms < 60_000) return "%.1f秒".format(Locale.US, ms / 1000.0)
        val s = (ms / 1000.0).roundToInt()
        return if (s >= 3600) "${s / 3600}時間${s % 3600 / 60}分${s % 60}秒" else "${s / 60}分${s % 60}秒"
    }

    /** 59.94 は「59.9」、60.0 は「60」 */
    fun fps(fps: Float?): String {
        if (fps == null) return "不明"
        val rounded = fps.roundToInt()
        return if (abs(fps - rounded) < 0.05f) "${rounded}fps" else "%.1ffps".format(Locale.US, fps)
    }

    fun codec(mime: String): String = when (mime.lowercase(Locale.US)) {
        "video/hevc" -> "HEVC（H.265）"
        "video/avc" -> "H.264"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/dolby-vision" -> "Dolby Vision"
        "video/mp4v-es" -> "MPEG-4"
        "video/3gpp" -> "H.263"
        else -> mime.removePrefix("video/")
    }

    /** 大きさの変化を一言で。例「62% 減りました」 */
    fun change(before: Long, after: Long): String {
        if (before <= 0) return "割合は計算できませんでした"
        val percent = ((before - after) * 100.0 / before).roundToInt()
        return when {
            after > before -> if (percent == 0) "ほとんど同じですが、少し大きくなりました" else "${-percent}% 大きくなりました"
            percent == 0 -> "ほとんど変わりませんでした"
            else -> "$percent% 減りました"
        }
    }

    /** 動画の長さに対する速さ。例「動画の長さの 3.2倍の速さ」 */
    fun speed(videoMs: Long, elapsedMs: Long): String? =
        if (videoMs <= 0 || elapsedMs <= 0) null
        else "%.1f倍速".format(Locale.US, videoMs.toDouble() / elapsedMs)
}
