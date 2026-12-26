package com.ammaclose.app.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import java.io.File

class AudioController(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var durationMs = 0

    // The UI only polls during playback. Reading position while preparing can
    // put MediaPlayer into its error state on some Android versions.
    fun playbackFraction(): Float {
        val active = player ?: return 0f
        if (durationMs <= 0) return 0f
        return try { (active.currentPosition.toFloat() / durationMs).coerceIn(0f, 1f) }
        catch (_: IllegalStateException) { 0f }
    }
    private var output: File? = null

    fun start(file: File) {
        stopPlayback()
        @Suppress("DEPRECATION")
        val active = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            active.setAudioSource(MediaRecorder.AudioSource.MIC)
            active.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            active.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            active.setOutputFile(file.absolutePath)
            active.prepare()
            active.start()
            recorder = active
            output = file
        } catch (error: Exception) {
            active.release()
            file.delete()
            throw error
        }
    }

    fun peak() = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)

    fun finish(): File? {
        val active = recorder ?: return null
        recorder = null
        val file = output
        output = null
        return try { active.stop(); file } catch (_: RuntimeException) { file?.delete(); null } finally { active.release() }
    }
    fun cancel() { finish()?.delete() }
    private var playbackCleanup: (() -> Unit)? = null

    fun play(file: File, onError: () -> Unit, onDone: () -> Unit) {
        playFile(file, null, onError, onDone)
    }

    fun playSpeech(bytes: ByteArray, onError: () -> Unit, onDone: () -> Unit) {
        val file = File.createTempFile("speech-", ".wav", context.cacheDir)
        try {
            file.writeBytes(bytes)
            playFile(file, { file.delete() }, onError, onDone)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    private fun playFile(file: File, cleanup: (() -> Unit)?, onError: () -> Unit, onDone: () -> Unit) {
        stopPlayback()
        val active = MediaPlayer()
        player = active
        playbackCleanup = cleanup
        try {
            active.setDataSource(file.absolutePath)
            active.setOnPreparedListener {
                if (player === active) {
                    try {
                        active.start()
                        durationMs = active.duration
                    }
                    catch (_: IllegalStateException) { stopPlayback(); onError() }
                }
            }
            active.setOnCompletionListener {
                if (player === active) { stopPlayback(); onDone() }
            }
            active.setOnErrorListener { _, _, _ ->
                if (player === active) { stopPlayback(); onError() }
                true
            }
            active.prepareAsync()
        } catch (error: Exception) {
            stopPlayback()
            throw error
        }
    }

    fun stopPlayback() {
        val active = player
        player = null
        durationMs = 0
        active?.release()
        playbackCleanup?.invoke()
        playbackCleanup = null
    }
    fun close() { cancel(); stopPlayback() }
}
