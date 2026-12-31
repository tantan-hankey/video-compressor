package local.videocompressor.core

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 画質の選び方。
 *
 * @param maxShortSide 短い辺の上限。null なら元の解像度のまま
 * @param refBitrate 基準の大きさ（refShortSide、16:9）・60fps・HEVC のときの1秒あたりのデータ量
 */
enum class Preset(
    val label: String,
    val description: String,
    val maxShortSide: Int?,
    val refShortSide: Int,
    val refBitrate: Int,
) {
    CLEAN("きれい", "解像度はそのまま", null, 1080, 8_000_000),
    SMALL("小さめ", "短い辺を720に縮める", 720, 720, 3_000_000),
}

/** どの大きさ・データ量で圧縮するか、の計算（Android に依らない部分） */
object EncodePlan {
    const val HEVC = "video/hevc"
    const val H264 = "video/avc"

    /** fps が分からない動画は 30fps とみなす */
    private const val DEFAULT_FPS = 30f

    /** 画素数が増えても、必要なデータ量は同じ割合では増えない */
    private const val PIXEL_POWER = 0.75

    /** コマ数が増えても、隣のコマと似ているので、データ量は同じ割合では増えない */
    private const val FPS_POWER = 0.62

    /** H.264 は HEVC より縮みにくいので、画質を保つために増やす割合 */
    private const val H264_FACTOR = 1.3

    private const val MIN_BITRATE = 300_000

    /** 縮める必要があるときだけ、短い辺の目標を返す。元より大きくはしない */
    fun targetShortSide(info: VideoInfo, preset: Preset): Int? =
        preset.maxShortSide?.takeIf { info.shortSide > it }

    /** 圧縮後のおおよその幅と高さ（見たままの向き） */
    fun targetSize(info: VideoInfo, preset: Preset): Pair<Int, Int> {
        val short = targetShortSide(info, preset) ?: return info.width to info.height
        val long = (info.longSide.toDouble() * short / info.shortSide).roundToInt()
        return if (info.height > info.width) short to long else long to short
    }

    /** 映像の1秒あたりのデータ量。元の動画の値は超えない */
    fun videoBitrate(info: VideoInfo, preset: Preset, mime: String): Int {
        val (w, h) = targetSize(info, preset)
        val refPixels = preset.refShortSide.toDouble() * preset.refShortSide * 16 / 9
        val fps = (info.fps ?: DEFAULT_FPS).coerceIn(1f, 240f)
        var rate = preset.refBitrate *
            (w.toDouble() * h / refPixels).pow(PIXEL_POWER) *
            (fps / 60.0).pow(FPS_POWER)
        if (mime == H264) rate *= H264_FACTOR
        if (info.videoBitrate > 0) rate = minOf(rate, info.videoBitrate.toDouble())
        return rate.roundToInt().coerceAtLeast(MIN_BITRATE)
    }
}
