package local.videocompressor.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import local.videocompressor.BuildConfig
import local.videocompressor.core.CompressError
import local.videocompressor.core.Format
import local.videocompressor.core.Hdr
import local.videocompressor.core.Preset
import local.videocompressor.core.VideoInfo
import local.videocompressor.media.CompressResult
import local.videocompressor.media.CompressStep
import local.videocompressor.media.OutputStore

@Composable
fun MainScreen(model: MainViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let(model::choose) }
    val pick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) }

    Surface(Modifier.fillMaxSize()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.verticalScroll(rememberScrollState())) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.safeDrawingPadding().widthIn(max = 640.dp).fillMaxWidth().padding(16.dp),
            ) {
                Text("動画圧縮", style = MaterialTheme.typography.headlineMedium)
                val working = state.working
                if (working != null) {
                    WorkingPart(working, model::cancel)
                } else {
                    BigButton(if (state.info == null) "動画を選ぶ" else "別の動画を選ぶ", primary = state.info == null, onClick = pick)
                    if (state.isLoading) Text("動画を調べています…")
                    state.error?.let { ErrorPart(it) }
                    state.info?.let { info ->
                        SourcePart(info)
                        PresetPart(state.preset, model::setPreset)
                        BigButton("圧縮する", primary = true, onClick = model::start)
                    }
                    val source = state.source
                    val result = state.result
                    if (result != null && source != null) {
                        HorizontalDivider()
                        ResultPart(result)
                        ComparePlayer(result, source)
                    }
                }
                Text(
                    "元の動画は変えません。お試し版 ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BigButton(label: String, primary: Boolean, onClick: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    if (primary) {
        Button(onClick, modifier) { Text(label, style = MaterialTheme.typography.titleMedium) }
    } else {
        OutlinedButton(onClick, modifier) { Text(label, style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun SourcePart(info: VideoInfo) {
    Column {
        Text("選んだ動画", style = MaterialTheme.typography.titleMedium)
        Text("${Format.size(info.sizeBytes)}・${Format.duration(info.durationMs)}")
        Text("${info.width}×${info.height}・${Format.fps(info.fps)}・${Format.codec(info.videoMime)}・${Format.bitrate(info.totalBitrate)}")
        if (info.hdr != Hdr.NONE) Text("${info.hdr.label}の動画です")
    }
}

@Composable
private fun PresetPart(selected: Preset, onSelect: (Preset) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Preset.entries.forEach { preset ->
            val isSelected = preset == selected
            OutlinedCard(
                border = BorderStroke(
                    if (isSelected) 2.dp else 1.dp,
                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(isSelected, role = Role.RadioButton) { onSelect(preset) }
                        .padding(12.dp),
                ) {
                    RadioButton(isSelected, onClick = null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(preset.label, style = MaterialTheme.typography.titleMedium)
                        Text(preset.description, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkingPart(working: Working, onCancel: () -> Unit) {
    BackHandler { } // 圧縮中に「戻る」で閉じてしまわないように
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(working.startedAt) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    val elapsed = (now - working.startedAt).coerceAtLeast(0)
    val step = working.step

    Text(
        when (step) {
            is CompressStep.Preparing -> "準備しています…"
            is CompressStep.Encoding -> "圧縮しています… ${step.percent}%"
            is CompressStep.Saving -> "保存しています…"
        },
        style = MaterialTheme.typography.titleLarge,
    )
    if (step is CompressStep.Encoding) {
        LinearProgressIndicator(progress = { step.percent / 100f }, modifier = Modifier.fillMaxWidth())
        if (step.isRetry) Text("最初の方式では失敗したので、別の方式でやり直しています。")
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    val remaining = if (step is CompressStep.Encoding && !step.isRetry && step.percent >= 3) {
        "・残り 約${Format.duration((elapsed * (100 - step.percent) / step.percent / 1000).coerceAtLeast(1) * 1000).replace(".0", "")}"
    } else ""
    Text("経過 ${elapsed / 60_000}分${elapsed / 1000 % 60}秒$remaining")
    Text("終わるまで、この画面を開いたままにしてください。")
    BigButton("やめる", primary = false, onClick = onCancel)
}

@Composable
private fun ErrorPart(error: CompressError) {
    Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("できませんでした", style = MaterialTheme.typography.titleMedium)
            Text(error.message)
            Text("元の動画はそのままです。作りかけのファイルは残していません。")
            error.detail?.let {
                Text("くわしい情報：", style = MaterialTheme.typography.bodySmall)
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) }
                CopyButton("くわしい情報をコピー", "${error.message}\n$it")
            }
        }
    }
}

@Composable
private fun ResultPart(result: CompressResult) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            Format.change(result.before.sizeBytes, result.after.sizeBytes),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        if (result.isBigger) {
            Text(
                "圧縮版のほうが小さくなりませんでした。この動画は、元のまま残すのがおすすめです。",
                color = MaterialTheme.colorScheme.error,
            )
        }
        val speed = Format.speed(result.before.durationMs, result.encodeMs)
        Text("かかった時間：${Format.duration(result.encodeMs + result.saveMs)}")
        Text(
            "内訳：圧縮 ${Format.duration(result.encodeMs)}${speed?.let { "（$it）" }.orEmpty()}、保存 ${Format.duration(result.saveMs)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        CompareTable(result.rows())
        Text("エンコーダー（圧縮の担当）：${result.encoderName ?: "不明"}")
        Text(result.hardwareLabel, style = MaterialTheme.typography.bodyMedium)
        result.notes().forEach { Text("※ $it") }
        Text("保存先：本体の ${OutputStore.FOLDER}\n${result.displayName}", style = MaterialTheme.typography.bodyMedium)
        CopyButton("この結果をコピー", result.report())
    }
}

@Composable
private fun CompareTable(rows: List<CompareRow>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TableRow(CompareRow("", "圧縮前", "圧縮後"), FontWeight.Bold)
            rows.forEach { TableRow(it) }
        }
    }
}

@Composable
private fun TableRow(row: CompareRow, weight: FontWeight? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val style = MaterialTheme.typography.bodyMedium
        Text(row.name, Modifier.weight(0.8f), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(row.before, Modifier.weight(1f), style = style, fontWeight = weight)
        Text(row.after, Modifier.weight(1f), style = style, fontWeight = weight ?: FontWeight.Medium)
    }
}

@Composable
private fun CopyButton(label: String, text: String) {
    val context = LocalContext.current
    var copied by remember(text) { mutableStateOf(false) }
    OutlinedButton(onClick = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("動画圧縮", text))
        copied = true
    }) { Text(if (copied) "コピーしました" else label) }
}
