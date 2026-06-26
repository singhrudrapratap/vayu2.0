package com.example.vayuai.voice

import com.example.vayuai.audio.AudioPreprocessor
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

class WakeWordDetector(
    private val model: Model,
    private val onWakeWordDetected: () -> Unit
) {
    private var recognizer: Recognizer? = null

    init {
        recognizer = org.vosk.Recognizer(model, 16000f).apply {
            setWords(true)
            setPartialWords(true)
        }
    }

    fun shouldProcess(buffer: ShortArray): Boolean {
        val energy = buffer.map { it.toInt() * it.toInt() }.average()
        return energy > 1000
    }

    fun processBuffer(buffer: ShortArray) {
        if (!shouldProcess(buffer)) return

        val processed = AudioPreprocessor.processAudioBuffer(buffer)

        recognizer?.let { rec ->
            if (rec.acceptWaveForm(processed, processed.size)) {
                val result = rec.result
                val text = JSONObject(result).getString("text")

                if (text.contains("vayu", ignoreCase = true) ||
                    text.contains("वायु")
                ) {
                    onWakeWordDetected()
                }
            }
        }
    }

    fun destroy() {
        recognizer?.close()
    }
}