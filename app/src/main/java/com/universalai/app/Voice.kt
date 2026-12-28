package com.universalai.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

object Lang {
    fun bnLocale(): Locale = if (Locale.getDefault().country == "IN") Locale("bn", "IN") else Locale("bn", "BD")
    fun sttTag(l: String): String = if (l == "bn") bnLocale().toLanguageTag() else "en-US"

    /** "bn" when a clear share of the letters are Bengali, else "en". */
    fun detect(text: String): String {
        var bn = 0; var letters = 0
        for (ch in text) if (ch.isLetter()) { letters++; if (ch.code in 0x0980..0x09FF) bn++ }
        return if (letters > 0 && bn * 4 >= letters) "bn" else "en"
    }
}

object TextChunker {
    /** Strips light markdown and splits into sentence-sized pieces (so pause/resume works). */
    fun split(raw: String, max: Int = 280): List<String> {
        val noCode = raw.replace(Regex("```[\\s\\S]*?```"), " ")
        val clean = noCode.replace(Regex("[*_`#>]+"), "").replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val sentences = Regex("[^.!?।]+[.!?।]*\\s*").findAll(clean).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (s0 in sentences) {
            var s = s0
            while (s.length > max) {
                val cut = s.lastIndexOf(' ', max).let { if (it < 40) max else it }
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
                out.add(s.substring(0, cut).trim()); s = s.substring(cut).trim()
            }
            if (cur.length + s.length + 1 > max && cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(s)
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}

class Stt(private val ctx: Context) {
    interface Listener {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(code: Int, message: String)
    }

    private var rec: SpeechRecognizer? = null
    fun available() = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(langTag: String, l: Listener) {
        cancel()
        if (!available()) { l.onError(-1, "No speech recognition service is installed on this device."); return }
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(l::onPartial)
            }
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                l.onFinal(t)
            }
            override fun onError(e: Int) {
                val msg = when (e) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Speech recognition needs internet, or an offline language pack for this language."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Try again."
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording problem."
                    12, 13 -> "This language is not available for speech recognition on this device."
                    else -> "Speech recognition error ($e)."
                }
                l.onError(e, msg)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        }
        r.startListening(i)
    }

    fun stop() { rec?.stopListening() }
    fun cancel() { rec?.let { runCatching { it.cancel(); it.destroy() } }; rec = null }
}

class Tts(private val ctx: Context) {
    enum class State { IDLE, SPEAKING, PAUSED }

    var state = State.IDLE
        private set
    var onState: (State) -> Unit = {}
    var onProblem: (String) -> Unit = {}

    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: (() -> Unit)? = null
    private var chunks: List<String> = emptyList()
    private var idx = 0
    private var gen = 0
    private var rate = 1f
    private var onDone: (() -> Unit)? = null

    private fun set(s: State) { state = s; onState(s) }

    private fun ensure(then: () -> Unit) {
        if (ready) { then(); return }
        pending = then
        if (engine != null) return
        engine = TextToSpeech(ctx) { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    ready = true
                    engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { main.post { advance(id) } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) { main.post { fail("Speech output error.") } }
                        override fun onError(id: String?, code: Int) { main.post { fail("Speech output error ($code).") } }
                    })
                    pending?.invoke(); pending = null
                } else {
                    engine = null
                    pending = null
                    onProblem("No text-to-speech engine is available on this device.")
                    set(State.IDLE)
                }
            }
        }
    }

    private fun fail(msg: String) { gen++; set(State.IDLE); onProblem(msg) }

    fun speak(text: String, langPref: String, speed: Float, done: (() -> Unit)? = null) {
        val parts = TextChunker.split(text)
        if (parts.isEmpty()) { done?.invoke(); return }
        gen++
        engine?.stop()
        chunks = parts; idx = 0; rate = speed; onDone = done
        val lang = if (langPref == "auto") Lang.detect(text) else langPref
        set(State.SPEAKING)
        ensure {
            val e = engine ?: return@ensure
            val loc = if (lang == "bn") Lang.bnLocale() else Locale.US
            var r = e.setLanguage(loc)
            if (r < TextToSpeech.LANG_AVAILABLE && lang == "bn") r = e.setLanguage(Locale("bn"))
            if (r < TextToSpeech.LANG_AVAILABLE) {
                set(State.IDLE)
                onProblem(if (lang == "bn") "A Bengali voice is not installed in this device's text-to-speech engine."
                else "An English voice is not available in this device's text-to-speech engine.")
                return@ensure
            }
            playNext()
        }
    }

    private fun playNext() {
        val e = engine ?: return
        if (idx >= chunks.size) { set(State.IDLE); val d = onDone; onDone = null; d?.invoke(); return }
        e.setSpeechRate(rate.coerceIn(0.5f, 2f))
        e.speak(chunks[idx], TextToSpeech.QUEUE_FLUSH, null, "u${gen}_$idx")
    }

    private fun advance(id: String?) {
        if (state != State.SPEAKING || id == null || !id.startsWith("u${gen}_")) return
        idx++; playNext()
    }

    fun setSpeed(s: Float) { rate = s }
    fun pause() { if (state == State.SPEAKING) { gen++; engine?.stop(); set(State.PAUSED) } }
    fun resume() { if (state == State.PAUSED) { set(State.SPEAKING); playNext() } }
    fun stop() { gen++; onDone = null; engine?.stop(); set(State.IDLE) }
}
