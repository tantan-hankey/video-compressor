package local.videocompressor.media

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import androidx.media3.transformer.EncoderSelector
import com.google.common.collect.ImmutableList
import local.videocompressor.core.EncodePlan

/** このスマホの圧縮機能（エンコーダー）を調べて選ぶ */
object Encoders {
    private val all: List<MediaCodecInfo> by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder && !it.isAlias }
    }

    private fun forMime(mime: String) =
        all.filter { info -> info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }

    /** 専用の回路（ハードウェア）で、この大きさを圧縮できるエンコーダーがあるか */
    fun hasHardware(mime: String, width: Int, height: Int): Boolean = forMime(mime).any {
        it.isHardwareAccelerated &&
            it.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(
                maxOf(width, height) and 1.inv(),
                minOf(width, height) and 1.inv(),
            ) == true
    }

    /** null は「その名前のエンコーダーが見つからない」 */
    fun isHardware(name: String?): Boolean? = all.firstOrNull { it.name == name }?.isHardwareAccelerated

    /**
     * ハードウェア式だけを使う。
     * H.264 でもハードウェア式が無いとき（パソコン上の仮想スマホなど）だけ、ソフトウェア式を使う。
     */
    val selector = EncoderSelector { mime ->
        val encoders = forMime(mime)
        val hardware = encoders.filter { it.isHardwareAccelerated }
        ImmutableList.copyOf(if (hardware.isEmpty() && mime == EncodePlan.H264) encoders else hardware)
    }
}
