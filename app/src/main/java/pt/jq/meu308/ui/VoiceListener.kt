package pt.jq.meu308.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import pt.jq.meu308.msg.Speaker
import java.text.Normalizer

/** Reconhecimento de voz sem janela (como no Android Auto), com um bip antes de ouvir. */
class VoiceListener(private val ctx: Context) {
    private var sr: SpeechRecognizer? = null
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(ctx) &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Ouve uma frase; devolve o texto, ou null se não percebeu / não houve resposta. */
    fun listen(onPartial: (String) -> Unit = {}, onResult: (String?) -> Unit) {
        if (!available) { onResult(null); return }
        cancel()
        try { ToneGenerator(Speaker.beepStream, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 150) } catch (_: Exception) {}
        main.postDelayed({
            val r = SpeechRecognizer.createSpeechRecognizer(ctx)
            sr = r
            var done = false
            fun finish(t: String?) { if (!done) { done = true; onResult(t) } }
            r.setRecognitionListener(object : RecognitionListener {
                override fun onResults(b: Bundle?) { finish(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()) }
                override fun onPartialResults(b: Bundle?) {
                    b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
                }
                override fun onError(error: Int) { finish(null) }
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-PT")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            try { r.startListening(i) } catch (_: Exception) { finish(null) }
        }, 350)
    }

    fun cancel() {
        main.removeCallbacksAndMessages(null)
        try { sr?.cancel(); sr?.destroy() } catch (_: Exception) {}
        sr = null
    }

    companion object {
        private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

        /** true = sim, false = não, null = não percebeu. */
        /** "Parar", "chega", "sair"…: acabar com as mensagens todas. */
        fun stop(s: String?): Boolean {
            val t = norm(s ?: return false)
            if (t.split(" ").count { it.isNotBlank() } > 4) return false
            return Regex("\\b(parar|pare|para tudo|chega|terminar|termina|sair|fechar|fecha|acabar|acaba)\\b").containsMatchIn(t)
        }

        fun yesNo(s: String?): Boolean? {
            val t = norm(s ?: return null)
            // Frases compridas são conversa ou rádio, não uma resposta.
            if (t.split(" ").count { it.isNotBlank() } > 4) return null
            if (Regex("\\b(nao|cancela|cancelar|deixa|agora nao|esquece|nada)\\b").containsMatchIn(t)) return false
            if (Regex("\\b(sim|quero|ok|okay|pode|claro|vamos|ler|ouvir|responder|responde|exato)\\b").containsMatchIn(t)) return true
            return null
        }

        enum class Confirm { SEND, FIX, CANCEL }

        fun confirm(s: String?): Confirm? {
            val t = norm(s ?: return null)
            return when {
                Regex("\\b(corrigir|corrige|repetir|repete|mudar|muda|outra vez|de novo|alterar)\\b").containsMatchIn(t) -> Confirm.FIX
                Regex("\\b(cancelar|cancela|nao|esquece|deixa)\\b").containsMatchIn(t) -> Confirm.CANCEL
                Regex("\\b(enviar|envia|manda|mandar|sim|ok|pode|isso)\\b").containsMatchIn(t) -> Confirm.SEND
                else -> null
            }
        }
    }
}
