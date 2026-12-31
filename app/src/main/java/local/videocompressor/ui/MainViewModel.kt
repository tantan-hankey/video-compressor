package local.videocompressor.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.videocompressor.core.CompressError
import local.videocompressor.core.Preset
import local.videocompressor.core.VideoInfo
import local.videocompressor.media.CompressResult
import local.videocompressor.media.CompressStep
import local.videocompressor.media.MediaProbe
import local.videocompressor.media.VideoCompressor

data class Working(val step: CompressStep, val startedAt: Long)

data class UiState(
    val source: Uri? = null,
    val info: VideoInfo? = null,
    val isLoading: Boolean = false,
    val preset: Preset = Preset.CLEAN,
    val working: Working? = null,
    val result: CompressResult? = null,
    val error: CompressError? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val probe = MediaProbe(app)
    private val compressor = VideoCompressor(app)
    private var loadJob: Job? = null
    private var compressJob: Job? = null

    fun choose(uri: Uri) {
        if (_state.value.working != null) return
        loadJob?.cancel()
        _state.update { UiState(source = uri, isLoading = true, preset = it.preset) }
        loadJob = viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { probe.read(uri) }
                _state.update { it.copy(info = info, isLoading = false) }
            } catch (e: CompressError) {
                _state.update { it.copy(source = null, isLoading = false, error = e) }
            }
        }
    }

    fun setPreset(preset: Preset) = _state.update { it.copy(preset = preset) }

    fun start() {
        val now = _state.value
        val source = now.source ?: return
        val info = now.info ?: return
        if (now.working != null) return
        val startedAt = SystemClock.elapsedRealtime()
        _state.update { it.copy(result = null, error = null, working = Working(CompressStep.Preparing, startedAt)) }
        compressJob = viewModelScope.launch {
            try {
                val result = compressor.compress(source, info, now.preset) { step ->
                    _state.update { it.copy(working = Working(step, startedAt)) }
                }
                _state.update { it.copy(working = null, result = result) }
            } catch (e: CompressError) {
                _state.update { it.copy(working = null, error = e) }
            } catch (e: CancellationException) {
                _state.update { it.copy(working = null) }
                throw e
            }
        }
    }

    fun cancel() {
        compressJob?.cancel()
    }
}
