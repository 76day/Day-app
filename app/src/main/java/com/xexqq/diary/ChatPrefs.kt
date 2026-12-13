package com.xexqq.diary

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

enum class EngineKind { API, LOCAL }

const val OPENROUTER_URL = "https://openrouter.ai/api/v1"
const val OPENROUTER_MODEL = "openrouter/free"
const val OPENROUTER_KEYS_PAGE = "https://openrouter.ai/keys"

/** Значения, которые подставлялись по умолчанию в версии с OpenAI. Если пользователь их не менял и ключа нет, переходим на OpenRouter. */
private const val OLD_URL = "https://api.openai.com/v1"
private const val OLD_MODEL = "gpt-4o-mini"

const val DEFAULT_SYSTEM_PROMPT =
    "Ты помощник школьника. Отвечай по-русски, кратко и по делу. Объясняй шаги решения, не пиши домашнее задание вместо ученика без объяснений."

@Immutable
data class ChatConfig(
    val engine: EngineKind = EngineKind.API,
    val baseUrl: String = OPENROUTER_URL,
    val model: String = OPENROUTER_MODEL,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 1024,
    val vision: Boolean = true,
    val useContext: Boolean = false,
    val localModel: String = "",
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT
)

/**
 * Ключ API лежит только здесь: в EncryptedSharedPreferences (AES-256, ключ в Android Keystore).
 * Если Keystore недоступен, ключ хранится в приватных SharedPreferences приложения; [encrypted] сообщает об этом интерфейсу.
 * Файлы с ключом исключены из автобэкапа (см. res/xml/backup_rules.xml), а в экспорт расписания ключ не входит.
 */
class SecretStore(ctx: Context) {
    val encrypted: Boolean
    private val prefs: SharedPreferences

    init {
        val app = ctx.applicationContext
        var enc = false
        val p = try {
            val master = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            enc = true
            EncryptedSharedPreferences.create(
                app, "chat_secret", master,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Throwable) {
            app.getSharedPreferences("chat_secret_plain", Context.MODE_PRIVATE)
        }
        prefs = p
        encrypted = enc
    }

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(v) { prefs.edit().putString("api_key", v.trim()).apply() }

    /** Токен Hugging Face для скачивания закрытых моделей (Gemma). Хранится там же, где ключ API. */
    var hfToken: String
        get() = prefs.getString("hf_token", "") ?: ""
        set(v) { prefs.edit().putString("hf_token", v.trim()).apply() }
}

class ChatPrefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("chat", Context.MODE_PRIVATE)
    val secrets = SecretStore(ctx)

    fun load(): ChatConfig {
        val d = ChatConfig()
        val storedUrl = p.getString("base_url", null)
        val storedModel = p.getString("model", null)
        val untouchedOld = storedUrl == OLD_URL && storedModel == OLD_MODEL && secrets.apiKey.isEmpty()
        return ChatConfig(
            engine = runCatching { EngineKind.valueOf(p.getString("engine", d.engine.name) ?: d.engine.name) }.getOrDefault(d.engine),
            baseUrl = if (untouchedOld) d.baseUrl else storedUrl ?: d.baseUrl,
            model = if (untouchedOld) d.model else storedModel ?: d.model,
            temperature = p.getFloat("temp", d.temperature).coerceIn(0f, 2f),
            maxTokens = p.getInt("max_tokens", d.maxTokens).coerceIn(64, 8192),
            vision = p.getBoolean("vision", d.vision),
            useContext = p.getBoolean("use_context", d.useContext),
            localModel = p.getString("local_model", "") ?: "",
            systemPrompt = p.getString("system", d.systemPrompt) ?: d.systemPrompt
        )
    }

    fun save(c: ChatConfig) {
        p.edit()
            .putString("engine", c.engine.name)
            .putString("base_url", c.baseUrl.trim())
            .putString("model", c.model.trim())
            .putFloat("temp", c.temperature.coerceIn(0f, 2f))
            .putInt("max_tokens", c.maxTokens.coerceIn(64, 8192))
            .putBoolean("vision", c.vision)
            .putBoolean("use_context", c.useContext)
            .putString("local_model", c.localModel)
            .putString("system", c.systemPrompt)
            .apply()
    }
}
