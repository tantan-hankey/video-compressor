package local.videocompressor.media

import android.media.metrics.LogSessionId
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.transformer.Codec

/**
 * 明るさを 0〜255 の全範囲で記録した動画（フルレンジ）を、動画で一般的な 16〜235 の範囲で圧縮させる。
 * フルレンジのまま頼むと、中身と「範囲の印」が食い違うエンコーダーがあり、色が濃くなってしまうため。
 * 見た目の明るさと色は変わらない。HDR には手を加えない。
 */
class LimitedRangeEncoderFactory(private val base: Codec.EncoderFactory) : Codec.EncoderFactory {
    override fun createForAudioEncoding(format: Format, logSessionId: LogSessionId?): Codec =
        base.createForAudioEncoding(format, logSessionId)

    override fun createForVideoEncoding(format: Format, logSessionId: LogSessionId?): Codec {
        val color = format.colorInfo
        if (color == null || color.colorRange != C.COLOR_RANGE_FULL || ColorInfo.isTransferHdr(color)) {
            return base.createForVideoEncoding(format, logSessionId)
        }
        val limited = color.buildUpon().setColorRange(C.COLOR_RANGE_LIMITED).build()
        return base.createForVideoEncoding(format.buildUpon().setColorInfo(limited).build(), logSessionId)
    }

    override fun isVideoFormatSupported(requestedFormat: Format) = base.isVideoFormatSupported(requestedFormat)
    override fun audioNeedsEncoding() = base.audioNeedsEncoding()
    override fun videoNeedsEncoding() = base.videoNeedsEncoding()
}
