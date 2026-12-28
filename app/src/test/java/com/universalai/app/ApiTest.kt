package com.universalai.app

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

class ApiTest {
    private lateinit var server: HttpServer
    private lateinit var api: ProviderApi
    private val seen = HashMap<String, String>()

    private fun reply(ex: HttpExchange, code: Int, body: String, extra: Map<String, String> = emptyMap()) {
        val b = body.toByteArray()
        extra.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
        ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
    }

    @Before fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            seen["path"] = path
            seen["goog"] = ex.requestHeaders.getFirst("x-goog-api-key") ?: ""
            seen["auth"] = ex.requestHeaders.getFirst("Authorization") ?: ""
            seen["xkey"] = ex.requestHeaders.getFirst("x-api-key") ?: ""
            seen["ver"] = ex.requestHeaders.getFirst("anthropic-version") ?: ""
            seen["body"] = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val key = seen["goog"] + seen["auth"] + seen["xkey"]
            when {
                key.contains("BAD") -> reply(ex, 401, """{"error":{"message":"invalid key"}}""")
                key.contains("LIMIT") -> reply(ex, 429, """{"error":{"message":"slow down"}}""", mapOf("Retry-After" to "7"))
                path == "/v1beta/models" -> reply(ex, 200, """{"models":[
                  {"name":"models/gemini-2.5-pro","displayName":"Gemini 2.5 Pro","supportedGenerationMethods":["generateContent"],"inputTokenLimit":1048576,"outputTokenLimit":65536},
                  {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","supportedGenerationMethods":["generateContent"],"inputTokenLimit":1048576,"outputTokenLimit":65536},
                  {"name":"models/gemini-3-preview","displayName":"G3","supportedGenerationMethods":["generateContent"]},
                  {"name":"models/text-embedding-004","displayName":"Emb","supportedGenerationMethods":["embedContent"]}]}""")
                path.endsWith(":streamGenerateContent") -> reply(ex, 200,
                    "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hel\"}]}}]}\n\ndata: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"lo\"},{\"text\":\"hidden\",\"thought\":true}]}}]}\n\n")
                path == "/v1/models" -> reply(ex, 200, """{"data":[{"id":"gpt-4o","created":200},{"id":"text-embedding-3-small","created":300},{"id":"o3","created":100},{"id":"gpt-4o-audio-preview","created":50},{"id":"whisper-1","created":1}]}""")
                path == "/v1/chat/completions" -> reply(ex, 200,
                    "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"Hi\"}}]}\n\ndata: {\"choices\":[{\"delta\":{\"content\":\" there\"}}]}\n\ndata: {\"choices\":[{\"delta\":{}}]}\n\ndata: [DONE]\n\n")
                path == "/v1/messages" && seen["body"]!!.contains("\"stream\"") -> reply(ex, 200,
                    "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Bon\"}}\n\n" +
                    "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"jour\"}}\n\n" +
                    "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n")
                path == "/v1/models" -> reply(ex, 404, "")
                else -> reply(ex, 404, "{}")
            }
        }
        server.start()
        val b = "http://127.0.0.1:${server.address.port}"
        api = ProviderApi(mapOf(Provider.GEMINI to b, Provider.OPENAI to b, Provider.CLAUDE to b))
    }

    @After fun down() { server.stop(0) }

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
