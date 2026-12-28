package com.universalai.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

class ApiException(val code: Int, msg: String, val retryAfter: Int? = null) : Exception(msg) {
    fun userMessage(): String = when {
        code == 401 || code == 403 -> "The provider rejected this API key (HTTP $code). $message"
        code == 429 -> "Rate limit or quota reached." + (retryAfter?.let { " Retry in ${it}s." } ?: "") + " $message"
        code == 404 -> "Model or endpoint not available for this key. $message"
        code in 500..599 -> "Provider server error ($code). Please try again shortly."
        else -> message ?: "Request failed ($code)"
    }
}

private fun JSONObject.str(k: String): String? = if (isNull(k) || !has(k)) null else optString(k)

class ProviderApi(
    private val bases: Map<Provider, String> = mapOf(
        Provider.GEMINI to "https://generativelanguage.googleapis.com",
        Provider.OPENAI to "https://api.openai.com",
        Provider.CLAUDE to "https://api.anthropic.com",
    ),
) {
    @Volatile private var current: HttpURLConnection? = null

    /** Closes the running stream (called from the Stop button). */
    fun abort() { runCatching { current?.disconnect() } }

    private fun base(p: Provider) = bases.getValue(p)

    private fun open(url: String, headers: Map<String, String>, body: String?, readTimeout: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = readTimeout
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        } else c.requestMethod = "GET"
        val code = c.responseCode
        if (code >= 400) {
            val txt = runCatching { c.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull()
            val retry = c.getHeaderField("retry-after")?.trim()?.toDoubleOrNull()?.toInt()
            c.disconnect()
            throw ApiException(code, extractMessage(txt, code), retry)
        }
        return c
    }

    private fun extractMessage(txt: String?, code: Int): String {
        if (txt.isNullOrBlank()) return "HTTP $code"
        return runCatching {
            val o = if (txt.trimStart().startsWith("[")) JSONArray(txt).getJSONObject(0) else JSONObject(txt)
            val e = o.opt("error")
            when (e) {
                is JSONObject -> e.optString("message", "HTTP $code")
                is String -> e
                else -> txt.take(200)
            }
        }.getOrDefault(txt.take(200))
    }

    private fun headersFor(p: Provider, key: String): Map<String, String> = when (p) {
        Provider.GEMINI -> mapOf("x-goog-api-key" to key)
        Provider.OPENAI -> mapOf("Authorization" to "Bearer $key")
        Provider.CLAUDE -> mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")
    }

    // ---------------------------------------------------------------- model listing / verification

    suspend fun listModels(p: Provider, key: String): List<ModelInfo> = withContext(Dispatchers.IO) {
        when (p) {
            Provider.GEMINI -> listGemini(key)
            Provider.OPENAI -> listOpenAi(key)
            Provider.CLAUDE -> listClaude(key)
        }
    }

    private fun getJson(url: String, p: Provider, key: String): JSONObject {
        val c = open(url, headersFor(p, key), null, 30_000)
        try { return JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }) }
        finally { c.disconnect() }
    }

    private fun listGemini(key: String): List<ModelInfo> {
        val out = ArrayList<ModelInfo>()
        var token: String? = null
        var pages = 0
        do {
            val url = base(Provider.GEMINI) + "/v1beta/models?pageSize=1000" +
                (token?.let { "&pageToken=" + URLEncoder.encode(it, "UTF-8") } ?: "")
            val o = getJson(url, Provider.GEMINI, key)
            val arr = o.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                if ((0 until methods.length()).none { methods.getString(it) == "generateContent" }) continue
                val id = m.getString("name").removePrefix("models/")
                if (!Wire.geminiUsable(id)) continue
                val inT = m.optLong("inputTokenLimit", 0)
                val outT = m.optLong("outputTokenLimit", 0)
                val detail = if (inT > 0) "Context ${Wire.compactNumber(inT)} in / ${Wire.compactNumber(outT)} out tokens" else "Chat model"
                out.add(ModelInfo(Provider.GEMINI, id, m.str("displayName") ?: id, Wire.geminiTier(id), detail))
            }
            token = o.str("nextPageToken")?.takeIf { it.isNotBlank() }
        } while (token != null && ++pages < 5)
        return out
    }

    private fun listOpenAi(key: String): List<ModelInfo> {
        val o = getJson(base(Provider.OPENAI) + "/v1/models", Provider.OPENAI, key)
        val arr = o.optJSONArray("data") ?: JSONArray()
        val tmp = ArrayList<Pair<Long, ModelInfo>>()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val id = m.getString("id")
            if (!Wire.isOpenAiChatModel(id)) continue
            val created = m.optLong("created", 0)
            val d = if (created > 0) "Created " + fmt.format(Date(created * 1000)) else "Chat model"
            tmp.add(created to ModelInfo(Provider.OPENAI, id, id, Tier.PAID, d))
        }
        return tmp.sortedByDescending { it.first }.map { it.second }
    }

    private fun listClaude(key: String): List<ModelInfo> {
        val o = getJson(base(Provider.CLAUDE) + "/v1/models?limit=1000", Provider.CLAUDE, key)
        val arr = o.optJSONArray("data") ?: JSONArray()
        val out = ArrayList<ModelInfo>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            val id = m.getString("id")
            val created = m.str("created_at")?.take(10)
            out.add(ModelInfo(Provider.CLAUDE, id, m.str("display_name") ?: id, Tier.PAID,
                if (created != null) "Released $created" else "Chat model"))
        }
        return out
    }

    // ---------------------------------------------------------------- streaming chat

    /** Streams the reply; [onDelta] is called on a background thread for every text piece. */
    suspend fun stream(
        p: Provider, key: String, model: String, turns: List<Pair<String, String>>,
        onDelta: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val (url, body) = when (p) {
            Provider.GEMINI -> {
                val contents = JSONArray()
                turns.forEach { (r, t) ->
                    contents.put(JSONObject().put("role", if (r == Role.USER) "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", t))))
                }
                base(p) + "/v1beta/models/$model:streamGenerateContent?alt=sse" to JSONObject().put("contents", contents)
            }
            Provider.OPENAI -> {
                val msgs = JSONArray()
                turns.forEach { (r, t) -> msgs.put(JSONObject().put("role", r).put("content", t)) }
                base(p) + "/v1/chat/completions" to JSONObject().put("model", model).put("stream", true).put("messages", msgs)
            }
            Provider.CLAUDE -> {
                val msgs = JSONArray()
                turns.forEach { (r, t) -> msgs.put(JSONObject().put("role", r).put("content", t)) }
                base(p) + "/v1/messages" to JSONObject().put("model", model).put("max_tokens", 4096)
                    .put("stream", true).put("messages", msgs)
            }
        }
        val c = open(url, headersFor(p, key) + ("Accept" to "text/event-stream"), body.toString(), 120_000)
        current = c
        try {
            val r: BufferedReader = c.inputStream.bufferedReader(Charsets.UTF_8)
            r.use {
                while (true) {
                    coroutineContext.ensureActive()
                    val line = it.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (!handleEvent(p, data, onDelta)) break
                }
            }
        } finally {
            current = null
            c.disconnect()
        }
    }

    /** Returns false when the stream is finished. Throws on in-stream errors. */
    internal fun handleEvent(p: Provider, data: String, onDelta: (String) -> Unit): Boolean {
        if (p == Provider.OPENAI && data == "[DONE]") return false
        val o = try { JSONObject(data) } catch (e: Exception) { return true }
        when (p) {
            Provider.GEMINI -> {
                o.optJSONObject("promptFeedback")?.str("blockReason")?.let {
                    throw ApiException(400, "The prompt was blocked by the provider ($it).")
                }
                o.optJSONObject("error")?.let { throw ApiException(it.optInt("code", 0), it.optString("message", "Error")) }
                val cands = o.optJSONArray("candidates") ?: return true
                for (i in 0 until cands.length()) {
                    val parts = cands.getJSONObject(i).optJSONObject("content")?.optJSONArray("parts") ?: continue
                    for (j in 0 until parts.length()) {
                        val part = parts.getJSONObject(j)
                        if (part.optBoolean("thought", false)) continue
                        part.str("text")?.let(onDelta)
                    }
                }
            }
            Provider.OPENAI -> {
                o.optJSONObject("error")?.let { throw ApiException(0, it.optString("message", "Error")) }
                val ch = o.optJSONArray("choices") ?: return true
                if (ch.length() > 0) ch.getJSONObject(0).optJSONObject("delta")?.str("content")?.let { if (it.isNotEmpty()) onDelta(it) }
            }
            Provider.CLAUDE -> when (o.optString("type")) {
                "content_block_delta" -> {
                    val d = o.optJSONObject("delta")
                    if (d != null && d.optString("type") == "text_delta") d.str("text")?.let(onDelta)
                }
                "error" -> {
                    val e = o.optJSONObject("error")
                    val type = e?.optString("type") ?: ""
                    throw ApiException(if (type == "rate_limit_error") 429 else if (type == "overloaded_error") 529 else 0,
                        e?.optString("message", "Error") ?: "Error")
                }
                "message_stop" -> return false
            }
        }
        return true
    }
}
