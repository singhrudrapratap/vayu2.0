package com.example.vayuai.vosk

import android.content.Context
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

object VoskModelManager {

    fun getModelPath(context: Context): String {
        return File(context.filesDir, "model-hi").absolutePath
    }

    fun createRecognizer(model: Model): Recognizer {
        return Recognizer(model, 16000f).apply {
            setWords(true)
            setPartialWords(true)
        }
    }

    fun cleanTranscription(text: String): String {
        return text
            .replace(Regex("\\s+"), " ")
            .replace(Regex("[^a-zA-Z0-9\\u0900-\\u097F\\s]"), "")
            .trim()
            .lowercase()
    }
}