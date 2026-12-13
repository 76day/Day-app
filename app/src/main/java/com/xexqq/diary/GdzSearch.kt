package com.xexqq.diary

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xexqq.diary.core.BookLink
import com.xexqq.diary.core.GDZ_SOURCES
import com.xexqq.diary.core.GdzContent
import com.xexqq.diary.core.GdzKind
import com.xexqq.diary.core.GdzQuery
import com.xexqq.diary.core.GdzSource
import com.xexqq.diary.core.SearchHit
import com.xexqq.diary.core.extractGdzContent
import com.xexqq.diary.core.findTaskLink
import com.xexqq.diary.core.gdzRuListUrl
import com.xexqq.diary.core.parseBing
import com.xexqq.diary.core.parseBookLinks
import com.xexqq.diary.core.parseDuckDuckGo
import com.xexqq.diary.core.parseGdzQuery
import com.xexqq.diary.core.scoreCandidate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** Простой HTTP для страниц и картинок: только чтение, с ограничением размера. Сеть используется только по нажатию «Найти». */
object Http {
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private fun open(url: String, referer: String?, timeoutMs: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9")
        if (referer != null) c.setRequestProperty("Referer", referer)
        val code = c.responseCode
        if (code !in 200..299) {
            c.disconnect()
            throw HttpStatusException(code)
        }
        return c
    }

    fun bytes(url: String, referer: String? = null, timeoutMs: Int = 12_000, maxBytes: Int = 6_000_000): ByteArray {
        val c = open(url, referer, timeoutMs)
        try {
            c.inputStream.use { ins ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("Слишком большой ответ")
                }
                return out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }

    /** Текст страницы. Кодировка берётся из заголовка или из meta (некоторые старые сайты в windows-1251). */
    fun get(url: String, referer: String? = null, timeoutMs: Int = 12_000): String {
        val c = open(url, referer, timeoutMs)
        val data = try {
            c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
        val header = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(c.contentType.orEmpty())?.groupValues?.get(1)
        val head = String(data, 0, minOf(data.size, 2048), Charsets.ISO_8859_1)
        val meta = Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
        val cs = try {
            java.nio.charset.Charset.forName(header ?: meta ?: "UTF-8")
        } catch (e: Exception) {
            Charsets.UTF_8
        }
        return String(data, cs)
    }
}

/** Кэш картинок решений в памяти: чтобы при прокрутке они не загружались заново. */
object ImageCache : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount

    /** Скачивает и уменьшает до ширины не больше [maxWidth]. */
    fun load(url: String, referer: String?, maxWidth: Int = 1600): Bitmap? {
        get(url)?.let { return it }
        val data = Http.bytes(url, referer)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        put(url, bmp)
        return bmp
    }
}

enum class SrcStatus(val label: String) {
    WAITING("Ждёт"), SEARCHING("Ищу…"), FOUND("Найдено"), NOT_FOUND("Не нашлось"), FAILED("Ошибка"), CHOOSE("Выберите учебник")
}

@Immutable
data class SourceResult(
    val source: GdzSource,
    val status: SrcStatus,
    val message: String = "",
    val url: String? = null,
    val content: GdzContent? = null,
    val score: Int = 0,
    val books: List<BookLink> = emptyList()
)

/**
 * Поиск решения сразу по восьми сайтам. gdz.ru: идём по каталогу (класс, предмет, учебник, задание), если учебников несколько,
 * спрашиваем какой. Остальные: поиск по сайту через DuckDuckGo (запасной Bing), выбор самой подходящей страницы по классу, предмету и номеру.
 * Для каждого сайта показываем честный статус: найдено, не нашлось или почему не открылось.
 */
@Stable
class GdzController(private val scope: CoroutineScope) {
    var results by mutableStateOf<List<SourceResult>>(emptyList())
        private set
    var running by mutableStateOf(false)
        private set
    var hint by mutableStateOf<String?>(null)
        private set
    private var query: GdzQuery? = null
    private var job: Job? = null
    private val searchLock = Mutex()

    fun search(text: String) {
        val q = parseGdzQuery(text)
        if (!q.complete) {
            hint = "Не хватает: ${q.missing().joinToString(", ")}. Пример: «русский язык 11 класс 280 упражнение»"
            return
        }
        hint = null
        query = q
        job?.cancel()
        results = GDZ_SOURCES.map { SourceResult(it, SrcStatus.WAITING) }
        running = true
        job = scope.launch {
            try {
                supervisorScope {
                    val sem = Semaphore(4)
                    GDZ_SOURCES.map { src -> async { sem.withPermit { runSource(q, src) } } }.awaitAll()
                }
            } finally {
                running = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        running = false
        results = results.map { if (it.status == SrcStatus.SEARCHING || it.status == SrcStatus.WAITING) it.copy(status = SrcStatus.NOT_FOUND, message = "Остановлено") else it }
    }

    /** Пользователь выбрал учебник на gdz.ru. */
    fun chooseBook(src: GdzSource, book: BookLink) {
        val q = query ?: return
        scope.launch {
            update(src) { it.copy(status = SrcStatus.SEARCHING, message = "Открываю учебник…", books = emptyList()) }
            try {
                withTimeout(30_000) { openBook(q, src, book) }
            } catch (e: TimeoutCancellationException) {
                update(src) { it.copy(status = SrcStatus.FAILED, message = "Сайт долго не отвечает") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update(src) { it.copy(status = SrcStatus.FAILED, message = describe(e)) }
            }
        }
    }

    // Все обновления делаются после возврата с IO-потока, то есть на основном потоке: гонок при записи нет.
    private fun update(src: GdzSource, f: (SourceResult) -> SourceResult) {
        results = results.map { if (it.source.id == src.id) f(it) else it }
    }

    private suspend fun <T> io(f: () -> T): T = withContext(Dispatchers.IO) { f() }

    private suspend fun runSource(q: GdzQuery, src: GdzSource) {
        update(src) { it.copy(status = SrcStatus.SEARCHING, message = "Ищу…") }
        try {
            withTimeout(45_000) { if (src.host == "gdz.ru") gdzRu(q, src) else viaSearch(q, src) }
        } catch (e: TimeoutCancellationException) {
            update(src) { it.copy(status = SrcStatus.FAILED, message = "Сайт долго не отвечает") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            update(src) { it.copy(status = SrcStatus.FAILED, message = describe(e)) }
        }
    }

    private suspend fun gdzRu(q: GdzQuery, src: GdzSource) {
        val grade = q.grade!!
        val subject = q.subject!!
        val listUrl = gdzRuListUrl(grade, subject)
        val books = parseBookLinks(io { Http.get(listUrl) }, grade, subject)
        when {
            books.isEmpty() -> viaSearch(q, src)
            books.size == 1 -> openBook(q, src, books[0])
            else -> update(src) { it.copy(status = SrcStatus.CHOOSE, message = "Нашлось учебников: ${books.size}. Выберите свой", url = listUrl, books = books) }
        }
    }

    private suspend fun openBook(q: GdzQuery, src: GdzSource, book: BookLink) {
        val number = q.number!!
        val html = io { Http.get(book.url, referer = src.url) }
        val taskUrl = findTaskLink(html, book.url, number)
        if (taskUrl == null) {
            update(src) { it.copy(status = SrcStatus.NOT_FOUND, message = "В учебнике «${book.title}» не нашлось задания $number. Откройте учебник на сайте", url = book.url) }
            return
        }
        val page = io { Http.get(taskUrl, referer = book.url) }
        val content = extractGdzContent(page, taskUrl)
        if (content.kind == GdzKind.NONE) {
            update(src) { it.copy(status = SrcStatus.NOT_FOUND, message = "Страница задания открылась, но решение на ней не распознано", url = taskUrl) }
        } else {
            update(src) { it.copy(status = SrcStatus.FOUND, message = book.title, url = taskUrl, content = content, score = 100) }
        }
    }

    private suspend fun viaSearch(q: GdzQuery, src: GdzSource) {
        val text = "site:${src.host} ${q.subject!!.name} ${q.grade} класс ${q.number}"
        val hits = searchWeb(text).filter { h -> hostOf(h.url).let { it == src.host || it.endsWith(".${src.host}") } }
        if (hits.isEmpty()) {
            update(src) { it.copy(status = SrcStatus.NOT_FOUND, message = "Поиск по сайту ничего не нашёл") }
            return
        }
        val ranked = hits.map { it to scoreCandidate(q, it.url, it.title) }.sortedByDescending { it.second }.take(3)
        for ((hit, score) in ranked) {
            val html = try {
                io { Http.get(hit.url, referer = src.url) }
            } catch (e: HttpStatusException) {
                continue
            }
            val content = extractGdzContent(html, hit.url)
            if (content.kind != GdzKind.NONE) {
                val note = if (score < 10) "Совпадение неточное: проверьте номер и класс" else hit.title
                update(src) { it.copy(status = SrcStatus.FOUND, message = note, url = hit.url, content = content, score = score) }
                return
            }
        }
        update(src) { it.copy(status = SrcStatus.NOT_FOUND, message = "Страница нашлась, но решение на ней не распознано", url = ranked.first().first.url) }
    }

    private fun hostOf(url: String): String = (try { java.net.URI(url).host } catch (e: Exception) { null } ?: "").removePrefix("www.")

    /** Поиск по сайту. Поисковики не любят параллельные запросы, поэтому идём по одному с паузой. */
    private suspend fun searchWeb(q: String): List<SearchHit> = searchLock.withLock {
        delay(300)
        val enc = URLEncoder.encode(q, "UTF-8")
        val ddg = try {
            io { parseDuckDuckGo(Http.get("https://html.duckduckgo.com/html/?q=$enc")) }
        } catch (e: Exception) {
            emptyList()
        }
        if (ddg.isNotEmpty()) ddg else try {
            io { parseBing(Http.get("https://www.bing.com/search?q=$enc&setlang=ru")) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun describe(e: Exception): String = when (e) {
        is HttpStatusException -> when (e.code) {
            403, 429 -> "Сайт не пускает приложение (${e.code})"
            404 -> "Страница не найдена (404)"
            in 500..599 -> "Сайт сейчас недоступен (${e.code})"
            else -> "Сайт ответил ошибкой (${e.code})"
        }
        is UnknownHostException -> "Нет соединения с интернетом"
        is SocketTimeoutException -> "Сайт долго не отвечает"
        is SSLException -> "Не удалось установить защищённое соединение"
        else -> "Не удалось открыть: ${e.message?.take(80) ?: e.javaClass.simpleName}"
    }
}
