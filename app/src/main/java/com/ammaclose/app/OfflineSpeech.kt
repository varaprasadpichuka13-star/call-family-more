package com.ammaclose.app

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.ammaclose.app.data.ServiceFailure
import com.ammaclose.app.data.Starter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal suspend fun readOffline(context: Context, starter: Starter) {
    val ready = CompletableDeferred<Int>()
    val done = CompletableDeferred<Boolean>()
    val engine = TextToSpeech(context.applicationContext) { ready.complete(it) }
    try {
        val success = withTimeoutOrNull(30_000) {
            if (ready.await() != TextToSpeech.SUCCESS) return@withTimeoutOrNull false
            val locale = Locale.forLanguageTag(starter.languageTag)
            val voice = engine.voices.orEmpty().filter {
                it.locale.language == locale.language && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
            }.maxByOrNull { if (it.locale == locale) 1 else 0 }
                ?: throw ServiceFailure("Install an offline ${locale.getDisplayLanguage(Locale.ENGLISH)} voice in Android text-to-speech settings.")
            if (engine.setVoice(voice) != TextToSpeech.SUCCESS) return@withTimeoutOrNull false
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { done.complete(true) }
                @Deprecated("Android compatibility")
                override fun onError(id: String?) { done.complete(false) }
            })
            engine.speak(starter.text, TextToSpeech.QUEUE_FLUSH, null, "starter") == TextToSpeech.SUCCESS && done.await()
        }
        if (success != true) throw ServiceFailure("Could not read aloud. Check Android text-to-speech settings.")
    } finally {
        engine.stop()
        engine.shutdown()
    }
}
