package local.videocompressor.ui

import android.os.Build
import local.videocompressor.BuildConfig
import local.videocompressor.core.Format
import local.videocompressor.core.Hdr
import local.videocompressor.media.CompressResult

/** 比べる表の1行 */
data class CompareRow(val name: String, val before: String, val after: String)

fun CompressResult.rows(): List<CompareRow> = listOf(
    CompareRow("サイズ", Format.size(before.sizeBytes), Format.size(after.sizeBytes)),
    CompareRow("形式", Format.codec(before.videoMime), Format.codec(after.videoMime)),
    CompareRow("解像度", "${before.width}×${before.height}", "${after.width}×${after.height}"),
    CompareRow("fps", Format.fps(before.fps), Format.fps(after.fps)),
    CompareRow("ビットレート", Format.bitrate(before.totalBitrate), Format.bitrate(after.totalBitrate)),
    CompareRow("長さ", Format.duration(before.durationMs), Format.duration(after.durationMs)),
    CompareRow("音声", if (before.hasAudio) "あり" else "なし", if (after.hasAudio) "あり" else "なし"),
    CompareRow("HDR", before.hdr.label, after.hdr.label),
)

val CompressResult.isBigger: Boolean get() = after.sizeBytes >= before.sizeBytes

val CompressResult.hardwareLabel: String
    get() = when (isHardware) {
        true -> "ハードウェア式（専用の回路。速くて電池にやさしい）"
        false -> "ソフトウェア式（計算でこなす。遅い）"
        null -> "不明"
    }

/** 気をつけることがあれば、その文章 */
fun CompressResult.notes(): List<String> = buildList {
    if (before.hdr != Hdr.NONE) {
        add(
            if (after.hdr != Hdr.NONE) "HDR のまま残しました。色が変わっていないか、下で見比べてください。"
            else "HDR を残せなかったので、普通の色に変換しました。色が変わりすぎていないか、下で見比べてください。",
        )
    }
    if (before.hasAudio && !after.hasAudio) add("音声が入りませんでした。")
    if (retriedBecause != null) add("最初の方式では失敗したので、別の方式でやり直しました。")
}

/** 結果を伝えるための文章。動画の名前や場所は入れない */
fun CompressResult.report(): String = buildString {
    appendLine("動画圧縮 ${BuildConfig.VERSION_NAME}／${Build.MODEL}／Android ${Build.VERSION.RELEASE}")
    appendLine("画質：${preset.label}")
    appendLine("時間：圧縮 ${Format.duration(encodeMs)}（${Format.speed(before.durationMs, encodeMs) ?: "-"}）、保存 ${Format.duration(saveMs)}")
    appendLine("結果：${Format.change(before.sizeBytes, after.sizeBytes)}")
    rows().forEach { appendLine("${it.name}：${it.before} → ${it.after}") }
    appendLine("エンコーダー：${encoderName ?: "不明"}／$hardwareLabel")
    retriedBecause?.let { appendLine("やり直しの理由：$it") }
}.trimEnd()
