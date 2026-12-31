package local.videocompressor.media

import android.content.ContentUris
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * 作業用のファイルと、できあがった動画の保存。
 * このアプリが作ったもの以外は、変えも消しもしない。
 */
class OutputStore(private val context: Context) {
    private val resolver: ContentResolver = context.contentResolver
    private val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val workDir = File(context.cacheDir, "work")

    fun newWorkFile(): File {
        workDir.mkdirs()
        return File.createTempFile("compress", ".mp4", workDir)
    }

    fun freeBytes(): Long = context.cacheDir.usableSpace

    /**
     * 作業用ファイルを「Movies/動画圧縮」に保存する。
     * 書き終わるまではほかのアプリから見えない「準備中」にしておき、失敗したら消す。
     */
    fun save(file: File, displayName: String, checkCancelled: () -> Unit = {}): Uri {
        val uri = resolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, FOLDER)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            },
        ) ?: throw IOException("MediaStore insert returned null")
        try {
            val descriptor = resolver.openFileDescriptor(uri, "w") ?: throw IOException("cannot open $uri")
            descriptor.use {
                FileInputStream(file).channel.use { from ->
                    FileOutputStream(it.fileDescriptor).channel.use { to ->
                        var position = 0L
                        while (position < from.size()) {
                            checkCancelled()
                            val copied = from.transferTo(position, COPY_STEP, to)
                            if (copied <= 0) throw IOException("copy stopped at $position / ${from.size()}")
                            position += copied
                        }
                        to.force(true)
                    }
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    /** 前回の起動で残った作りかけ（作業用ファイルと「準備中」の動画）を消す */
    fun deleteLeftovers(before: Long) {
        workDir.listFiles()?.filter { it.lastModified() < before }?.forEach { it.delete() }
        runCatching {
            val query = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.MediaColumns.DATE_ADDED} < ?",
                )
                putStringArray(
                    ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    arrayOf(context.packageName, (before / 1000).toString()),
                )
            }
            resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), query, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    resolver.delete(ContentUris.withAppendedId(collection, cursor.getLong(0)), null, null)
                }
            }
        }.onFailure { Log.w("OutputStore", "leftover cleanup failed", it) }
    }

    companion object {
        val FOLDER = "${Environment.DIRECTORY_MOVIES}/動画圧縮"
        private const val COPY_STEP = 8L * 1024 * 1024
    }
}
