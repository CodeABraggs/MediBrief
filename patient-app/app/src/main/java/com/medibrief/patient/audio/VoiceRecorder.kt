package com.medibrief.patient.audio

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Records the patient's voice to an .m4a file (AAC audio in an MP4 container).
 * It is small to upload and is a format Whisper (and most speech-to-text services) accept.
 */
class VoiceRecorder(private val context: Context, private val directory: File = context.cacheDir) {

    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var currentFile: File? = null

    fun start(): File {
        stopPlayback()
        directory.mkdirs()
        val file = File(directory, "voice-${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioChannels(1)
        r.setAudioSamplingRate(16_000)
        r.setAudioEncodingBitRate(48_000)
        r.setMaxDuration(MAX_MILLIS)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        currentFile = file
        return file
    }

    /** Stops recording. Returns the file, or null if the recording was too short to keep. */
    fun stop(): File? {
        val r = recorder ?: return null
        recorder = null
        return try {
            r.stop()
            currentFile
        } catch (e: RuntimeException) {
            currentFile?.delete() // stop() fails if almost nothing was recorded
            null
        } finally {
            r.release()
        }
    }

    fun play(file: File, onDone: (failed: Boolean) -> Unit) {
        stopPlayback()
        val media = MediaPlayer()
        player = media
        fun finish(failed: Boolean) {
            if (player !== media) return
            stopPlayback()
            onDone(failed)
        }
        try {
            media.setDataSource(file.absolutePath)
            media.setOnCompletionListener { finish(false) }
            media.setOnErrorListener { _, _, _ -> finish(true); true }
            media.setOnPreparedListener {
                if (player === media) {
                    try { it.start() } catch (_: IllegalStateException) { finish(true) }
                }
            }
            media.prepareAsync()
        } catch (_: Exception) {
            finish(true)
        }
    }

    fun stopPlayback() {
        player?.release()
        player = null
    }

    fun release() {
        stop()
        stopPlayback()
    }

    companion object {
        const val MAX_MILLIS = 3 * 60 * 1000 // 3 minutes is plenty to describe a problem
    }
}
