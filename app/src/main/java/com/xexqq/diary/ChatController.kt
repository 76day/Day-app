package com.xexqq.diary

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xexqq.diary.core.AttKind
import com.xexqq.diary.core.Attachment
import com.xexqq.diary.core.ChatMessage
import com.xexqq.diary.core.Conversation
import com.xexqq.diary.core.MAX_ATTACHMENTS
import com.xexqq.diary.core.Role
import com.xexqq.diary.core.exportConversationMarkdown
import com.xexqq.diary.core.newId
import com.xexqq.diary.core.titleFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Что показать пользователю в строке состояния чата. */
enum class ChatPhase { IDLE, LOADING_MODEL, OCR, GENERATING }

/**
 * Всё состояние и действия чата. Живёт на уровне приложения, поэтому смена вкладки или поворот экрана
 * не прерывают генерацию. Каждый завершённый шаг сразу сохраняется на диск.
 */
@Stable
class ChatController(
    private val scope: CoroutineScope,
    private val store: ChatStore,
    private val prefs: ChatPrefs,
    private val api: ApiEngine,
    private val local: LocalEngine,
    private val models: LocalModels,
    private val attachments: AttachmentProcessor,
    private val dayContext: () -> String
) {
    var config by mutableStateOf(prefs.load())
        private set
    var conversations by mutableStateOf<List<ConvMeta>>(emptyList())
        private set
    var current by mutableStateOf<Conversation?>(null)
        private set
    var draft by mutableStateOf("")
    val pending = mutableStateListOf<Attachment>()
    var phase by mutableStateOf(ChatPhase.IDLE)
        private set
    /** Растущий ответ. Читается только в пузыре стриминга, чтобы остальной список не перерисовывался. */
    var streaming by mutableStateOf("")
        private set
    var notice by mutableStateOf<String?>(null)
    var attaching by mutableStateOf(false)
        private set
    var modelList by mutableStateOf(models.list())
        private set
    var importProgress by mutableFloatStateOf(-1f)
        private set
    /** Скачивание моделей из каталога. После успешной загрузки модель сразу выбирается. */
    val downloader = ModelDownloader(models, { prefs.secrets.hfToken }, scope) { name ->
        modelList = models.list()
        updateConfig { it.copy(localModel = name) }
    }

    /** После ошибки локальной модели можно одним нажатием повторить запрос через API. */
    var offerApi by mutableStateOf(false)
        private set

    val generating: Boolean get() = phase != ChatPhase.IDLE
    val apiKeySet: Boolean get() = prefs.secrets.apiKey.isNotEmpty()
    val keyEncrypted: Boolean get() = prefs.secrets.encrypted
    val localSupported: Boolean get() = local.supported()

    private var job: Job? = null
    private var importJob: Job? = null

    init {
        scope.launch {
            conversations = store.list()
            // Открываем последний диалог, чтобы чат не начинался с пустого экрана
            conversations.firstOrNull()?.let { current = store.load(it.id) }
        }
    }

    // ---------- настройки ----------

    fun updateConfig(f: (ChatConfig) -> ChatConfig) {
        config = f(config)
        prefs.save(config)
    }

    fun hfToken(): String = prefs.secrets.hfToken

    fun saveHfToken(t: String) {
        prefs.secrets.hfToken = t
    }

    fun freeBytes(): Long = models.freeBytes()

    fun partialBytes(fileName: String): Long = models.partialBytes(fileName)

    fun apiKey(): String = prefs.secrets.apiKey

    fun saveApiKey(k: String) {
        prefs.secrets.apiKey = k
    }

    // ---------- диалоги ----------

    private suspend fun refreshList() {
        conversations = store.list()
    }

    fun newChat() {
        if (generating) return
        current = null
        pending.clear()
        draft = ""
        offerApi = false
    }

    fun open(id: String) {
        if (generating) return
        scope.launch {
            current = store.load(id)
            offerApi = false
        }
    }

    fun rename(id: String, title: String) {
        val t = title.trim().ifEmpty { return }
        scope.launch {
            val c = store.load(id) ?: return@launch
            val n = c.copy(title = t.take(80))
            store.save(n)
            if (current?.id == id) current = n
            refreshList()
        }
    }

    fun delete(id: String) {
        if (generating && current?.id == id) cancel()
        scope.launch {
            store.delete(id)
            if (current?.id == id) current = null
            refreshList()
        }
    }

    fun exportText(c: Conversation): String =
        exportConversationMarkdown(c) { DateFormat.getDateTimeInstance().format(Date(it)) }

    // ---------- вложения ----------

    fun attach(uri: Uri) {
        if (pending.size >= MAX_ATTACHMENTS) {
            notice = "Можно прикрепить не больше $MAX_ATTACHMENTS файлов"
            return
        }
        scope.launch {
            attaching = true
            try {
                pending.add(attachments.fromUri(uri))
            } catch (e: CancellationException) {
                throw e
            } catch (e: AttachException) {
                notice = e.message
            } catch (e: OcrException) {
                notice = e.message
            } catch (e: Throwable) {
                notice = "Не удалось прикрепить файл: ${e.message?.take(120) ?: e.javaClass.simpleName}"
            } finally {
                attaching = false
            }
        }
    }

    fun removePending(a: Attachment) {
        pending.remove(a)
        scope.launch { store.deleteImage(a) }
    }

    // ---------- генерация ----------

    fun send() {
        val text = draft.trim()
        if (generating || (text.isEmpty() && pending.isEmpty())) return
        val msg = ChatMessage(newId(), Role.USER, text, pending.toList(), System.currentTimeMillis())
        val now = System.currentTimeMillis()
        val base = current ?: Conversation(newId(), titleFrom(text.ifEmpty { pending.firstOrNull()?.name ?: "" }), now, now, emptyList())
        current = base.copy(messages = base.messages + msg, updated = now)
        draft = ""
        pending.clear()
        run(forceApi = false)
    }

    fun cancel() {
        job?.cancel()
    }

    /** Повторить последний ответ: старый ответ удаляется, запрос уходит заново. */
    fun regenerate() {
        val c = current ?: return
        if (generating) return
        var msgs = c.messages
        while (msgs.isNotEmpty() && msgs.last().role == Role.ASSISTANT) msgs = msgs.dropLast(1)
        if (msgs.isEmpty()) return
        current = c.copy(messages = msgs)
        run(forceApi = false)
    }

    /** Явный запасной путь: пользователь сам нажал «Через API» после ошибки локальной модели. */
    fun retryWithApi() {
        val c = current ?: return
        if (generating) return
        var msgs = c.messages
        while (msgs.isNotEmpty() && msgs.last().role == Role.ASSISTANT) msgs = msgs.dropLast(1)
        if (msgs.isEmpty()) return
        current = c.copy(messages = msgs)
        run(forceApi = true)
    }

    private fun run(forceApi: Boolean) {
        val conv = current ?: return
        val cfg = config
        val useLocal = cfg.engine == EngineKind.LOCAL && !forceApi
        offerApi = false
        streaming = ""
        phase = if (useLocal) ChatPhase.LOADING_MODEL else ChatPhase.GENERATING
        job = scope.launch {
            val sb = StringBuilder()
            var failure: EngineException? = null
            try {
                // сообщение пользователя сохраняем сразу: если приложение закроют во время ответа, вопрос не пропадёт
                store.save(conv)
                refreshList()
                // Картинки без vision (локальная модель или выключено в настройках) передаём как распознанный текст
                var history = conv.messages
                val needText = useLocal || !cfg.vision
                if (needText && history.any { m -> m.attachments.any { it.kind == AttKind.IMAGE && it.text.isBlank() } }) {
                    phase = ChatPhase.OCR
                    history = history.map { m ->
                        if (m.attachments.none { it.kind == AttKind.IMAGE && it.text.isBlank() }) m
                        else m.copy(attachments = m.attachments.map { attachments.ocrImage(it) })
                    }
                    current = conv.copy(messages = history)
                }
                val system = buildString {
                    append(cfg.systemPrompt.trim())
                    if (cfg.useContext) {
                        if (isNotEmpty()) append("\n\n")
                        append("Данные из дневника пользователя (используй, если они относятся к вопросу):\n").append(dayContext())
                    }
                }.ifBlank { null }

                val engine: AiEngine = if (useLocal) local else api
                phase = if (useLocal) ChatPhase.LOADING_MODEL else ChatPhase.GENERATING
                engine.prepare(cfg)
                phase = ChatPhase.GENERATING
                var last = 0L
                engine.generate(history, system, cfg).collect { part ->
                    sb.append(part)
                    val t = SystemClock.uptimeMillis()
                    // обновляем интерфейс не чаще ~16 раз в секунду: разбор markdown на каждый токен не нужен
                    if (t - last >= 60) {
                        streaming = sb.toString()
                        last = t
                    }
                }
                streaming = sb.toString()
                if (sb.isBlank()) failure = EngineException("Модель вернула пустой ответ. Попробуй ещё раз или измени запрос")
            } catch (e: CancellationException) {
                // остановка пользователем: сохраняем то, что успело прийти
            } catch (e: EngineException) {
                failure = e
            } catch (e: OcrException) {
                failure = EngineException(e.message ?: "Ошибка распознавания текста")
            } catch (e: Throwable) {
                failure = EngineException("Ошибка: ${e.message?.take(160) ?: e.javaClass.simpleName}")
            }
            // finish() вызывается и после отмены: без NonCancellable первый же withContext в сохранении выбросил бы CancellationException
            withContext(NonCancellable) { finish(conv, sb.toString(), failure, useLocal) }
        }
    }

    private suspend fun finish(conv: Conversation, text: String, failure: EngineException?, wasLocal: Boolean) {
        val now = System.currentTimeMillis()
        val latest = current?.takeIf { it.id == conv.id } ?: conv
        val reply = when {
            failure != null && text.isBlank() -> ChatMessage(newId(), Role.ASSISTANT, failure.message ?: "Ошибка", time = now, error = true)
            text.isNotBlank() -> ChatMessage(newId(), Role.ASSISTANT, text + (if (failure != null) "\n\n_[ответ прерван: ${failure.message}]_" else ""), time = now)
            else -> null
        }
        val updated = if (reply != null) latest.copy(messages = latest.messages + reply, updated = now) else latest.copy(updated = now)
        current = updated
        streaming = ""
        phase = ChatPhase.IDLE
        offerApi = failure != null && wasLocal && failure.canUseApi
        try {
            store.save(updated)
            refreshList()
        } catch (e: Exception) {
            notice = "Не удалось сохранить диалог: ${e.message?.take(100) ?: ""}"
        }
    }

    // ---------- локальные модели ----------

    fun importModel(uri: Uri) {
        if (importJob?.isActive == true) return
        importProgress = 0f
        importJob = scope.launch {
            try {
                val name = models.import(uri) { importProgress = it }
                modelList = models.list()
                updateConfig { it.copy(localModel = name) }
                notice = "Модель «$name» импортирована"
            } catch (e: CancellationException) {
                notice = "Импорт отменён"
            } catch (e: ModelImportException) {
                notice = e.message
            } catch (e: Throwable) {
                notice = "Не удалось импортировать модель: ${e.message?.take(120) ?: e.javaClass.simpleName}"
            } finally {
                importProgress = -1f
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }

    fun deleteModel(name: String) {
        models.delete(name)
        modelList = models.list()
        if (config.localModel == name) updateConfig { it.copy(localModel = "") }
        local.release()
    }
}
