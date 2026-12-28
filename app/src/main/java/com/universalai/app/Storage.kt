package com.universalai.app

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** API keys are encrypted with an AES-256-GCM key that lives in the Android Keystore. */
class KeyVault(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("uai_vault", Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return kg.generateKey()
    }

    fun put(p: Provider, key: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = c.doFinal(key.trim().toByteArray(Charsets.UTF_8))
        sp.edit().putString("k_" + p.key, Base64.encodeToString(c.iv + ct, Base64.NO_WRAP))
            .putBoolean("v_" + p.key, false).apply()
    }

    fun get(p: Provider): String? {
        val s = sp.getString("k_" + p.key, null) ?: return null
        return runCatching {
            val raw = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, 12))
            String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    fun has(p: Provider) = sp.contains("k_" + p.key)
    fun remove(p: Provider) { sp.edit().remove("k_" + p.key).remove("v_" + p.key).apply() }
    fun isVerified(p: Provider) = sp.getBoolean("v_" + p.key, false)
    fun setVerified(p: Provider, v: Boolean) { sp.edit().putBoolean("v_" + p.key, v).apply() }
    fun masked(p: Provider): String {
        val k = get(p) ?: return ""
        return if (k.length <= 8) "••••" else "••••••" + k.takeLast(4)
    }

    private companion object { const val ALIAS = "uai_api_key_v1" }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("uai_prefs", Context.MODE_PRIVATE)
    var theme: String get() = sp.getString("theme", "system")!!; set(v) { sp.edit().putString("theme", v).apply() }
    var sttLang: String get() = sp.getString("stt", "bn")!!; set(v) { sp.edit().putString("stt", v).apply() }
    var ttsLang: String get() = sp.getString("tts", "auto")!!; set(v) { sp.edit().putString("tts", v).apply() }
    var speed: Float get() = sp.getFloat("speed", 1f); set(v) { sp.edit().putFloat("speed", v).apply() }
    var lastProvider: String? get() = sp.getString("lp", null); set(v) { sp.edit().putString("lp", v).apply() }
    var lastModel: String? get() = sp.getString("lm", null); set(v) { sp.edit().putString("lm", v).apply() }
    fun clear() { sp.edit().clear().apply() }
}

data class ChatMeta(
    val id: String, val title: String, val provider: String, val modelId: String, val modelName: String,
    val updated: Long, val count: Int, val blob: String,
)

data class Chat(
    val id: String, val title: String, val provider: String, val modelId: String, val modelName: String,
    val tier: String, val created: Long, val updated: Long, val messages: List<Msg>,
)

/** One JSON file per chat plus a small index; everything stays on the device. */
class ChatStore(ctx: Context) {
    private val dir = File(ctx.filesDir, "chats").apply { mkdirs() }
    private val index = File(dir, "index.json")
    private val lock = Any()

    fun list(): List<ChatMeta> = synchronized(lock) {
        if (!index.exists()) return emptyList()
        runCatching {
            val a = JSONArray(index.readText())
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                ChatMeta(o.getString("id"), o.optString("title"), o.optString("p"), o.optString("m"),
                    o.optString("mn"), o.optLong("u"), o.optInt("c"), o.optString("b"))
            }.sortedByDescending { it.updated }
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(l: List<ChatMeta>) {
        val a = JSONArray()
        l.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title).put("p", it.provider).put("m", it.modelId)
                .put("mn", it.modelName).put("u", it.updated).put("c", it.count).put("b", it.blob))
        }
        index.writeText(a.toString())
    }

    fun save(c: Chat) = synchronized(lock) {
        val ms = JSONArray()
        c.messages.forEach {
            ms.put(JSONObject().put("id", it.id).put("r", it.role).put("t", it.text).put("e", it.error).put("ts", it.ts))
        }
        val o = JSONObject().put("id", c.id).put("title", c.title).put("p", c.provider).put("m", c.modelId)
            .put("mn", c.modelName).put("tier", c.tier).put("cr", c.created).put("u", c.updated).put("msgs", ms)
        File(dir, c.id + ".json").writeText(o.toString())
        val blob = c.messages.joinToString(" ") { it.text }.take(3000).lowercase()
        val meta = ChatMeta(c.id, c.title, c.provider, c.modelId, c.modelName, c.updated, c.messages.size, blob)
        writeIndex(listOf(meta) + list().filter { it.id != c.id })
    }

    fun load(id: String): Chat? = synchronized(lock) {
        val f = File(dir, "$id.json")
        if (!f.exists()) return null
        runCatching {
            val o = JSONObject(f.readText())
            val a = o.getJSONArray("msgs")
            val ms = (0 until a.length()).map {
                val m = a.getJSONObject(it)
                Msg(m.getString("id"), m.getString("r"), m.getString("t"), m.optBoolean("e"), m.optLong("ts"))
            }
            Chat(o.getString("id"), o.optString("title"), o.optString("p"), o.optString("m"), o.optString("mn"),
                o.optString("tier", "PAID"), o.optLong("cr"), o.optLong("u"), ms)
        }.getOrNull()
    }

    fun rename(id: String, title: String) = synchronized(lock) {
        load(id)?.let { save(it.copy(title = title, updated = it.updated)) }
        // keep original ordering timestamp
        Unit
    }

    fun delete(id: String) = synchronized(lock) {
        File(dir, "$id.json").delete()
        writeIndex(list().filter { it.id != id })
    }

    fun deleteAll() = synchronized(lock) { dir.listFiles()?.forEach { it.delete() } }

    fun sizeBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L
}

class ModelCache(ctx: Context) {
    private val dir = File(ctx.filesDir, "models").apply { mkdirs() }
    fun read(p: Provider): List<ModelInfo>? = runCatching {
        File(dir, p.key + ".json").takeIf { it.exists() }?.readText()?.let { ModelInfo.listFromJson(it) }
    }.getOrNull()
    fun write(p: Provider, l: List<ModelInfo>) { runCatching { File(dir, p.key + ".json").writeText(ModelInfo.listToJson(l)) } }
    fun clear(p: Provider) { File(dir, p.key + ".json").delete() }
}
