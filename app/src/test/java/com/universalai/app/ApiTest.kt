package com.universalai.app

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class ApiTest {
    private lateinit var server: ServerSocket
    private lateinit var api: ProviderApi
    private val seen = HashMap<String, String>()

    private class Ex(val path: String, val headers: Map<String, String>, val body: String)

    private fun handle(ex: Ex): Triple<Int, String, Map<String, String>> {
        val path = ex.path.substringBefore('?')
        seen["path"] = path
        seen["goog"] = ex.headers["x-goog-api-key"] ?: ""
        seen["auth"] = ex.headers["authorization"] ?: ""
        seen["xkey"] = ex.headers["x-api-key"] ?: ""
        seen["ver"] = ex.headers["anthropic-version"] ?: ""
        seen["body"] = ex.body
        val key = seen["goog"] + seen["auth"] + seen["xkey"]
        fun ok(b: String) = Triple(200, b, emptyMap<String, String>())
        return when {
            key.contains("BAD") -> Triple(401, """{"error":{"message":"invalid key"}}""", emptyMap())
            key.contains("LIMIT") -> Triple(429, """{"error":{"message":"slow down"}}""", mapOf("Retry-After" to "7"))
            path == "/v1beta/models" -> ok("""{"models":[
              {"name":"models/gemini-2.5-pro","displayName":"Gemini 2.5 Pro","supportedGenerationMethods":["generateContent"],"inputTokenLimit":1048576,"outputTokenLimit":65536},
              {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","supportedGenerationMethods":["generateContent"],"inputTokenLimit":1048576,"outputTokenLimit":65536},
              {"name":"models/gemini-3-preview","displayName":"G3","supportedGenerationMethods":["generateContent"]},
              {"name":"models/text-embedding-004","displayName":"Emb","supportedGenerationMethods":["embedContent"]}]}""")
            path.endsWith(":streamGenerateContent") -> ok(
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hel\"}]}}]}\n\ndata: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"lo\"},{\"text\":\"hidden\",\"thought\":true}]}}]}\n\n")
            path == "/v1/models" && !seen["auth"].isNullOrEmpty() -> ok("""{"data":[{"id":"gpt-4o","created":200},{"id":"text-embedding-3-small","created":300},{"id":"o3","created":100},{"id":"gpt-4o-audio-preview","created":50},{"id":"whisper-1","created":1}]}""")
            path == "/v1/chat/completions" -> ok(
                "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"Hi\"}}]}\n\ndata: {\"choices\":[{\"delta\":{\"content\":\" there\"}}]}\n\ndata: {\"choices\":[{\"delta\":{}}]}\n\ndata: [DONE]\n\n")
            path == "/v1/models" -> ok("""{"data":[{"id":"claude-opus-x","display_name":"Claude Opus X","created_at":"2025-05-22T00:00:00Z"}]}""")
            path == "/v1/messages" -> ok(
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Bon\"}}\n\n" +
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"jour\"}}\n\n" +
                "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n")
            else -> Triple(404, "{}", emptyMap())
        }
    }

    @Before fun up() {
        server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (e: Exception) { break }
                try {
                    val inp = sock.getInputStream().buffered()
                    fun line(): String {
                        val sb = StringBuilder()
                        while (true) { val c = inp.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }
                        return sb.toString()
                    }
                    val req = line()
                    val hdr = HashMap<String, String>()
                    while (true) { val l = line(); if (l.isEmpty()) break; hdr[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
                    val n = hdr["content-length"]?.toIntOrNull() ?: 0
                    val body = ByteArray(n).also { var o = 0; while (o < n) { val r = inp.read(it, o, n - o); if (r < 0) break; o += r } }
                    val (code, text, extra) = handle(Ex(req.split(" ")[1], hdr, String(body, Charsets.UTF_8)))
                    val b = text.toByteArray()
                    val head = StringBuilder("HTTP/1.1 $code X\r\nContent-Length: ${b.size}\r\nConnection: close\r\n")
                    extra.forEach { (k, v) -> head.append("$k: $v\r\n") }
                    head.append("\r\n")
                    sock.getOutputStream().apply { write(head.toString().toByteArray()); write(b); flush() }
                } catch (e: Exception) { } finally { runCatching { sock.close() } }
            }
        }
        val b = "http://127.0.0.1:${server.localPort}"
        api = ProviderApi(mapOf(Provider.GEMINI to b, Provider.OPENAI to b, Provider.CLAUDE to b))
    }

    @After fun down() { server.close() }

    @Test fun geminiListFiltersAndLabels() = runBlocking {
        val l = api.listModels(Provider.GEMINI, "K")
        assertEquals("K", seen["goog"])
        assertEquals(listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-3-preview"), l.map { it.id })
        assertEquals(listOf(Tier.PRO, Tier.FREE, Tier.PREVIEW), l.map { it.tier })
    }

    @Test fun geminiStream() = runBlocking {
        val sb = StringBuilder()
        api.stream(Provider.GEMINI, "K", "gemini-2.5-flash", listOf(Role.USER to "hi")) { sb.append(it) }
        assertEquals("Hello", sb.toString())
        assertTrue(seen["path"]!!.contains("gemini-2.5-flash:streamGenerateContent"))
        assertTrue(seen["body"]!!.contains("\"role\":\"user\""))
    }

    @Test fun openAiListAndStream() = runBlocking {
        val l = api.listModels(Provider.OPENAI, "sk-x")
        assertEquals("Bearer sk-x", seen["auth"])
        assertEquals(listOf("gpt-4o", "o3"), l.map { it.id })
        assertTrue(l.all { it.tier == Tier.PAID })
        val sb = StringBuilder()
        api.stream(Provider.OPENAI, "sk-x", "gpt-4o", listOf(Role.USER to "hi")) { sb.append(it) }
        assertEquals("Hi there", sb.toString())
    }

    @Test fun claudeStreamAndHeaders() = runBlocking {
        val sb = StringBuilder()
        api.stream(Provider.CLAUDE, "ak", "claude-x", listOf(Role.USER to "hi")) { sb.append(it) }
        assertEquals("Bonjour", sb.toString())
        assertEquals("ak", seen["xkey"]); assertEquals("2023-06-01", seen["ver"])
        assertTrue(seen["body"]!!.contains("max_tokens"))
    }

    @Test fun badKeyAndRateLimit() = runBlocking {
        for (p in Provider.entries) {
            val e = try { api.listModels(p, "BAD"); null } catch (e: ApiException) { e }
            assertEquals(401, e!!.code)
            val r = try { api.listModels(p, "LIMIT"); null } catch (e: ApiException) { e }
            assertEquals(429, r!!.code); assertEquals(7, r.retryAfter)
            assertTrue(r.userMessage().contains("7s"))
        }
    }

    @Test fun wireMergesAndAlternates() {
        val m = listOf(
            Msg("1", Role.ASSISTANT, "stray"), Msg("2", Role.USER, "a"), Msg("3", Role.USER, "b"),
            Msg("4", Role.ASSISTANT, "boom", error = true), Msg("5", Role.ASSISTANT, "ok"), Msg("6", Role.USER, "c"),
        )
        assertEquals(listOf(Role.USER to "a\n\nb", Role.ASSISTANT to "ok", Role.USER to "c"), Wire.build(m))
    }

    @Test fun openAiFilter() {
        assertTrue(Wire.isOpenAiChatModel("gpt-5")); assertTrue(Wire.isOpenAiChatModel("o4-mini"))
        assertFalse(Wire.isOpenAiChatModel("gpt-image-1")); assertFalse(Wire.isOpenAiChatModel("text-embedding-3-large"))
    }

    @Test fun chunkerAndLang() {
        val c = TextChunker.split("Hello world. This is **fine**! আমি ভালো আছি। ```code``` end")
        assertTrue(c.isNotEmpty()); assertFalse(c.joinToString().contains("code"))
        assertEquals("bn", Lang.detect("আমি ভালো আছি")); assertEquals("en", Lang.detect("hello"))
        assertTrue(TextChunker.split("word ".repeat(200)).all { it.length <= 280 })
    }
}
