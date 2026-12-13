package com.xexqq.diary

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import com.xexqq.diary.core.ChatMessage
import com.xexqq.diary.core.SseEvent
import com.xexqq.diary.core.buildChatBody
import com.xexqq.diary.core.buildGemmaPrompt
import com.xexqq.diary.core.chatEndpoint
import com.xexqq.diary.core.httpErrorText
import com.xexqq.diary.core.parseCompletion
import com.xexqq.diary.core.parseSseLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Ошибка движка с готовым текстом для пользователя. */
class EngineException(message: String, val canUseApi: Boolean = false) : Exception(message)

/** Общий интерфейс: и API, и локальная модель выдают ответ кусками текста. Конец потока = конец ответа. */
interface AiEngine {
    /** Подготовка (для локальной модели это загрузка весов в память). Может занять десятки секунд. */
    suspend fun prepare(cfg: ChatConfig) {}

    fun generate(history: List<ChatMessage>, system: String?, cfg: ChatConfig): Flow<String>
}

/**
 * OpenAI-совместимый /v1/chat/completions со стримингом (SSE). Без внешних библиотек: HttpURLConnection.
 * Сеть используется только внутри generate(), то есть только после нажатия «Отправить».
 */
class ApiEngine(private val prefs: ChatPrefs, private val store: ChatStore) : AiEngine {

    override fun generate(history: List<ChatMessage>, system: String?, cfg: ChatConfig): Flow<String> = channelFlow {
        val endpoint = chatEndpoint(cfg.baseUrl)
            ?: throw EngineException("Неверный адрес API. Он должен начинаться с https:// (или http:// для своего сервера)")
        if (cfg.model.isBlank()) throw EngineException("Не указана модель")
        val key = prefs.secrets.apiKey
        val body = withContext(Dispatchers.IO) {
            buildChatBody(cfg.model.trim(), cfg.temperature.toDouble(), cfg.maxTokens, system, history, cfg.vision, { store.imageDataUrl(it) })
        }.toByteArray(Charsets.UTF_8)

        val conn = withContext(Dispatchers.IO) { open(endpoint, key, body) }
        // При отмене закрываем соединение: иначе блокирующее чтение держало бы запрос, пока сервер не ответит
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                conn.disconnect()
            }
        }
        try {
            withContext(Dispatchers.IO) { read(conn) { send(it) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: EngineException) {
            throw e
        } catch (e: Exception) {
            if (isActive) throw EngineException(networkText(e))
        } finally {
            watcher.cancel()
            conn.disconnect()
        }
    }

    private fun open(endpoint: String, key: String, body: ByteArray): HttpURLConnection {
        try {
            val c = URL(endpoint).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 20_000
            c.readTimeout = 120_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Accept", "text/event-stream")
            if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            if (code >= 400) {
                val text = try {
                    (c.errorStream ?: c.inputStream).bufferedReader(Charsets.UTF_8).use { it.readText() }
                } catch (e: IOException) {
                    ""
                }
                val msg = try {
                    JSONObject(text).optJSONObject("error")?.optString("message")
                } catch (e: Exception) {
                    null
                }
                c.disconnect()
                throw EngineException(httpErrorText(code, msg))
            }
            return c
        } catch (e: EngineException) {
            throw e
        } catch (e: Exception) {
            throw EngineException(networkText(e))
        }
    }

    private suspend fun read(c: HttpURLConnection, emit: suspend (String) -> Unit) {
        val ctype = c.contentType.orEmpty()
        BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { r ->
            if (!ctype.contains("event-stream", ignoreCase = true)) {
                // сервер вернул обычный JSON вместо потока
                when (val ev = parseCompletion(r.readText())) {
                    is SseEvent.Delta -> emit(ev.text)
                    is SseEvent.Error -> throw EngineException(ev.message)
                    else -> {}
                }
                return
            }
            while (true) {
                val line = r.readLine() ?: break
                when (val ev = parseSseLine(line)) {
                    is SseEvent.Delta -> emit(ev.text)
                    is SseEvent.Error -> throw EngineException(ev.message)
                    SseEvent.Done -> return
                    SseEvent.Ignore -> {}
                }
            }
        }
    }

    private fun networkText(e: Exception): String = when (e) {
        is UnknownHostException -> "Нет соединения с сервером. Проверь интернет и адрес API"
        is SocketTimeoutException -> "Сервер долго не отвечает. Попробуй ещё раз"
        is SSLException -> "Не удалось установить защищённое соединение"
        is java.net.ConnectException -> "Не удалось подключиться к серверу. Проверь адрес и порт"
        else -> "Сетевая ошибка: ${e.message ?: e.javaClass.simpleName}"
    }
}

/**
 * Локальная модель на устройстве: MediaPipe LLM Inference (Gemma и другие .task-модели).
 * Библиотека подключена обычной зависимостью, но все обращения к ней идут через try/catch Throwable: если нативная часть
 * не загрузилась (другая архитектура процессора, нехватка памяти), приложение не падает, а предлагает отправить запрос через API.
 */
class LocalEngine(private val ctx: Context, private val models: LocalModels) : AiEngine {
    private var llm: Any? = null
    private var loadedPath: String? = null
    private var loadedTokens = 0

    fun supported(): Boolean = Build.SUPPORTED_ABIS.contains("arm64-v8a")

    private fun contextTokens(cfg: ChatConfig) = (cfg.maxTokens + 1536).coerceIn(1024, 4096)

    override suspend fun prepare(cfg: ChatConfig) {
        if (!supported()) throw EngineException("Локальная модель работает только на 64-битных устройствах ARM (arm64-v8a)", canUseApi = true)
        val path = models.pathOf(cfg.localModel)
            ?: throw EngineException(
                if (cfg.localModel.isEmpty()) "Локальная модель не выбрана. Импортируйте файл модели в настройках чата"
                else "Файл модели «${cfg.localModel}» не найден. Импортируйте его заново",
                canUseApi = true
            )
        val tokens = contextTokens(cfg)
        if (llm != null && loadedPath == path && loadedTokens == tokens) return
        withContext(Dispatchers.Default) {
            closeModel()
            try {
                val opts = com.google.mediapipe.tasks.genai.llminference.LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(path).setMaxTokens(tokens).build()
                llm = com.google.mediapipe.tasks.genai.llminference.LlmInference.createFromOptions(ctx, opts)
                loadedPath = path
                loadedTokens = tokens
            } catch (e: OutOfMemoryError) {
                throw EngineException("Не хватает памяти для этой модели. Выбери модель поменьше", canUseApi = true)
            } catch (e: UnsatisfiedLinkError) {
                throw EngineException("Не удалось загрузить нативную часть модели на этом устройстве", canUseApi = true)
            } catch (e: Throwable) {
                throw EngineException(
                    "Не удалось загрузить модель: файл не подходит или повреждён (${e.message?.take(120) ?: e.javaClass.simpleName})",
                    canUseApi = true
                )
            }
        }
    }

    private fun closeModel() {
        try {
            (llm as? com.google.mediapipe.tasks.genai.llminference.LlmInference)?.close()
        } catch (e: Throwable) {
        }
        llm = null
        loadedPath = null
    }

    fun release() = closeModel()

    override fun generate(history: List<ChatMessage>, system: String?, cfg: ChatConfig): Flow<String> = callbackFlow {
        val engine = llm as? com.google.mediapipe.tasks.genai.llminference.LlmInference
            ?: throw EngineException("Модель не загружена", canUseApi = true)
        val tokens = contextTokens(cfg)
        // грубая оценка: около 3 символов на токен; оставляем место под ответ
        val budget = ((tokens - cfg.maxTokens).coerceAtLeast(512)) * 3
        val prompt = buildGemmaPrompt(system, history, budget)
        var session: com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession? = null
        try {
            val so = com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(cfg.temperature.coerceAtLeast(0.01f)).setTopK(40).build()
            val s = com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession.createFromOptions(engine, so)
            session = s
            s.addQueryChunk(prompt)
            s.generateResponseAsync { partial, done ->
                if (partial.isNotEmpty()) trySendBlocking(partial)
                if (done) close()
            }
        } catch (e: Throwable) {
            close(EngineException("Ошибка локальной модели: ${e.message?.take(160) ?: e.javaClass.simpleName}", canUseApi = true))
        }
        awaitClose {
            try {
                session?.cancelGenerateResponseAsync()
            } catch (e: Throwable) {
            }
            try {
                session?.close()
            } catch (e: Throwable) {
            }
        }
    }
}
