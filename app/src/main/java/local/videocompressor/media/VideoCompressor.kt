package local.videocompressor.media

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import local.videocompressor.core.CompressError
import local.videocompressor.core.EncodePlan
import local.videocompressor.core.ErrorText
import local.videocompressor.core.Hdr
import local.videocompressor.core.Preset
import local.videocompressor.core.VideoInfo

/** 圧縮の結果 */
data class CompressResult(
    val uri: Uri,
    val displayName: String,
    val before: VideoInfo,
    val after: VideoInfo,
    val preset: Preset,
    /** 圧縮にかかった時間（やり直しがあれば、その分も含む） */
    val encodeMs: Long,
    /** できた動画を保存先へ写すのにかかった時間 */
    val saveMs: Long,
    val encoderName: String?,
    val isHardware: Boolean?,
    /** 途中でやり直したときの、最初の失敗の内容 */
    val retriedBecause: String?,
)

sealed interface CompressStep {
    data object Preparing : CompressStep
    data class Encoding(val percent: Int, val isRetry: Boolean) : CompressStep
    data object Saving : CompressStep
}

/**
 * 動画を1本圧縮して、別の動画として保存する。画面には依らないので、
 * 後で「裏で順番に圧縮」を作るときもそのまま使える。
 */
class VideoCompressor(
    private val context: Context,
    /** 元の動画を読み取る部品（デコーダー）の選び方。テストで差し替えるためのもの */
    private val decoderSelector: MediaCodecSelector = MediaCodecSelector.DEFAULT,
) {
    private val probe = MediaProbe(context)
    private val store = OutputStore(context)

    private class Attempt(val mime: String, val toneMap: Boolean)

    suspend fun compress(
        source: Uri,
        before: VideoInfo,
        preset: Preset,
        onStep: (CompressStep) -> Unit,
    ): CompressResult = withContext(Dispatchers.Main) {
        onStep(CompressStep.Preparing)
        var work: File? = null
        try {
            work = withContext(Dispatchers.IO) {
                checkFreeSpace(before, preset)
                store.newWorkFile()
            }
            val startedAt = SystemClock.elapsedRealtime()
            var firstFailure: String? = null
            val export = run {
                val attempts = withContext(Dispatchers.IO) { attempts(before, preset) }
                attempts.forEachIndexed { index, attempt ->
                    try {
                        return@run export(source, before, preset, attempt, work) { percent ->
                            onStep(CompressStep.Encoding(percent, isRetry = index > 0))
                        }
                    } catch (e: ExportException) {
                        Log.w(TAG, "attempt $index (${attempt.mime}, toneMap=${attempt.toneMap}) failed", e)
                        if (!ErrorText.canRetry(e.errorCode) || index == attempts.lastIndex) throw e
                        if (firstFailure == null) firstFailure = "${attempt.mime} ${e.errorCodeName}: ${rootMessage(e)}"
                    }
                }
                error("unreachable")
            }
            val encodeMs = SystemClock.elapsedRealtime() - startedAt

            onStep(CompressStep.Saving)
            val name = "圧縮_${preset.label}_${LocalDateTime.now().format(NAME_TIME)}.mp4"
            withContext(Dispatchers.IO) {
                val scope = this
                // 保存する前に、できた動画が読めることだけ確かめる
                val after = probe.read(Uri.fromFile(work))
                val saveStartedAt = SystemClock.elapsedRealtime()
                val uri = store.save(work, name) { scope.ensureActive() }
                CompressResult(
                    uri = uri,
                    displayName = name,
                    before = before,
                    after = after,
                    preset = preset,
                    encodeMs = encodeMs,
                    saveMs = SystemClock.elapsedRealtime() - saveStartedAt,
                    encoderName = export.videoEncoderName,
                    isHardware = Encoders.isHardware(export.videoEncoderName),
                    retriedBecause = firstFailure,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CompressError) {
            throw e
        } catch (e: ExportException) {
            throw CompressError(
                ErrorText.of(e.errorCode, isNoSpace(e)),
                "${e.errorCodeName} (${e.errorCode}): ${rootMessage(e)}",
                e,
            )
        } catch (e: Exception) {
            throw CompressError(ErrorText.of(if (isNoSpace(e)) 7001 else 1000, isNoSpace(e)), e.toString(), e)
        } finally {
            work?.delete()
        }
    }

    /** 試す順番：HEVC（ハードウェア式）→ HDR なら普通の色に変えて HEVC → H.264 */
    private fun attempts(info: VideoInfo, preset: Preset): List<Attempt> = buildList {
        val isHdr = info.hdr != Hdr.NONE
        val (width, height) = EncodePlan.targetSize(info, preset)
        if (Encoders.hasHardware(EncodePlan.HEVC, width, height)) {
            // HDR を残せない機種では、Media3 が自動で普通の色に変換する
            add(Attempt(EncodePlan.HEVC, toneMap = false))
            if (isHdr) add(Attempt(EncodePlan.HEVC, toneMap = true))
        }
        add(Attempt(EncodePlan.H264, toneMap = isHdr))
    }

    /** 作業用と保存用で、同時に2本分の場所が要る */
    private fun checkFreeSpace(info: VideoInfo, preset: Preset) {
        val bitrate = EncodePlan.videoBitrate(info, preset, EncodePlan.H264) + info.audioBitrate
        val needed = bitrate / 8.0 * (info.durationMs / 1000.0) * 1.2 * 2 + SPACE_MARGIN
        if (store.freeBytes() < needed) throw CompressError(ErrorText.NO_SPACE, "need=${needed.toLong()} free=${store.freeBytes()}")
    }

    private suspend fun export(
        source: Uri,
        info: VideoInfo,
        preset: Preset,
        attempt: Attempt,
        output: File,
        onProgress: (Int) -> Unit,
    ): ExportResult = coroutineScope {
        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setVideoEncoderSelector(Encoders.selector)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(EncodePlan.videoBitrate(info, preset, attempt.mime))
                    .build(),
            )
            .build()
        val decoderFactory = DefaultDecoderFactory.Builder(context)
            .setMediaCodecSelector(decoderSelector)
            .setEnableDecoderFallback(true)
            .build()
        val transformer = Transformer.Builder(context)
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(context, decoderFactory, Clock.DEFAULT, null))
            .setVideoMimeType(attempt.mime)
            .setEncoderFactory(LimitedRangeEncoderFactory(encoderFactory))
            .setMaxDelayBetweenMuxerSamplesMs(STALL_LIMIT_MS)
            .build()

        // 音声には何も手を加えないので、入れられる形式ならそのまま写される
        val effects = EncodePlan.targetShortSide(info, preset)
            ?.let { Effects(emptyList(), listOf<androidx.media3.common.Effect>(Presentation.createForShortSide(it))) }
            ?: Effects.EMPTY
        val item = EditedMediaItem.Builder(MediaItem.fromUri(source)).setEffects(effects).build()
        val composition = Composition.Builder(EditedMediaItemSequence.Builder(item).build())
            .setHdrMode(
                if (attempt.toneMap) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
                else Composition.HDR_MODE_KEEP_HDR,
            )
            .build()

        onProgress(0)
        val progress = launch {
            val holder = ProgressHolder()
            while (true) {
                delay(PROGRESS_INTERVAL_MS)
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
            }
        }
        try {
            suspendCancellableCoroutine { continuation ->
                transformer.addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        continuation.resume(exportResult)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        continuation.resumeWithException(exportException)
                    }
                })
                transformer.start(composition, output.path)
            }
        } catch (e: CancellationException) {
            transformer.cancel() // ここは必ずメインスレッド
            throw e
        } finally {
            progress.cancel()
        }
    }

    private fun causes(e: Throwable) = generateSequence(e) { it.cause }.take(10)
    private fun rootMessage(e: Throwable) = causes(e).last().toString()
    private fun isNoSpace(e: Throwable) = causes(e).any {
        (it is ErrnoException && it.errno == OsConstants.ENOSPC) || it.message?.contains("ENOSPC") == true
    }

    private companion object {
        const val TAG = "VideoCompressor"
        const val SPACE_MARGIN = 100_000_000L
        const val STALL_LIMIT_MS = 30_000L
        const val PROGRESS_INTERVAL_MS = 250L
        val NAME_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    }
}
