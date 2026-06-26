package com.example.vayuai.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission

object AudioPreprocessor {

    private const val SAMPLE_RATE = 16000
    private const val BUFFER_SIZE = 4096

    fun processAudioBuffer(buffer: ShortArray): ShortArray {
        // 1. Noise Gate
        val noiseGateThreshold = 500
        val processed = ShortArray(buffer.size) { i ->
            val sample = buffer[i]
            if (kotlin.math.abs(sample.toInt()) < noiseGateThreshold) 0 else sample
        }

        // 2. Normalization
        val maxAmp = processed.maxOfOrNull { kotlin.math.abs(it.toInt()) } ?: 1
        val normalized = if (maxAmp > 0) {
            ShortArray(processed.size) { i ->
                (processed[i].toInt() * 32767 / maxAmp).toShort()
            }
        } else processed

        return normalized
    }

    @RequiresPermission(android.Manifest.permission.RECORD_AUDIO)
    fun getAudioRecord(): AudioRecord {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuffer.coerceAtLeast(BUFFER_SIZE)
        )
    }
}