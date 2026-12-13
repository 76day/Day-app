package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class Role { USER, ASSISTANT }
enum class AttKind { IMAGE, PDF, TEXT, DOCX }

/**
 * Вложение. [text] — извлечённый текст (для PDF, TXT, DOCX, а у картинки результат OCR, если он был).
 * [image] — имя файла уменьшенной копии картинки во внутреннем хранилище.
 * [note] — пояснение для пользователя: «текст обрезан», «распознано OCR».
 */
@Immutable
data class Attachment(
    val id: String,
    val kind: AttKind,
    val name: String,
    val text: String = "",
    val image: String? = null,
    val note: String = ""
)

@Immutable
data class ChatMessage(
    val id: String,
    val role: Role,
    val text: String,
    val attachments: List<Attachment> = emptyList(),
    val time: Long = 0L,
    val error: Boolean = false
)

@Immutable
data class Conversation(
    val id: String,
    val title: String,
    val created: Long,
    val updated: Long,
    val messages: List<ChatMessage>
)

const val MAX_ATTACHMENTS = 6
const val MAX_ATT_TEXT = 60_000
const val PROMPT_ATT_CHARS = 24_000
const val PROMPT_HISTORY_CHARS = 48_000
const val TITLE_MAX = 60

fun newId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(12)

fun titleFrom(text: String): String {
    val t = text.trim().replace(Regex("\\s+"), " ")
    if (t.isEmpty()) return "Новый диалог"
    return if (t.length <= TITLE_MAX) t else t.take(TITLE_MAX - 1).trimEnd() + "…"
}

// ---------- JSON ----------

fun attachmentToJson(a: Attachment): JSONObject =
    JSONObject().put("id", a.id).put("kind", a.kind.name).put("name", a.name).put("text", a.text)
        .put("image", a.image ?: JSONObject.NULL).put("note", a.note)

fun conversationToJson(c: Conversation): JSONObject {
    val ms = JSONArray()
    for (m in c.messages) {
        ms.put(
            JSONObject().put("id", m.id).put("role", m.role.name).put("text", m.text).put("time", m.time)
                .put("error", m.error).put("attachments", JSONArray().also { arr -> m.attachments.forEach { arr.put(attachmentToJson(it)) } })
        )
    }
    return JSONObject().put("v", 1).put("id", c.id).put("title", c.title).put("created", c.created)
        .put("updated", c.updated).put("messages", ms)
}

/** Читает диалог; повреждённый файл даёт null, остальные диалоги это не затрагивает. */
fun conversationFromJson(text: String): Conversation? = try {
    val o = JSONObject(text)
    val ms = o.getJSONArray("messages")
    val list = ArrayList<ChatMessage>()
    for (i in 0 until ms.length()) {
        val m = ms.getJSONObject(i)
        val atts = ArrayList<Attachment>()
        m.optJSONArray("attachments")?.let { arr ->
            for (j in 0 until arr.length()) {
                val a = arr.getJSONObject(j)
                atts.add(
                    Attachment(
                        a.getString("id"), AttKind.valueOf(a.getString("kind")), a.optString("name"),
                        a.optString("text"), if (a.isNull("image")) null else a.optString("image").ifEmpty { null }, a.optString("note")
                    )
                )
            }
        }
        list.add(ChatMessage(m.getString("id"), Role.valueOf(m.getString("role")), m.optString("text"), atts, m.optLong("time"), m.optBoolean("error")))
    }
    Conversation(o.getString("id"), o.optString("title", "Диалог"), o.optLong("created"), o.optLong("updated"), list)
} catch (e: JSONException) {
    null
} catch (e: IllegalArgumentException) {
    null
}

/** Экспорт диалога в Markdown. Картинки не встраиваются, только их названия. */
fun exportConversationMarkdown(c: Conversation, dateFmt: (Long) -> String): String = buildString {
    append("# ").append(c.title).append("\n\n")
    append("_Экспорт: ").append(dateFmt(c.updated)).append("_\n\n")
    for (m in c.messages) {
        append(if (m.role == Role.USER) "## Вы" else "## Ассистент").append("\n\n")
        for (a in m.attachments) append("📎 ").append(a.name).append("\n")
        if (m.attachments.isNotEmpty()) append("\n")
        append(m.text.trim()).append("\n\n")
    }
}

// ---------- контекст дня ----------

private val DATE_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM")

/**
 * Текст для системного сообщения: расписание на сегодня с учётом отмен и замен, а также невыполненные задания.
 * Включается переключателем в чате, по умолчанию выключен: личные данные не уходят в сеть без ведома пользователя.
 */
fun buildDayContext(
    today: LocalDate, schedule: List<List<Period>>, edits: Map<String, Edit>, timing: TimingConfig
): String = buildString {
    val wd = today.dayOfWeek.value - 1
    append("Сегодня ").append(today.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")))
    append(", ").append(DAYS.getOrNull(wd)?.lowercase() ?: if (wd == 5) "суббота" else "воскресенье").append(".\n")
    if (wd in 0..4) {
        val plan = planFor(today, schedule, edits, timing)
        if (plan.slots.isEmpty()) {
            append("Уроков в расписании на сегодня нет.\n")
        } else {
            append("Расписание на сегодня:\n")
            for (s in plan.slots) {
                val e = edits[ekey(today, s.period.id)]
                val l = effective(s.period.lesson, e)
                append(s.index + 1).append(". ")
                if (s.active) append(fmt(s.start)).append('–').append(fmt(s.end)).append(' ') else append("(урок отменён) ")
                append(l.name)
                if (l.room.isNotEmpty()) append(", ").append(room(l.room))
                if (l.name != s.period.lesson.name) append(" (замена вместо «").append(s.period.lesson.name).append("»)")
                if (e != null && e.hw.isNotEmpty()) append("; задание: ").append(e.hw.trim())
                if (e != null && e.note.isNotEmpty()) append("; заметка: ").append(e.note.trim())
                append('\n')
            }
        }
    }
    val open = edits.entries.mapNotNull { (k, e) ->
        val pk = parseEkey(k) ?: return@mapNotNull null
        if (e.hw.isEmpty() || e.done || pk.date.isBefore(today)) return@mapNotNull null
        val name = pk.periodId?.let { id ->
            schedule.getOrNull(pk.date.dayOfWeek.value - 1)?.firstOrNull { it.id == id }?.let { effective(it.lesson, e).name }
        } ?: e.subject.ifEmpty { "урок" }
        Triple(pk.date, name, e.hw.trim())
    }.sortedBy { it.first }.take(15)
    if (open.isNotEmpty()) {
        append("Невыполненные задания:\n")
        for ((d, n, hw) in open) append("- ").append(d.format(DATE_SHORT)).append(' ').append(n).append(": ").append(hw).append('\n')
    }
}

// ---------- запрос к OpenAI-совместимому API ----------

/** Текст сообщения для модели: вложения-документы вставляются перед вопросом, длинные обрезаются. */
fun composeUserText(m: ChatMessage, maxPerAttachment: Int = PROMPT_ATT_CHARS): String {
    val docs = m.attachments.filter { it.text.isNotBlank() }
    if (docs.isEmpty()) return m.text
    return buildString {
        for (a in docs) {
            val label = if (a.kind == AttKind.IMAGE) "Текст с картинки" else "Вложение"
            append("[").append(label).append(": ").append(a.name).append("]\n")
            if (a.text.length > maxPerAttachment) {
                append(a.text.take(maxPerAttachment)).append("\n[…текст обрезан, показано ").append(maxPerAttachment).append(" из ").append(a.text.length).append(" символов]")
            } else {
                append(a.text)
            }
            append("\n[Конец вложения]\n\n")
        }
        append(m.text)
    }
}

/** Оставляет последние сообщения, пока они помещаются в бюджет символов. Последнее сообщение остаётся всегда. */
fun trimHistory(msgs: List<ChatMessage>, budget: Int = PROMPT_HISTORY_CHARS): List<ChatMessage> {
    var used = 0
    val keep = ArrayList<ChatMessage>()
    for (m in msgs.asReversed()) {
        val cost = m.text.length + m.attachments.sumOf { minOf(it.text.length, PROMPT_ATT_CHARS) }
        if (keep.isNotEmpty() && used + cost > budget) break
        keep.add(m)
        used += cost
    }
    return keep.asReversed()
}

/**
 * Тело запроса /v1/chat/completions. [imageUrl] превращает вложение-картинку в data URL (или null, если картинку слать нельзя).
 * [vision] = false: картинки не отправляются, остаётся только распознанный текст.
 */
fun buildChatBody(
    model: String, temperature: Double, maxTokens: Int, system: String?, history: List<ChatMessage>,
    vision: Boolean, imageUrl: (Attachment) -> String?, stream: Boolean = true
): String {
    val msgs = JSONArray()
    if (!system.isNullOrBlank()) msgs.put(JSONObject().put("role", "system").put("content", system))
    for (m in trimHistory(history)) {
        if (m.role == Role.ASSISTANT) {
            if (m.text.isNotBlank() && !m.error) msgs.put(JSONObject().put("role", "assistant").put("content", m.text))
            continue
        }
        val text = composeUserText(m)
        val images = if (vision) m.attachments.filter { it.kind == AttKind.IMAGE }.mapNotNull { imageUrl(it) } else emptyList()
        if (images.isEmpty()) {
            msgs.put(JSONObject().put("role", "user").put("content", text))
        } else {
            val parts = JSONArray()
            parts.put(JSONObject().put("type", "text").put("text", text.ifBlank { "Опиши изображение" }))
            for (u in images) parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", u)))
            msgs.put(JSONObject().put("role", "user").put("content", parts))
        }
    }
    val o = JSONObject().put("model", model).put("messages", msgs).put("stream", stream)
        .put("temperature", temperature).put("max_tokens", maxTokens)
    return o.toString()
}

sealed interface SseEvent {
    data class Delta(val text: String) : SseEvent
    data object Done : SseEvent
    data class Error(val message: String) : SseEvent
    data object Ignore : SseEvent
}

/** Одна строка потока server-sent events. Строки-комментарии, пустые и без `data:` игнорируются. */
fun parseSseLine(line: String): SseEvent {
    val l = line.trim()
    if (!l.startsWith("data:")) return SseEvent.Ignore
    val payload = l.removePrefix("data:").trim()
    if (payload.isEmpty()) return SseEvent.Ignore
    if (payload == "[DONE]") return SseEvent.Done
    return try {
        val o = JSONObject(payload)
        o.optJSONObject("error")?.let { return SseEvent.Error(it.optString("message", "Ошибка сервера")) }
        val choices = o.optJSONArray("choices")
        val first = choices?.optJSONObject(0)
        val delta = first?.optJSONObject("delta")?.let { if (it.isNull("content")) "" else it.optString("content", "") } ?: ""
        if (delta.isNotEmpty()) SseEvent.Delta(delta) else SseEvent.Ignore
    } catch (e: JSONException) {
        SseEvent.Ignore
    }
}

/** Ответ без стриминга (если сервер проигнорировал stream=true). */
fun parseCompletion(body: String): SseEvent = try {
    val o = JSONObject(body)
    o.optJSONObject("error")?.let { return SseEvent.Error(it.optString("message", "Ошибка сервера")) }
    val msg = o.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
    SseEvent.Delta(msg.optString("content", ""))
} catch (e: JSONException) {
    SseEvent.Error("Не удалось разобрать ответ сервера")
}

/** Понятное сообщение по коду HTTP. [serverMessage] — текст ошибки из тела ответа, если он есть. */
fun httpErrorText(code: Int, serverMessage: String?): String {
    val base = when (code) {
        400 -> "Сервер отклонил запрос (400). Проверь модель и параметры"
        401 -> "Неверный API-ключ (401)"
        403 -> "Доступ запрещён (403)"
        404 -> "Адрес или модель не найдены (404). Проверь базовый URL и название модели"
        413 -> "Запрос слишком большой (413). Убери вложения или сократи текст"
        429 -> "Слишком много запросов или закончился лимит (429)"
        in 500..599 -> "Ошибка на стороне сервера ($code)"
        else -> "Ошибка сервера ($code)"
    }
    return if (serverMessage.isNullOrBlank()) base else "$base: ${serverMessage.take(300)}"
}

/** Нормализует базовый URL: убирает пробелы и хвостовой слэш; возвращает полный адрес /chat/completions. */
fun chatEndpoint(baseUrl: String): String? {
    val b = baseUrl.trim().trimEnd('/')
    if (!(b.startsWith("https://") || b.startsWith("http://"))) return null
    if (b.length < 9) return null
    return if (b.endsWith("/chat/completions")) b else "$b/chat/completions"
}

// ---------- локальная модель ----------

/**
 * Промпт в формате Gemma (`<start_of_turn>`). У Gemma нет роли system, поэтому системный текст кладётся в начало первого
 * сообщения пользователя. [budgetChars] ограничивает размер: старые сообщения отбрасываются, последнее остаётся всегда.
 */
fun buildGemmaPrompt(system: String?, history: List<ChatMessage>, budgetChars: Int): String {
    val turns = ArrayList<Pair<String, String>>()
    for (m in history) {
        if (m.role == Role.ASSISTANT) {
            if (m.text.isNotBlank() && !m.error) turns.add("model" to m.text)
        } else {
            turns.add("user" to composeUserText(m, minOf(PROMPT_ATT_CHARS, budgetChars / 2)))
        }
    }
    var used = 0
    val kept = ArrayList<Pair<String, String>>()
    for (t in turns.asReversed()) {
        if (kept.isNotEmpty() && used + t.second.length > budgetChars) break
        kept.add(t)
        used += t.second.length
    }
    kept.reverse()
    // модель должна начинать с реплики пользователя
    while (kept.size > 1 && kept.first().first != "user") kept.removeAt(0)
    return buildString {
        kept.forEachIndexed { i, (role, text) ->
            append("<start_of_turn>").append(role).append('\n')
            if (i == 0 && role == "user" && !system.isNullOrBlank()) append(system.trim()).append("\n\n")
            append(text.trim()).append("<end_of_turn>\n")
        }
        append("<start_of_turn>model\n")
    }
}

// ---------- DOCX ----------

/**
 * Текст из word/document.xml: абзацы разделяются переносом строки, табы и разрывы сохраняются.
 * Разбор без XML-библиотеки: нам нужен только текст, а форматирование не важно.
 */
fun docxXmlToText(xml: String): String {
    val withBreaks = xml
        .replace(Regex("</w:p>"), "\n")
        .replace(Regex("<w:tab\\s*/>"), "\t")
        .replace(Regex("<w:(br|cr)\\b[^>]*/>"), "\n")
    val text = withBreaks.replace(Regex("<[^>]+>"), "")
    return text
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: "" }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toIntOrNull(16)?.let { c -> String(Character.toChars(c)) } ?: "" }
        .replace("&amp;", "&")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

/** Есть ли в PDF настоящий текст: если нет, это скан и нужен OCR. Порог в символах на страницу. */
fun looksLikeScan(text: String, pages: Int): Boolean {
    val chars = text.count { !it.isWhitespace() }
    return chars < 30 * maxOf(1, minOf(pages, 10))
}

/** Обрезка вложения по лимиту хранения с пометкой для пользователя. Возвращает (текст, примечание). */
fun limitAttachmentText(text: String, max: Int = MAX_ATT_TEXT): Pair<String, String> =
    if (text.length <= max) text to "" else text.take(max) to "текст обрезан: сохранено $max из ${text.length} символов"
