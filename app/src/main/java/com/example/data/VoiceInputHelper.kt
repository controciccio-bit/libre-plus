package com.example.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent

object VoiceInputHelper {
    fun buildSpeechIntent(promptIt: String = "Descrivi il pasto o la nota"): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_PROMPT, promptIt)
        }

    fun isSpeechRecognitionAvailable(context: Context): Boolean {
        val intent = buildSpeechIntent()
        return intent.resolveActivity(context.packageManager) != null
    }

    fun extractTranscript(resultCode: Int, data: Intent?): String? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        val matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return null
        return normalizeTranscript(matches.firstOrNull())
    }

    fun normalizeTranscript(raw: String?): String? =
        raw?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }

    fun mergeIntoEditableField(currentText: String, recognizedRaw: String?): String {
        val clean = normalizeTranscript(recognizedRaw) ?: return currentText
        return if (currentText.isBlank()) {
            clean
        } else {
            "${currentText.trimEnd()} $clean"
        }
    }
}
