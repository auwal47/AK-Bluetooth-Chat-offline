package com.akauwal.bluetoothchat

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import java.io.File

class VoiceMessageManager(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var currentRecording: File? = null

    private val voiceFolder = File(context.filesDir, "voice_messages")

    init {
        if (!voiceFolder.exists()) voiceFolder.mkdirs()
    }

    fun startRecording(): File {
        if (recorder != null) {
            throw IllegalStateException("Recording is already in progress")
        }

        val file = File(voiceFolder, "VOICE_${System.currentTimeMillis()}.m4a")
        val newRecorder = MediaRecorder()

        try {
            newRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            newRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            newRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            newRecorder.setAudioEncodingBitRate(64000)
            newRecorder.setAudioSamplingRate(44100)
            newRecorder.setOutputFile(file.absolutePath)
            newRecorder.prepare()
            newRecorder.start()

            recorder = newRecorder
            currentRecording = file
            return file
        } catch (e: Exception) {
            try { newRecorder.release() } catch (_: Exception) {}
            file.delete()
            throw e
        }
    }

    fun stopRecording(): File? {
        val current = recorder ?: return null
        val file = currentRecording
        recorder = null
        currentRecording = null

        return try {
            current.stop()
            current.release()
            file?.takeIf { it.exists() && it.length() > 0L }
        } catch (_: Exception) {
            try { current.release() } catch (_: Exception) {}
            file?.delete()
            null
        }
    }

    fun play(file: File, onComplete: () -> Unit) {
        stopPlayback()

        if (!file.exists() || file.length() == 0L) {
            throw IllegalArgumentException("Voice recording is unavailable")
        }

        val newPlayer = MediaPlayer()
        player = newPlayer

        try {
            newPlayer.setDataSource(file.absolutePath)
            newPlayer.setOnCompletionListener {
                stopPlayback()
                onComplete()
            }
            newPlayer.setOnErrorListener { _, _, _ ->
                stopPlayback()
                true
            }
            newPlayer.prepare()
            newPlayer.start()
        } catch (e: Exception) {
            stopPlayback()
            throw e
        }
    }

    fun stopPlayback() {
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    fun release() {
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        currentRecording?.delete()
        currentRecording = null
        stopPlayback()
    }
}
