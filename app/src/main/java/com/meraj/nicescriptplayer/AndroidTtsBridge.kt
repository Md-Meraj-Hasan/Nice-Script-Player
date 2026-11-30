package com.meraj.nicescriptplayer

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline fallback TTS bridge for Chaquopy/Python callers.
 * Uses the speech engines installed on the Android device; voice data availability
 * depends on the device and the languages installed by the user.
 */
class AndroidTtsBridge(context: Context) {
    private val readyLatch = CountDownLatch(1)
    @Volatile private var initStatus: Int = TextToSpeech.ERROR
    @Volatile private var lastError: String? = null
    private val engine = TextToSpeech(context.applicationContext) { status ->
        initStatus = status
        readyLatch.countDown()
    }

    fun isReady(timeoutSeconds: Long = 15): Boolean {
        readyLatch.await(timeoutSeconds, TimeUnit.SECONDS)
        return initStatus == TextToSpeech.SUCCESS
    }

    @Synchronized
    fun synthesizeToFile(
        text: String,
        outputPath: String,
        languageTag: String = "en-US",
        speechRate: Float = 1.0f,
        speechPitch: Float = 1.0f,
        timeoutSeconds: Long = 120
    ): Boolean {
        if (text.isBlank() || !isReady()) {
            lastError = "TTS engine is not ready or text is empty"
            return false
        }
        val locale = Locale.forLanguageTag(languageTag)
        val languageResult = engine.setLanguage(locale)
        if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
            languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            lastError = "Language/voice data is not installed: $languageTag"
            return false
        }

        engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
        engine.setPitch(speechPitch.coerceIn(0.5f, 2.0f))
        val output = File(outputPath)
        output.parentFile?.mkdirs()
        if (output.exists()) output.delete()

        val done = CountDownLatch(1)
        val success = AtomicBoolean(false)
        val utteranceId = "nice-tts-${System.nanoTime()}"
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) {
                if (id == utteranceId) {
                    success.set(true)
                    done.countDown()
                }
            }
            @Deprecated("Deprecated by Android API")
            override fun onError(id: String) {
                if (id == utteranceId) {
                    lastError = "Android TTS synthesis failed"
                    done.countDown()
                }
            }
            override fun onError(id: String, errorCode: Int) {
                if (id == utteranceId) {
                    lastError = "Android TTS synthesis failed (code $errorCode)"
                    done.countDown()
                }
            }
        })

        val params = Bundle()
        val result = engine.synthesizeToFile(text, params, output, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            lastError = "Android TTS rejected synthesis request (code $result)"
            return false
        }
        if (!done.await(timeoutSeconds, TimeUnit.SECONDS)) {
            lastError = "Android TTS synthesis timed out"
            return false
        }
        return success.get() && output.exists() && output.length() > 0
    }

    fun getLastError(): String = lastError ?: ""
    fun shutdown() = engine.shutdown()
}
