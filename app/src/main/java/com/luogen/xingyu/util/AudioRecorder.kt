package com.luogen.xingyu.util

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class AudioRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startTime: Long = 0

    val isRecording: Boolean get() = recorder != null

    fun start(): File {
        stop()
        val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context)
        else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(96_000)
        r.setAudioSamplingRate(44_100)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        outputFile = file
        startTime = System.currentTimeMillis()
        return file
    }

    fun stop(): Pair<File, Long>? {
        val r = recorder ?: return null
        val file = outputFile
        val duration = System.currentTimeMillis() - startTime
        runCatching { r.stop() }
        runCatching { r.release() }
        recorder = null
        outputFile = null
        return if (file != null && file.exists() && file.length() > 0) file to duration else null
    }

    fun cancel() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        outputFile?.delete()
        outputFile = null
    }

    fun currentDuration(): Long = if (recorder != null) System.currentTimeMillis() - startTime else 0
}