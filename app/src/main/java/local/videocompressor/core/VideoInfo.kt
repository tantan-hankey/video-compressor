package local.videocompressor.core

/** 明暗の幅が広い動画（HDR）の種類。NONE は普通の色（SDR） */
enum class Hdr(val label: String) {
    NONE("なし（普通の色）"),
    HLG("HDR（HLG）"),
    PQ("HDR（HDR10）"),
}

/** 動画1本の中身。幅と高さは、見たままの向き（回転を反映したあと）で持つ */
data class VideoInfo(
    val videoMime: String,
    val width: Int,
    val height: Int,
    val fps: Float?,
    val durationMs: Long,
    val sizeBytes: Long,
    val hdr: Hdr,
    val hasAudio: Boolean,
    val audioBitrate: Int,
) {
    val shortSide: Int get() = minOf(width, height)
    val longSide: Int get() = maxOf(width, height)

    /** 映像と音声を合わせた1秒あたりのデータ量（ファイルの大きさ÷長さ） */
    val totalBitrate: Long get() = if (durationMs > 0) sizeBytes * 8000 / durationMs else 0

    /** 映像だけの1秒あたりのデータ量（おおよそ） */
    val videoBitrate: Long get() = (totalBitrate - audioBitrate).coerceAtLeast(0)
}
