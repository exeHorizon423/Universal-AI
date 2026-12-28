package com.universalai.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

sealed interface Screen {
    data object Dashboard : Screen
    data object Chat : Screen
    data object Models : Screen
    data object History : Screen
    data object Settings : Screen
    data object Keys : Screen
    data object Directory : Screen
}

enum class KeyState { NONE, UNVERIFIED, CHECKING, VERIFIED, FAILED }

class AppState(val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())

    val prefs = Prefs(app)
    val vault = KeyVault(app)
    val store = ChatStore(app)
    private val cache = ModelCache(app)
    val api = ProviderApi()
    val stt = Stt(app)
    val tts = Tts(app)

    // ------------------------------------------------------------ navigation / settings
    val stack = mutableStateListOf<Screen>(Screen.Dashboard)
    val screen: Screen get() = stack.last()
    fun go(s: Screen) { if (screen != s) stack.add(s) }
    fun back(): Boolean { if (stack.size > 1) { stack.removeAt(stack.lastIndex); return true }; return false }
    fun goHome() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }

    var theme by mutableStateOf(prefs.theme)
    var sttLang by mutableStateOf(prefs.sttLang)
    var ttsLang by mutableStateOf(prefs.ttsLang)
    var speed by mutableStateOf(prefs.speed)
    var online by mutableStateOf(true)
    var toast by mutableStateOf<String?>(null)

    fun say(msg: String) { toast = msg }
    fun setThemeMode(v: String) { theme = v; prefs.theme = v }
    fun setStt(v: String) { sttLang = v; prefs.sttLang = v }
    fun setTts(v: String) { ttsLang = v; prefs.ttsLang = v }
    fun setSpeedValue(v: Float) { speed = v; prefs.speed = v; tts.setSpeed(v) }

    // ------------------------------------------------------------ keys and models
    val keyState = mutableStateMapOf<Provider, KeyState>()
    val keyMessage = mutableStateMapOf<Provider, String>()
    val models = mutableStateMapOf<Provider, List<ModelInfo>>()
    val refreshing = mutableStateMapOf<Provider, Boolean>()
    var pickForCurrentChat by mutableStateOf(false)

    fun unlocked(p: Provider) = keyState[p] == KeyState.VERIFIED

    init {
        for (p in Provider.entries) {
            keyState[p] = when {
                !vault.has(p) -> KeyState.NONE
                vault.isVerified(p) -> KeyState.VERIFIED
                else -> KeyState.UNVERIFIED
            }
        }
        runCatching {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            online = cm.activeNetwork != null
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { main.post { online = true } }
                override fun onLost(network: Network) { main.post { online = false } }
            })
        }
        tts.onProblem = { say(it) }
        tts.onState = { if (it == Tts.State.IDLE) speakingId = null }
    }

    /** Lazily loads a provider's model list (cache first, network if no cache). */
    fun ensureModels(p: Provider) {
        if (!unlocked(p) || models.containsKey(p)) return
        scope.launch {
            val c = withContext(Dispatchers.IO) { cache.read(p) }
            if (c != null && c.isNotEmpty()) models[p] = c else refreshModels(p)
        }
    }

    fun refreshModels(p: Provider) {
        val key = vault.get(p) ?: return
        if (refreshing[p] == true) return
        refreshing[p] = true
        scope.launch {
            try {
                val l = api.listModels(p, key)
                if (l.isEmpty()) {
                    markFailed(p, "No chat models are available for this key.")
                } else {
                    models[p] = l
                    withContext(Dispatchers.IO) { cache.write(p, l) }
                    keyState[p] = KeyState.VERIFIED; vault.setVerified(p, true); keyMessage.remove(p)
                }
            } catch (e: ApiException) {
                if (e.code == 401 || e.code == 403 || e.code == 400) markFailed(p, e.userMessage()) else say(e.userMessage())
            } catch (e: IOException) {
                say(if (online) "Connection problem: ${e.message}" else "No internet connection.")
            } finally { refreshing[p] = false }
        }
    }

    private fun markFailed(p: Provider, msg: String) {
        keyState[p] = KeyState.FAILED; vault.setVerified(p, false); keyMessage[p] = msg; models.remove(p)
    }

    fun saveKey(p: Provider, raw: String) {
        val k = raw.trim()
        if (k.length < 10 || k.any { it.isWhitespace() }) { say("That does not look like an API key."); return }
        runCatching { vault.put(p, k) }.onFailure { say("Could not store the key securely: ${it.message}"); return }
        models.remove(p); cache.clear(p); keyMessage.remove(p)
        keyState[p] = KeyState.UNVERIFIED
        verify(p)
    }

    fun verify(p: Provider) {
        val key = vault.get(p) ?: run { say("No key saved for ${p.title}."); return }
        keyState[p] = KeyState.CHECKING; keyMessage.remove(p)
        scope.launch {
            try {
                val l = api.listModels(p, key)
                if (l.isEmpty()) markFailed(p, "Key accepted but no chat models are available to this account.")
                else {
                    models[p] = l
                    withContext(Dispatchers.IO) { cache.write(p, l) }
                    vault.setVerified(p, true); keyState[p] = KeyState.VERIFIED
                    say("${p.title}: key verified, ${l.size} models unlocked.")
                }
            } catch (e: ApiException) {
                markFailed(p, e.userMessage())
            } catch (e: IOException) {
                keyState[p] = KeyState.UNVERIFIED
                keyMessage[p] = if (online) "Connection problem: ${e.message}" else "No internet connection."
            }
        }
    }

    fun removeKey(p: Provider) {
        vault.remove(p); cache.clear(p); models.remove(p); keyMessage.remove(p); keyState[p] = KeyState.NONE
        if (chatModel?.provider == p && streaming) stopGeneration()
    }

    // ------------------------------------------------------------ chat
    var chatId by mutableStateOf<String?>(null)
    var chatTitle by mutableStateOf("New chat")
    var chatModel by mutableStateOf<ModelInfo?>(null)
    private var chatCreated = 0L
    val messages = mutableStateListOf<Msg>()
    var streaming by mutableStateOf(false)
    var input by mutableStateOf("")
    private var job: Job? = null
    private var userStopped = false

    private fun newId() = UUID.randomUUID().toString().take(12)

    fun defaultModel(): ModelInfo? {
        val lp = Provider.fromKey(prefs.lastProvider)
        val lm = prefs.lastModel
        if (lp != null && lm != null && unlocked(lp)) {
            models[lp]?.firstOrNull { it.id == lm }?.let { return it }
        }
        for (p in Provider.entries) if (unlocked(p)) models[p]?.firstOrNull()?.let { return it }
        return null
    }

    fun newChat(model: ModelInfo?) {
        if (streaming) stopGeneration()
        stopVoice()
        chatId = null; chatTitle = "New chat"; chatCreated = 0L
        messages.clear(); input = ""
        chatModel = model ?: defaultModel()
        goHome(); go(Screen.Chat)
    }

    fun chooseModel(m: ModelInfo) {
        prefs.lastProvider = m.provider.key; prefs.lastModel = m.id
        if (pickForCurrentChat && stack.contains(Screen.Chat)) {
            chatModel = m
            pickForCurrentChat = false
            back()
            persist()
        } else newChat(m)
    }

    fun openChat(id: String) {
        scope.launch {
            val c = withContext(Dispatchers.IO) { store.load(id) } ?: run { say("Chat not found."); return@launch }
            if (streaming) stopGeneration()
            stopVoice()
            val p = Provider.fromKey(c.provider)
            chatId = c.id; chatTitle = c.title; chatCreated = c.created
            chatModel = p?.let {
                ModelInfo(it, c.modelId, c.modelName, runCatching { Tier.valueOf(c.tier) }.getOrDefault(Tier.PAID), "")
            }
            messages.clear(); messages.addAll(c.messages); input = ""
            if (p != null) ensureModels(p)
            goHome(); go(Screen.Chat)
        }
    }

    private fun persist() {
        val m = chatModel ?: return
        val id = chatId ?: return
        if (messages.isEmpty()) return
        val c = Chat(id, chatTitle, m.provider.key, m.id, m.name, m.tier.name, chatCreated,
            System.currentTimeMillis(), messages.toList())
        scope.launch(Dispatchers.IO) { store.save(c); refreshHistoryInternal() }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || streaming) return
        val m = chatModel ?: run { say("Select a model first."); return }
        if (!unlocked(m.provider)) { say("Verify your ${m.provider.title} API key first."); return }
        if (chatId == null) {
            chatId = newId(); chatCreated = System.currentTimeMillis()
            chatTitle = t.replace('\n', ' ').take(40)
        }
        messages.add(Msg(newId(), Role.USER, t))
        input = ""
        runAssistant()
    }

    private fun runAssistant() {
        val m = chatModel ?: return
        val key = vault.get(m.provider) ?: run { say("API key missing."); return }
        val aid = newId()
        val history = Wire.build(messages.toList())
        persist()
        messages.add(Msg(aid, Role.ASSISTANT, ""))
        streaming = true; userStopped = false
        val sb = StringBuffer()
        val lastUi = java.util.concurrent.atomic.AtomicLong(0L)
        job = scope.launch {
            var err: String? = null
            try {
                api.stream(m.provider, key, m.id, history) { d ->
                    sb.append(d)
                    val now = System.currentTimeMillis()
                    if (now - lastUi.get() > 70) { lastUi.set(now); main.post { replaceText(aid, sb.toString()) } }
                }
            } catch (e: CancellationException) {
                // stopped by user
            } catch (e: ApiException) {
                err = e.userMessage()
            } catch (e: IOException) {
                err = if (userStopped) null else if (!online) "No internet connection." else "Connection problem: ${e.message ?: "network error"}"
            } catch (e: Exception) {
                err = e.message ?: "Unexpected error."
            }
            val finalText = sb.toString()
            val i = messages.indexOfLast { it.id == aid }
            if (finalText.isEmpty()) {
                if (i >= 0) {
                    if (err != null) messages[i] = messages[i].copy(text = err, error = true) else messages.removeAt(i)
                }
            } else {
                if (i >= 0) messages[i] = messages[i].copy(text = finalText)
                if (err != null) messages.add(Msg(newId(), Role.ASSISTANT, err, error = true))
            }
            streaming = false
            persist()
        }
    }

    private fun replaceText(id: String, text: String) {
        if (!streaming) return
        val i = messages.indexOfLast { it.id == id }
        if (i >= 0) messages[i] = messages[i].copy(text = text)
    }

    fun stopGeneration() {
        userStopped = true
        api.abort()
        job?.cancel()
    }

    fun regenerate() {
        if (streaming) return
        while (messages.isNotEmpty() && messages.last().role == Role.ASSISTANT) messages.removeAt(messages.lastIndex)
        if (messages.isEmpty() || messages.last().role != Role.USER) { persist(); return }
        val m = chatModel ?: run { say("Select a model first."); return }
        if (!unlocked(m.provider)) { say("Verify your ${m.provider.title} API key first."); return }
        runAssistant()
    }

    fun editUser(id: String, newText: String) {
        if (streaming) return
        val i = messages.indexOfFirst { it.id == id }
        if (i < 0 || newText.isBlank()) return
        while (messages.size > i) messages.removeAt(messages.lastIndex)
        send(newText)
    }

    fun deleteMessage(id: String) {
        if (streaming) return
        messages.removeAll { it.id == id }
        persist()
    }

    // ------------------------------------------------------------ history
    val history = mutableStateListOf<ChatMeta>()
    var historyQuery by mutableStateOf("")

    fun refreshHistory() { scope.launch(Dispatchers.IO) { refreshHistoryInternal() } }
    private fun refreshHistoryInternal() {
        val l = store.list()
        main.post { history.clear(); history.addAll(l) }
    }

    fun renameChat(id: String, title: String) {
        val t = title.trim().ifEmpty { return }
        if (id == chatId) chatTitle = t
        scope.launch(Dispatchers.IO) { store.rename(id, t); refreshHistoryInternal() }
    }

    fun deleteChat(id: String) {
        scope.launch(Dispatchers.IO) { store.delete(id); refreshHistoryInternal() }
        if (id == chatId) { messages.clear(); chatId = null; chatTitle = "New chat" }
    }

    fun deleteAllChats() {
        if (streaming) stopGeneration()
        scope.launch(Dispatchers.IO) { store.deleteAll(); refreshHistoryInternal() }
        messages.clear(); chatId = null; chatTitle = "New chat"
    }

    fun wipeEverything() {
        deleteAllChats()
        for (p in Provider.entries) removeKey(p)
        prefs.clear()
        theme = "system"; sttLang = "bn"; ttsLang = "auto"; speed = 1f
    }

    // ------------------------------------------------------------ voice
    var listening by mutableStateOf(false)
    var voiceMode by mutableStateOf(false)
    var speakingId by mutableStateOf<String?>(null)
    private var sttBase = ""
    private var emptyTurns = 0

    val ttsState: Tts.State get() = ttsStateHolder
    private var ttsStateHolder by mutableStateOf(Tts.State.IDLE)

    init {
        val prev = tts.onState
        tts.onState = { s -> ttsStateHolder = s; prev(s) }
    }

    fun toggleDictation() {
        if (listening) { stt.stop(); return }
        if (voiceMode) return
        tts.stop()
        sttBase = input.trim()
        listening = true
        stt.start(Lang.sttTag(sttLang), object : Stt.Listener {
            override fun onPartial(text: String) { input = join(sttBase, text) }
            override fun onFinal(text: String) { listening = false; if (text.isNotBlank()) input = join(sttBase, text) }
            override fun onError(code: Int, message: String) {
                listening = false
                if (code != 5) say(message)
            }
        })
    }

    private fun join(a: String, b: String) = if (a.isEmpty()) b else if (b.isEmpty()) a else "$a $b"

    fun speakMessage(m: Msg) {
        if (speakingId == m.id) { if (ttsState == Tts.State.SPEAKING) tts.pause() else tts.resume(); return }
        stopListeningOnly()
        speakingId = m.id
        tts.speak(m.text, ttsLang, speed)
    }

    fun ttsStop() { tts.stop(); speakingId = null }

    private fun stopListeningOnly() { stt.cancel(); listening = false }

    fun stopVoice() {
        voiceMode = false
        stopListeningOnly()
        tts.stop(); speakingId = null
    }

    fun toggleVoiceMode() {
        if (voiceMode) { stopVoice(); return }
        val m = chatModel
        if (m == null || !unlocked(m.provider)) { say("Select a verified model first."); return }
        voiceMode = true; emptyTurns = 0
        voiceListen()
    }

    private fun voiceListen() {
        if (!voiceMode) return
        tts.stop()
        listening = true
        stt.start(Lang.sttTag(sttLang), object : Stt.Listener {
            override fun onPartial(text: String) { input = text }
            override fun onFinal(text: String) {
                listening = false
                if (!voiceMode) return
                if (text.isBlank()) { retryListen(); return }
                emptyTurns = 0
                send(text)
                scope.launch {
                    job?.join()
                    if (!voiceMode) return@launch
                    val last = messages.lastOrNull()
                    if (last != null && last.role == Role.ASSISTANT && !last.error) {
                        speakingId = last.id
                        tts.speak(last.text, ttsLang, speed) { if (voiceMode) voiceListen() }
                    } else { voiceMode = false }
                }
            }
            override fun onError(code: Int, message: String) {
                listening = false
                if (!voiceMode) return
                if (code == 7 || code == 6) retryListen() else { voiceMode = false; say(message) }
            }
        })
    }

    private fun retryListen() {
        if (++emptyTurns >= 3) { voiceMode = false; say("Voice mode stopped: nothing was heard."); return }
        scope.launch { delay(400); voiceListen() }
    }
}
