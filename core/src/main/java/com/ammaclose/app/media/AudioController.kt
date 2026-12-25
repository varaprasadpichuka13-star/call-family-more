package com.ammaclose.app.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import java.io.File

class AudioController(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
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
    fun play(file: File, onDone: () -> Unit) {
        stopPlayback()
        player = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            setOnCompletionListener { stopPlayback(); onDone() }
            prepare()
            start()
        }
    }
    fun stopPlayback() { player?.release(); player = null }
    fun close() { cancel(); stopPlayback() }
}


