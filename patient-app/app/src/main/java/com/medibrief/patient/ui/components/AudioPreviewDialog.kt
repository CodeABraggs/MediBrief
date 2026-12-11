package com.medibrief.patient.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.medibrief.patient.audio.VoiceRecorder
import com.medibrief.patient.data.AppException
import com.medibrief.patient.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal sealed interface AudioPreview {
    data class Local(val name: String, val file: File) : AudioPreview
    data class Visit(val id: Long, val recordingCount: Int) : AudioPreview
}

@Composable
internal fun AudioPreviewDialog(repository: Repository, source: AudioPreview, onClose: () -> Unit) {
    var recording by remember(source) { mutableIntStateOf(1) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            ScreenScaffold(title = "Audio preview", onBack = onClose) {
                when (source) {
                    is AudioPreview.Local -> Text(source.name, style = MaterialTheme.typography.titleMedium)
                    is AudioPreview.Visit -> {
                        if (source.recordingCount > 1) {
                            SecondaryText("Recording $recording of ${source.recordingCount}")
                            androidx.compose.foundation.layout.Row {
                                TextButton(enabled = recording > 1, onClick = { recording-- }) { Text("Previous") }
                                TextButton(enabled = recording < source.recordingCount, onClick = { recording++ }) { Text("Next") }
                            }
                        }
                    }
                }
                key(source, recording) { AudioClipPlayer(repository, source, recording) }
            }
        }
    }
}

@Composable
private fun AudioClipPlayer(repository: Repository, source: AudioPreview, recording: Int) {
    val context = LocalContext.current.applicationContext
    val player = remember { VoiceRecorder(context) }
    var playing by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    DisposableEffect(player) { onDispose { player.release() } }

    val loading by produceState<Result<File>?>(null, source, recording, retry) {
        value = null
        var temporary: File? = null
        try {
            val file = when (source) {
                is AudioPreview.Local -> source.file
                is AudioPreview.Visit -> {
                    val destination = withContext(Dispatchers.IO) {
                        File.createTempFile("recording-preview-", ".audio", context.cacheDir).also { temporary = it }
                    }
                    repository.downloadRecording(source.id, recording, destination)
                    destination
                }
            }
            value = Result.success(file)
            awaitCancellation()
        } catch (e: AppException) {
            value = Result.failure(e)
        } catch (e: IOException) {
            value = Result.failure(e)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { temporary?.delete() }
        }
    }

    val state = loading
    when {
        state == null -> Waiting("Loading recording…")
        state.isFailure -> {
            ErrorMessage("Could not open this recording.")
            TextButton(onClick = { retry++ }) { Text("Try again") }
        }
        else -> {
            BigButton(if (playing) "Stop" else "Play recording", onClick = {
                playbackError = false
                if (playing) {
                    player.stopPlayback()
                    playing = false
                } else {
                    playing = true
                    player.play(state.getOrThrow()) { failed ->
                        playing = false
                        playbackError = failed
                    }
                }
            })
            if (playbackError) ErrorMessage("Could not play this audio format on your device.")
        }
    }
}
