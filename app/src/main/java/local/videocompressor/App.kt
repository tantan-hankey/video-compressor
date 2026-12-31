package local.videocompressor

import android.app.Application
import kotlin.concurrent.thread
import local.videocompressor.media.OutputStore

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // 前回、圧縮の途中でアプリが落ちていたら、作りかけが残っているので片付ける。
        // 起動した時点より前のものだけが相手なので、これから始める圧縮には触らない
        val startedAt = System.currentTimeMillis()
        thread(name = "cleanup") { OutputStore(this).deleteLeftovers(startedAt) }
    }
}
