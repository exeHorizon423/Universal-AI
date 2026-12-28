package com.universalai.app

import org.json.JSONArray
import org.json.JSONObject

enum class Tier(val label: String) { FREE("FREE"), PRO("PRO"), PAID("PAID"), PREVIEW("PREVIEW") }

class DocLink(val title: String, val url: String)

enum class Provider(
    val key: String,
    val title: String,
    val logo: Int,
    val keyUrl: String,
    val docs: List<DocLink>,
) {
    GEMINI(
        "gemini", "Gemini", R.drawable.logo_gemini, "https://aistudio.google.com/apikey",
        listOf(
            DocLink("Gemini models", "https://ai.google.dev/gemini-api/docs/models"),
            DocLink("Gemini pricing", "https://ai.google.dev/gemini-api/docs/pricing"),
        ),
    ),
    OPENAI(
        "openai", "ChatGPT (OpenAI)", R.drawable.logo_chatgpt, "https://platform.openai.com/api-keys",
        listOf(
            DocLink("OpenAI API docs", "https://developers.openai.com/api/docs"),
            DocLink("OpenAI pricing", "https://developers.openai.com/api/docs/pricing"),
        ),
    ),
    CLAUDE(
        "claude", "Claude (Anthropic)", R.drawable.logo_claude, "https://platform.claude.com/settings/keys",
        listOf(
            DocLink("Claude models overview", "https://platform.claude.com/docs/en/models/overview"),
            DocLink("Claude pricing", "https://platform.claude.com/docs/en/about-claude/pricing"),
        ),
    );

    companion object {
        fun fromKey(k: String?): Provider? = entries.firstOrNull { it.key == k }
    }
}

data class ModelInfo(
    val provider: Provider,
    val id: String,
    val name: String,
    val tier: Tier,
    val detail: String,
) {
    fun toJson() = JSONObject().put("p", provider.key).put("id", id).put("n", name)
        .put("t", tier.name).put("d", detail)

    companion object {
        fun fromJson(o: JSONObject): ModelInfo? {
            val p = Provider.fromKey(o.optString("p")) ?: return null
            val t = runCatching { Tier.valueOf(o.optString("t")) }.getOrDefault(Tier.PAID)
            return ModelInfo(p, o.getString("id"), o.optString("n", o.getString("id")), t, o.optString("d"))
        }

        fun listToJson(l: List<ModelInfo>): String = JSONArray().also { a -> l.forEach { a.put(it.toJson()) } }.toString()
        fun listFromJson(s: String): List<ModelInfo> {
            val a = JSONArray(s)
            return (0 until a.length()).mapNotNull { fromJson(a.getJSONObject(it)) }
        }
    }
}

object Role { const val USER = "user"; const val ASSISTANT = "assistant" }

data class Msg(
    val id: String,
    val role: String,
    val text: String,
    val error: Boolean = false,
    val ts: Long = System.currentTimeMillis(),
)

/** Pure helpers shared by the API client and the tests. */
object Wire {
    /**
     * Turns the visible chat into a provider-ready turn list: no errors/blank turns, starts with a
     * user turn and strictly alternates (consecutive same-role turns are merged).
     */
    fun build(msgs: List<Msg>, maxTurns: Int = 40): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (m in msgs) {
            if (m.error || m.text.isBlank()) continue
            val last = out.lastOrNull()
            if (last != null && last.first == m.role) out[out.lastIndex] = m.role to (last.second + "\n\n" + m.text)
            else out.add(m.role to m.text)
        }
        while (out.isNotEmpty() && out.first().first != Role.USER) out.removeAt(0)
        while (out.size > maxTurns) out.removeAt(0)
        while (out.isNotEmpty() && out.first().first != Role.USER) out.removeAt(0)
        return out
    }

    fun geminiTier(id: String): Tier {
        val l = id.lowercase()
        return when {
            "preview" in l || "exp" in l -> Tier.PREVIEW
            "pro" in l -> Tier.PRO
            "flash" in l || "lite" in l || "gemma" in l -> Tier.FREE
            else -> Tier.PAID
        }
    }

    private val openAiBad = listOf(
        "audio", "realtime", "transcribe", "tts", "image", "embedding", "moderation", "whisper",
        "dall-e", "search", "instruct", "codex", "deep-research", "computer-use", "davinci", "babbage",
    )

    fun isOpenAiChatModel(id: String): Boolean {
        val l = id.lowercase()
        val okPrefix = l.startsWith("gpt-") || l.startsWith("chatgpt-") ||
            Regex("^o[0-9]").containsMatchIn(l)
        return okPrefix && openAiBad.none { it in l } && !l.endsWith("-pro") && !Regex("-pro-").containsMatchIn(l)
    }

    fun geminiUsable(id: String): Boolean {
        val l = id.lowercase()
        return listOf("image", "tts", "audio", "embedding", "imagen", "veo", "live", "aqa").none { it in l }
    }

    fun compactNumber(n: Long): String = when {
        n >= 1_000_000 -> "${n / 1_000_000}M"
        n >= 1_000 -> "${n / 1_000}k"
        else -> n.toString()
    }
}
