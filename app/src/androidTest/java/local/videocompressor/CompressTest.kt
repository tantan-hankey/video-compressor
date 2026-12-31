package local.videocompressor

import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import local.videocompressor.core.CompressError
import local.videocompressor.core.Hdr
import local.videocompressor.core.Preset
import local.videocompressor.media.CompressResult
import local.videocompressor.media.CompressStep
import local.videocompressor.media.MediaProbe
import local.videocompressor.media.OutputStore
import local.videocompressor.media.VideoCompressor
import local.videocompressor.ui.report
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 仮想スマホの上で、本当に圧縮してみるテスト */
@RunWith(AndroidJUnit4::class)
class CompressTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val testAssets = InstrumentationRegistry.getInstrumentation().context.assets
    private val resolver = context.contentResolver
    private val saved = mutableListOf<Uri>()

    /** 仮想スマホ専用の読み取り部品は HDR（10ビット）で落ちるので、使わない */
    private val decoders = MediaCodecSelector { mime, secure, tunneling ->
        MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).filterNot { "goldfish" in it.name }
    }

    private fun source(name: String) = File(context.filesDir, name).apply {
        testAssets.open(name).use { input -> outputStream().use { input.copyTo(it) } }
    }

    private fun frame(uri: Uri) = MediaMetadataRetriever().run {
        setDataSource(context, uri)
        getFrameAtTime(500_000)!!.also { release() }
    }

    /** アプリも Media3 も通さず、Android の機能だけで1コマ読んでみる。だめなら理由を返す */
    private fun decodeWithoutApp(file: File): String? {
        val extractor = MediaExtractor().apply { setDataSource(file.path); selectTrack(0) }
        val format = extractor.getTrackFormat(0)
        val name = decoders.getDecoderInfos(format.getString(MediaFormat.KEY_MIME)!!, false, false).first().name
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        val codec = MediaCodec.createByCodecName(name)
        try {
            codec.configure(format, surface, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val end = System.currentTimeMillis() + 10_000
            while (System.currentTimeMillis() < end) {
                val input = codec.dequeueInputBuffer(10_000)
                if (input >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                    if (size < 0) return "終わりまで1コマも出なかった（$name）"
                    codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
                val output = codec.dequeueOutputBuffer(info, 10_000)
                if (output >= 0) {
                    codec.releaseOutputBuffer(output, true)
                    return null
                }
            }
            return "10秒待っても1コマも出なかった（$name）"
        } catch (e: IllegalStateException) {
            return "$name: $e"
        } finally {
            codec.release()
            surface.release()
            texture.release()
            extractor.release()
        }
    }

    private fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toList()

    private fun compress(name: String, preset: Preset): CompressResult = runBlocking {
        val file = source(name)
        val hashBefore = hash(file)
        val steps = mutableListOf<CompressStep>()
        val uri = Uri.fromFile(file)
        val result = VideoCompressor(context, decoders).compress(uri, MediaProbe(context).read(uri), preset) { steps += it }
        saved += result.uri
        Log.i("CompressTest", "$name\n${result.report()}")
        assertEquals("元の動画は変わらない", hashBefore, hash(file))
        assertTrue(steps.any { it is CompressStep.Encoding })
        assertEquals(CompressStep.Saving, steps.last())
        assertNothingLeft()
        result
    }

    private fun assertNothingLeft() {
        assertEquals(emptyList<File>(), File(context.cacheDir, "work").listFiles().orEmpty().toList())
        assertEquals("準備中の動画が残っていない", 0, count(MediaStore.MATCH_ONLY))
    }

    private fun count(pending: Int): Int = resolver.query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf("_id"),
        Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, pending) }, null,
    )!!.use { it.count }

    @After fun cleanUp() = saved.forEach { resolver.delete(it, null, null) }

    /** きれい：解像度・コマ数・音を保って小さくなる */
    @Test fun clean() {
        val r = compress("wide_1080p60.mp4", Preset.CLEAN)
        assertEquals(1920 to 1080, r.after.width to r.after.height)
        assertEquals(r.before.fps!!, r.after.fps!!, 1f)
        assertEquals(r.before.durationMs.toDouble(), r.after.durationMs.toDouble(), 150.0)
        assertTrue(r.after.hasAudio)
        assertTrue(r.after.sizeBytes < r.before.sizeBytes / 2)
        val saved = resolver.query(r.uri, arrayOf("relative_path", "_display_name", "_size"), null, null)!!.use {
            it.moveToFirst()
            Triple(it.getString(0), it.getString(1), it.getLong(2))
        }
        assertEquals(Triple("${OutputStore.FOLDER}/", r.displayName, r.after.sizeBytes), saved)
    }

    /** 小さめ：縦向きのまま720になる */
    @Test fun smallPortrait() {
        val r = compress("tall_1080p30.mp4", Preset.SMALL)
        assertEquals(1080 to 1920, r.before.width to r.before.height)
        assertEquals(720 to 1280, r.after.width to r.after.height)
        assertEquals(r.before.fps!!, r.after.fps!!, 1f)
        assertTrue(r.after.hasAudio)
    }

    /** 小さい動画は大きくしない */
    @Test fun neverUpscale() {
        val r = compress("small_noaudio.mp4", Preset.SMALL)
        assertEquals(640 to 360, r.after.width to r.after.height)
        assertFalse(r.after.hasAudio)
    }

    /** HDR：最後までできて、色が崩れない（左半分が赤、右半分が灰色の動画） */
    @Test fun hdr() {
        val problem = decodeWithoutApp(source("hdr_hlg.mp4"))
        Log.i("CompressTest", "HDRをアプリなしで読む：${problem ?: "できた"}")
        assumeTrue("この仮想スマホは、アプリを通さなくても HDR を読み取れない：$problem", problem == null)
        val r = compress("hdr_hlg.mp4", Preset.CLEAN)
        assertEquals(Hdr.HLG, r.before.hdr)
        assertEquals(1280 to 720, r.after.width to r.after.height)
        val frame = frame(r.uri)
        val red = frame.getPixel(320, 360)
        val gray = frame.getPixel(960, 360)
        Log.i("CompressTest", "HDR→${r.after.hdr} 赤=${Integer.toHexString(red)} 灰=${Integer.toHexString(gray)}")
        assertTrue("赤が赤に見える", Color.red(red) > 120 && Color.red(red) > 2 * maxOf(Color.green(red), Color.blue(red)))
        val levels = listOf(Color.red(gray), Color.green(gray), Color.blue(gray))
        assertTrue("灰色に色がつかない", levels.max() - levels.min() <= 12)
        assertTrue("暗すぎず、白飛びもしない", levels.average() in 70.0..210.0)
    }

    /** 色の決まりが違う動画でも、圧縮の前とあとで色が変わらない */
    @Test fun colors() {
        val wrong = mutableListOf<String>()
        for (name in listOf("color_709.mp4", "color_601.mp4", "color_601_full.mp4")) {
            val after = frame(compress(name, Preset.CLEAN).uri)
            val before = frame(Uri.fromFile(File(context.filesDir, name)))
            listOf("赤", "緑", "青", "肌色").forEachIndexed { i, label ->
                val a = before.getPixel(160 + 320 * i, 360)
                val b = after.getPixel(160 + 320 * i, 360)
                val gap = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
                val line = "$name $label ${Integer.toHexString(a)}→${Integer.toHexString(b)} 差$gap"
                Log.i("CompressTest", "色くらべ $line")
                if (gap > 12) wrong += line
            }
        }
        assertEquals("色が変わった", emptyList<String>(), wrong)
    }

    /** 壊れた動画は日本語の理由つきで失敗し、何も残らない */
    @Test fun broken() {
        val count = count(MediaStore.MATCH_INCLUDE)
        try {
            compress("broken.mp4", Preset.CLEAN)
            fail("失敗するはず")
        } catch (e: CompressError) {
            Log.i("CompressTest", "${e.message} / ${e.detail}")
            assertTrue(e.message.contains("動画"))
        }
        assertNothingLeft()
        assertEquals(count, count(MediaStore.MATCH_INCLUDE))
    }

    /** 調べたあとで元の動画が読めなくなったとき */
    @Test fun brokenLater() = runBlocking {
        val good = Uri.fromFile(source("small_noaudio.mp4"))
        val info = MediaProbe(context).read(good)
        val count = count(MediaStore.MATCH_INCLUDE)
        try {
            VideoCompressor(context).compress(Uri.fromFile(source("broken.mp4")), info, Preset.CLEAN) {}
            fail("失敗するはず")
        } catch (e: CompressError) {
            Log.i("CompressTest", "${e.message} / ${e.detail}")
        }
        assertNothingLeft()
        assertEquals(count, count(MediaStore.MATCH_INCLUDE))
    }

    /** やめると何も残らない */
    @Test fun cancel() = runBlocking {
        val count = count(MediaStore.MATCH_INCLUDE)
        val uri = Uri.fromFile(source("wide_1080p60.mp4"))
        val started = CompletableDeferred<Unit>()
        val job = async {
            VideoCompressor(context).compress(uri, MediaProbe(context).read(uri), Preset.CLEAN) {
                if (it is CompressStep.Encoding) started.complete(Unit)
            }
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertNothingLeft()
        assertEquals(count, count(MediaStore.MATCH_INCLUDE))
    }
}
