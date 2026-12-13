package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import java.net.URI

/**
 * Каталог локальных моделей для скачивания прямо из приложения. Только формат .task: его читает MediaPipe LLM Inference,
 * который подключён в приложении. Имена файлов и размеры взяты из официального списка Google AI Edge Gallery и со страниц
 * репозиториев litert-community на Hugging Face.
 */
@Immutable
class CatalogModel(
    val id: String,
    val name: String,
    val repo: String,
    val file: String,
    val sizeBytes: Long,
    /** Примерный пик памяти при работе модели. */
    val peakMemBytes: Long,
    /** true: репозиторий закрыт, нужен токен Hugging Face и принятая лицензия. */
    val gated: Boolean,
    val license: String,
    val about: String
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/main/$file"
    val page: String get() = "https://huggingface.co/$repo"
}

val MODEL_CATALOG: List<CatalogModel> = listOf(
    CatalogModel(
        "qwen25-05b", "Qwen2.5 0.5B", "litert-community/Qwen2.5-0.5B-Instruct",
        "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        547_000_000L, 1_500_000_000L, false, "Apache-2.0",
        "Самая лёгкая: пойдёт почти на любом телефоне. Отвечает коротко и просто, по-русски слабее остальных."
    ),
    CatalogModel(
        "gemma3-1b", "Gemma 3 1B", "litert-community/Gemma3-1B-IT",
        "Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task",
        554_661_246L, 2_147_483_648L, true, "Gemma (условия принимаются на Hugging Face)",
        "Маленькая, но неплохо понимает русский. Нужен токен Hugging Face и принятые условия Gemma."
    ),
    CatalogModel(
        "qwen25-15b", "Qwen2.5 1.5B", "litert-community/Qwen2.5-1.5B-Instruct",
        "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        1_625_493_432L, 2_684_354_560L, false, "Apache-2.0",
        "Заметно умнее версии 0.5B. Нужен телефон с 6 ГБ памяти и больше."
    ),
    CatalogModel(
        "gemma3n-e2b", "Gemma 3n E2B", "google/gemma-3n-E2B-it-litert-preview",
        "gemma-3n-E2B-it-int4.task",
        3_136_226_711L, 5_905_580_032L, true, "Gemma (условия принимаются на Hugging Face)",
        "Самая сильная в списке, предварительная версия. Для телефонов с 12 ГБ памяти. Нужен токен Hugging Face."
    )
)

enum class Fit(val label: String) {
    GOOD("Подходит"),
    TIGHT("Может работать медленно"),
    NO_RAM("Не хватит памяти"),
    NO_SPACE("Не хватит места")
}

private const val SPARE_BYTES = 256L * 1024 * 1024

/**
 * Подходит ли модель устройству. Память: телефону нужно заметно больше, чем пик модели, потому что в ней живёт ещё система и другие приложения.
 * Место: размер файла (за вычетом уже скачанной части) плюс запас. [alreadyBytes] — докачка.
 */
fun fitFor(m: CatalogModel, totalRamBytes: Long, freeBytes: Long, alreadyBytes: Long = 0): Fit {
    val need = (m.sizeBytes - alreadyBytes).coerceAtLeast(0) + SPARE_BYTES
    if (freeBytes < need) return Fit.NO_SPACE
    val ratio = totalRamBytes.toDouble() / m.peakMemBytes
    return when {
        ratio >= 1.6 -> Fit.GOOD
        ratio >= 1.2 -> Fit.TIGHT
        else -> Fit.NO_RAM
    }
}

/** Список под устройство: сначала подходящие (крупнее значит умнее), затем сомнительные, затем неподходящие. */
fun recommendedModels(totalRamBytes: Long, freeBytes: Long, already: (CatalogModel) -> Long = { 0L }): List<Pair<CatalogModel, Fit>> {
    val fits = MODEL_CATALOG.map { it to fitFor(it, totalRamBytes, freeBytes, already(it)) }
    return fits.sortedWith(
        compareBy<Pair<CatalogModel, Fit>> { it.second.ordinal }.thenBy { if (it.second == Fit.GOOD || it.second == Fit.TIGHT) -it.first.sizeBytes else it.first.sizeBytes }
    )
}

/** «547 МБ», «1,6 ГБ». Десятичные единицы, как на Hugging Face. */
fun formatSize(bytes: Long): String {
    if (bytes < 0) return "?"
    val mb = bytes / 1_000_000.0
    return if (mb < 1000) "${Math.round(mb)} МБ" else "%.1f ГБ".format(java.util.Locale.forLanguageTag("ru"), bytes / 1_000_000_000.0)
}

// ---------- ссылки и скачивание ----------

sealed interface UrlCheck {
    data class Ok(val fileName: String) : UrlCheck
    data class Bad(val reason: String) : UrlCheck
}

private val SAFE_NAME = Regex("[^\\p{L}\\p{N}._ -]")

/** Проверка своей ссылки: только https, имя файла .task или .bin (форматы, которые читает приложение). */
fun validateModelUrl(raw: String): UrlCheck {
    val u = raw.trim()
    if (u.isEmpty()) return UrlCheck.Bad("Вставьте ссылку на файл модели")
    val uri = try {
        URI(u)
    } catch (e: Exception) {
        return UrlCheck.Bad("Ссылка записана неверно")
    }
    if (uri.scheme != "https") return UrlCheck.Bad("Принимаются только ссылки https:// (так ваш токен и файл не уходят открытым текстом)")
    if (uri.host.isNullOrEmpty()) return UrlCheck.Bad("В ссылке нет адреса сервера")
    val last = uri.path.orEmpty().substringAfterLast('/')
    val name = SAFE_NAME.replace(last, "_").trim().take(120)
    if (name.isEmpty()) return UrlCheck.Bad("В ссылке нет имени файла")
    val lower = name.lowercase()
    if (lower.endsWith(".litertlm")) return UrlCheck.Bad("Формат .litertlm приложение пока не читает. Нужен файл .task")
    if (!(lower.endsWith(".task") || lower.endsWith(".bin"))) return UrlCheck.Bad("Нужен файл формата .task (или .bin)")
    return UrlCheck.Ok(name)
}

fun isHuggingFaceHost(host: String?): Boolean {
    val h = host?.lowercase() ?: return false
    return h == "huggingface.co" || h.endsWith(".huggingface.co")
}

/**
 * Токен Hugging Face уходит только на сам huggingface.co. Скачивание перенаправляет на CDN (другой адрес), и там токен не нужен,
 * а лишний заголовок ломает запрос. Поэтому на каждый шаг переадресации проверяем адрес заново.
 */
fun shouldSendToken(url: String, token: String): Boolean {
    if (token.isBlank()) return false
    return try {
        val uri = URI(url)
        uri.scheme == "https" && isHuggingFaceHost(uri.host)
    } catch (e: Exception) {
        false
    }
}

/** Заголовок Range для докачки; null, если докачивать нечего. */
fun rangeHeader(existing: Long): String? = if (existing > 0) "bytes=$existing-" else null

/** Полный размер файла из Content-Range вида «bytes 100-999/1000». */
fun parseContentRangeTotal(header: String?): Long? {
    val m = Regex("""bytes\s+\d+-\d+/(\d+)""").find(header ?: return null) ?: return null
    return m.groupValues[1].toLongOrNull()
}

/** Сколько байт уже есть в файле, если сервер ответил 206 (докачка работает) или 200 (началось заново). */
fun resumeFrom(existing: Long, httpCode: Int): Long = if (httpCode == 206) existing else 0L
