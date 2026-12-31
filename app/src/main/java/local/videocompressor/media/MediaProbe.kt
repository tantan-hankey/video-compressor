package local.videocompressor.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import local.videocompressor.core.CompressError
import local.videocompressor.core.Hdr
import local.videocompressor.core.VideoInfo

/** 動画の形式・大きさ・fps などを調べる。読むだけで、動画には何も書き込まない */
class MediaProbe(private val context: Context) {

    fun read(uri: Uri): VideoInfo {
        val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            ?.takeIf { it > 0 }
            ?: throw CompressError("動画の大きさが分かりませんでした。スマホの中にある動画を選んでください。")

        val extractor = MediaExtractor()
        val retriever = MediaMetadataRetriever()
        try {
            extractor.setDataSource(context, uri, null)
            retriever.setDataSource(context, uri)

            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val video = formats.firstOrNull { it.mime.startsWith("video/") }
                ?: throw CompressError("映像を見つけられませんでした。動画が壊れているか、対応していない形式です。")
            val audio = formats.firstOrNull { it.mime.startsWith("audio/") }

            val durationMs = retriever.long(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?: (video.longOrNull(MediaFormat.KEY_DURATION) ?: 0L) / 1000
            val rotation = retriever.long(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0L
            val codedWidth = video.getInteger(MediaFormat.KEY_WIDTH)
            val codedHeight = video.getInteger(MediaFormat.KEY_HEIGHT)
            val turned = rotation % 180 != 0L

            return VideoInfo(
                videoMime = video.mime,
                width = if (turned) codedHeight else codedWidth,
                height = if (turned) codedWidth else codedHeight,
                fps = fps(video, retriever, durationMs),
                durationMs = durationMs,
                sizeBytes = size,
                hdr = when (video.intOrNull(MediaFormat.KEY_COLOR_TRANSFER)) {
                    MediaFormat.COLOR_TRANSFER_HLG -> Hdr.HLG
                    MediaFormat.COLOR_TRANSFER_ST2084 -> Hdr.PQ
                    else -> Hdr.NONE
                },
                hasAudio = audio != null,
                audioBitrate = audio?.intOrNull(MediaFormat.KEY_BIT_RATE) ?: 0,
            )
        } catch (e: CompressError) {
            throw e
        } catch (e: Exception) {
            throw CompressError("この動画を読み取れませんでした。壊れているか、対応していない形式です。", e.toString(), e)
        } finally {
            extractor.release()
            retriever.release()
        }
    }

    /** コマの数÷長さ（実際の平均）を優先し、分からなければ動画に書かれた値を使う */
    private fun fps(video: MediaFormat, retriever: MediaMetadataRetriever, durationMs: Long): Float? {
        val frames = retriever.long(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
        val videoMs = video.longOrNull(MediaFormat.KEY_DURATION)?.div(1000) ?: durationMs
        if (frames != null && frames > 1 && videoMs > 0) return frames * 1000f / videoMs
        if (!video.containsKey(MediaFormat.KEY_FRAME_RATE)) return null
        return video.getNumber(MediaFormat.KEY_FRAME_RATE)?.toFloat()?.takeIf { it > 0 }
    }

    private val MediaFormat.mime: String get() = getString(MediaFormat.KEY_MIME).orEmpty()
    private fun MediaFormat.intOrNull(key: String): Int? = if (containsKey(key)) getInteger(key) else null
    private fun MediaFormat.longOrNull(key: String): Long? = if (containsKey(key)) getLong(key) else null
    private fun MediaMetadataRetriever.long(key: Int): Long? = extractMetadata(key)?.toLongOrNull()
}
