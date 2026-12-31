package local.videocompressor.ui

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import local.videocompressor.core.Format
import local.videocompressor.media.CompressResult

/** 圧縮版の再生。「元の動画」に切り替えると、同じ場面で画質を見比べられる */
@Composable
fun ComparePlayer(result: CompressResult, original: Uri) {
    var showOriginal by rememberSaveable(result.uri) { mutableStateOf(false) }
    var positionMs by rememberSaveable(result.uri) { mutableIntStateOf(0) }
    var isPlaying by remember(result.uri) { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var failed by remember(result.uri, showOriginal) { mutableStateOf(false) }
    var view by remember { mutableStateOf<VideoView?>(null) }

    val uri = if (showOriginal) original else result.uri
    val durationMs = result.after.durationMs.coerceAtLeast(1).toInt()
    val ratio = result.after.width.toFloat() / result.after.height
    val maxHeight = minOf(460, LocalConfiguration.current.screenHeightDp * 8 / 10).dp

    LaunchedEffect(view, uri) {
        val video = view ?: return@LaunchedEffect
        video.setOnPreparedListener {
            video.seekTo(positionMs)
            if (isPlaying) video.start()
        }
        video.setOnCompletionListener {
            isPlaying = false
            positionMs = 0
            video.seekTo(0)
        }
        video.setOnErrorListener { _, _, _ ->
            failed = true
            isPlaying = false
            true
        }
        video.setVideoURI(uri)
        while (true) {
            delay(200)
            if (isPlaying && !isDragging && video.isPlaying) positionMs = video.currentPosition
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        view?.pause()
        isPlaying = false
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Choice("圧縮版", !showOriginal, Modifier.weight(1f)) { showOriginal = false }
            Choice("元の動画", showOriginal, Modifier.weight(1f)) { showOriginal = true }
        }
        AndroidView(
            factory = { VideoView(it).also { created -> view = created } },
            onRelease = {
                it.stopPlayback()
                view = null
            },
            modifier = Modifier.widthIn(max = maxHeight * ratio).aspectRatio(ratio),
        )
        if (failed) {
            Text("この動画を再生できませんでした。フォトのアプリで開けるか確かめてください。", color = MaterialTheme.colorScheme.error)
        }
        Slider(
            value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
            valueRange = 0f..durationMs.toFloat(),
            onValueChange = {
                isDragging = true
                positionMs = it.toInt()
                view?.seekTo(positionMs)
            },
            onValueChangeFinished = { isDragging = false },
        )
        Text("${Format.duration(positionMs.toLong())} ／ ${Format.duration(durationMs.toLong())}", style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = {
                if (isPlaying) view?.pause() else view?.start()
                isPlaying = !isPlaying
            },
            enabled = !failed,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text(if (isPlaying) "一時停止" else "再生") }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) Button(onClick, modifier) { Text(label) } else OutlinedButton(onClick, modifier) { Text(label) }
}
