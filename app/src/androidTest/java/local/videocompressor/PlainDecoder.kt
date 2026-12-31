package local.videocompressor

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * アプリも Media3 も通さず、Android の機能だけで最初の1コマを読む。
 * 仮想スマホ自体の制限なのか、アプリの問題なのかを見分けるために使う。
 */
object PlainDecoder {
    /** @return 横に並んだ xs の位置の色（高さは真ん中）。読めなければ IllegalStateException */
    fun colors(file: File, decoderName: String, width: Int, height: Int, xs: List<Int>): List<Int> {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE,
        )
        EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, IntArray(1), 0)
        val context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        val target = EGL14.eglCreatePbufferSurface(
            display, configs[0], intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE), 0,
        )
        EGL14.eglMakeCurrent(display, target, target, context)
        try {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
            val texture = SurfaceTexture(ids[0])
            decodeOneFrame(file, decoderName, texture)
            Thread.sleep(500) // コマが届くのを待つ
            texture.updateTexImage()
            draw()
            val pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            return xs.map { x ->
                pixel.clear()
                GLES20.glReadPixels(x, height / 2, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixel)
                android.graphics.Color.rgb(pixel[0].toInt() and 255, pixel[1].toInt() and 255, pixel[2].toInt() and 255)
            }.also { texture.release() }
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, target)
            EGL14.eglDestroyContext(display, context)
        }
    }

    private fun decodeOneFrame(file: File, decoderName: String, texture: SurfaceTexture) {
        val extractor = MediaExtractor().apply { setDataSource(file.path) }
        val track = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")
        }
        extractor.selectTrack(track)
        val surface = Surface(texture)
        val codec = MediaCodec.createByCodecName(decoderName)
        try {
            codec.configure(extractor.getTrackFormat(track), surface, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val end = System.currentTimeMillis() + 10_000
            while (System.currentTimeMillis() < end) {
                val input = codec.dequeueInputBuffer(10_000)
                if (input >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                    check(size >= 0) { "終わりまで1コマも出なかった" }
                    codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
                val output = codec.dequeueOutputBuffer(info, 10_000)
                if (output >= 0) {
                    codec.releaseOutputBuffer(output, true)
                    Thread.sleep(300) // 片付ける前に、コマを渡し終えるのを待つ
                    return
                }
            }
            error("10秒待っても1コマも出なかった")
        } finally {
            codec.release()
            surface.release()
            extractor.release()
        }
    }

    private fun draw() {
        fun shader(type: Int, code: String) = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, code)
            GLES20.glCompileShader(it)
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(
            program,
            shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 p; varying vec2 t; void main(){ t = p*0.5+0.5; gl_Position = vec4(p,0.,1.); }"),
        )
        GLES20.glAttachShader(
            program,
            shader(
                GLES20.GL_FRAGMENT_SHADER,
                "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 t; " +
                    "uniform samplerExternalOES s; void main(){ gl_FragColor = texture2D(s, t); }",
            ),
        )
        GLES20.glLinkProgram(program)
        GLES20.glUseProgram(program)
        val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        corners.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
        val position = GLES20.glGetAttribLocation(program, "p")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
}
