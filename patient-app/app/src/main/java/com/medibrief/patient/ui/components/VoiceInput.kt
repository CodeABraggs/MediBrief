package com.medibrief.patient.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.medibrief.patient.audio.VoiceRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Holds the state of one voice recording. It lives in a ViewModel so a
 * recording survives screen rotation.
 */
class RecorderController(context: Context, directory: File = context.cacheDir) {

    private val recorder = VoiceRecorder(context.applicationContext, directory)
    private var timer: Job? = null

    var isRecording by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var recordedFile by mutableStateOf<File?>(null)
        private set
    var seconds by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun restore(file: File, durationSeconds: Int) {
        recordedFile = file
        seconds = durationSeconds
    }

    fun start(scope: CoroutineScope) {
        discard()
        try {
            recorder.start()
        } catch (e: Exception) {
            error = "Could not start the microphone. Please try again."
            return
        }
        isRecording = true
        seconds = 0
        timer = scope.launch {
            while (isActive) {
                delay(1000)
                seconds++
                if (seconds * 1000 >= MAX_SECONDS * 1000) stop()
            }
        }
    }

    fun stop() {
        timer?.cancel()
        isRecording = false
        recordedFile = recorder.stop()
        if (recordedFile == null) error = "The recording was too short. Please hold on and speak again."
    }

    fun play() {
        val file = recordedFile ?: return
        error = null
        isPlaying = true
        recorder.play(file) { failed ->
            isPlaying = false
            if (failed) error = "Could not play this recording."
        }
    }

    fun stopPlaying() {
        recorder.stopPlayback()
        isPlaying = false
    }

    fun discard() {
        stopPlaying()
        recordedFile?.delete()
        recordedFile = null
        error = null
    }

    fun release() {
        timer?.cancel()
        recorder.release()
    }

    private companion object {
        const val MAX_SECONDS = 170 // stop a little before the recorder's own 3-minute limit
    }
}

/** Big record / stop / play / re-record controls. Asks for microphone permission when needed. */
@Composable
fun VoiceRecorderPanel(controller: RecorderController, scope: CoroutineScope, recordLabel: String = "🎤  Tap to record",
                       enabled: Boolean = true) {
    val context = LocalContext.current
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && enabled) controller.start(scope)
    }

    fun startRecording() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) controller.start(scope) else askPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            controller.isRecording -> {
                Text("● Recording…  ${formatSeconds(controller.seconds)}",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
                Button(onClick = { controller.stop() }, colors = dangerButtonColors(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp)) {
                    Text("■  Stop recording", style = MaterialTheme.typography.titleMedium)
                }
            }
            controller.recordedFile != null -> {
                Text("✓ Recorded ${formatSeconds(controller.seconds)}", style = MaterialTheme.typography.titleMedium)
                if (controller.isPlaying) {
                    BigButton("■  Stop listening", onClick = { controller.stopPlaying() }, enabled = enabled, secondary = true)
                } else {
                    BigButton("▶  Listen to recording", onClick = { controller.play() }, enabled = enabled, secondary = true)
                }
                BigButton("↺  Record again", onClick = { startRecording() }, enabled = enabled, secondary = true)
            }
            else -> {
                Button(onClick = { startRecording() }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp)) {
                    Text(recordLabel, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        controller.error?.let { ErrorMessage(it) }
    }
}

private fun formatSeconds(total: Int) = "%d:%02d".format(total / 60, total % 60)
