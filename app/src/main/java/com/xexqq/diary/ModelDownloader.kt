package com.xexqq.diary

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xexqq.diary.core.formatSize
import com.xexqq.diary.core.parseContentRangeTotal
import com.xexqq.diary.core.rangeHeader
import com.xexqq.diary.core.resumeFrom
import com.xexqq.diary.core.shouldSendToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class DlPhase { CONNECTING, DOWNLOADING, DONE, FAILED }

@Immutable
data class DlState(val id: String, val name: String, val done: Long, val total: Long, val phase: DlPhase, val error: String? = null)

@Immutable
class DlRequest(val id: String, val name: String, val url: String, val fileName: String, val sizeHint: Long, val gated: Boolean)

class DownloadException(message: String) : Exception(message)

fun isMetered(ctx: Context): Boolean {
    val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return true
    return cm.isActiveNetworkMetered
}

fun totalRamBytes(ctx: Context): Long {
    val am = ctx.getSystemService(ActivityManager::class.java) ?: return 0L
    val mi = ActivityManager.MemoryInfo()
    am.getMemoryInfo(mi)
    return mi.totalMem
}

private const val SPARE = 256L * 1024 * 1024

/**
 * Скачивание файла модели с докачкой. Файл пишется в «.part» и переименовывается только после полной загрузки, поэтому
 * оборванная загрузка не оставит битую модель, а повторное нажатие продолжит с того же места.
 * Токен Hugging Face уходит только на huggingface.co: переадресации на CDN обрабатываются вручную без токена.
 */
class ModelDownloader(
    private val models: LocalModels,
    private val token: () -> String,
    private val scope: CoroutineScope,
    private val onDone: (String) -> Unit
) {
    var state by mutableStateOf<DlState?>(null)
        private set
    private var job: Job? = null
    @Volatile private var conn: HttpURLConnection? = null

    val active: Boolean get() = state?.phase.let { it == DlPhase.CONNECTING || it == DlPhase.DOWNLOADING }

    fun start(r: DlRequest) {
        if (active) return
        state = DlState(r.id, r.name, models.partialBytes(r.fileName), r.sizeHint, DlPhase.CONNECTING)
        job = scope.launch {
            try {
                val name = withContext(Dispatchers.IO) { download(r) }
                state = DlState(r.id, r.name, state?.total ?: 0, state?.total ?: 0, DlPhase.DONE)
                onDone(name)
            } catch (e: CancellationException) {
                state = null // остановлено пользователем: .part остаётся, загрузка продолжится
            } catch (e: Exception) {
                state = if (!isActive) null else DlState(r.id, r.name, state?.done ?: 0, state?.total ?: r.sizeHint, DlPhase.FAILED,
                    if (e is DownloadException) e.message else networkText(e))
            }
        }
    }

    fun cancel() {
        job?.cancel()
        conn?.disconnect()
    }

    fun dismiss() {
        if (!active) state = null
    }

    private class Opened(val conn: HttpURLConnection, val code: Int)

    /** Открывает адрес, вручную проходя переадресации: токен получает только huggingface.co. */
    private fun open(first: String, from: Long): Opened {
        var url = first
        repeat(7) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Dnevnik/5.0")
            rangeHeader(from)?.let { c.setRequestProperty("Range", it) }
            val t = token()
            if (shouldSendToken(url, t)) c.setRequestProperty("Authorization", "Bearer $t")
            conn = c
            val code = c.responseCode
            if (code in 300..399 && code != 304) {
                val loc = c.getHeaderField("Location") ?: throw DownloadException("Сервер вернул перенаправление без адреса")
                c.disconnect()
                val next = URL(URL(url), loc).toString()
                if (!next.startsWith("https://")) throw DownloadException("Сервер перенаправил на небезопасный адрес")
                url = next
            } else {
                return Opened(c, code)
            }
        }
        throw DownloadException("Слишком много перенаправлений")
    }

    private suspend fun download(r: DlRequest): String {
        val part = models.partFor(r.fileName)
        val target = models.fileFor(r.fileName)
        var existing = if (part.isFile) part.length() else 0L
        var o = open(r.url, existing)
        if (o.code == 416) {
            // на диске уже не меньше, чем есть на сервере: начинаем заново
            o.conn.disconnect()
            part.delete()
            existing = 0
            o = open(r.url, 0)
        }
        when (o.code) {
            200, 206 -> {}
            401, 403 -> throw DownloadException(
                "Нет доступа. Для этой модели войдите на Hugging Face, примите условия на странице модели и вставьте токен в поле ниже."
            )
            404 -> throw DownloadException("Файл не найден по этой ссылке")
            else -> throw DownloadException("Сервер ответил ошибкой (${o.code})")
        }
        val start = resumeFrom(existing, o.code)
        val total = when {
            o.code == 206 -> parseContentRangeTotal(o.conn.getHeaderField("Content-Range")) ?: (existing + o.conn.contentLengthLong)
            o.conn.contentLengthLong > 0 -> o.conn.contentLengthLong
            else -> r.sizeHint
        }
        val remaining = (total - start).coerceAtLeast(0)
        val free = models.freeBytes()
        if (total > 0 && free < remaining + SPARE) {
            o.conn.disconnect()
            throw DownloadException("Не хватает места: нужно ${formatSize(remaining)}, свободно ${formatSize(free)}")
        }
        state = DlState(r.id, r.name, start, total, DlPhase.DOWNLOADING)
        var done = start
        var lastUi = 0L
        o.conn.inputStream.use { ins ->
            FileOutputStream(part, start > 0).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastUi > 250) {
                        lastUi = now
                        state = DlState(r.id, r.name, done, total, DlPhase.DOWNLOADING)
                    }
                }
            }
        }
        o.conn.disconnect()
        if (total > 0 && part.length() != total) {
            throw DownloadException("Файл скачался не полностью. Нажмите «Скачать» ещё раз: загрузка продолжится с того же места.")
        }
        target.delete()
        if (!part.renameTo(target)) throw DownloadException("Не удалось сохранить модель")
        return target.name
    }

    private fun networkText(e: Exception): String = when (e) {
        is UnknownHostException -> "Нет соединения с сервером. Проверьте интернет"
        is SocketTimeoutException -> "Сервер долго не отвечает. Нажмите «Скачать» ещё раз, загрузка продолжится"
        is SSLException -> "Не удалось установить защищённое соединение"
        is IOException -> "Связь прервалась. Нажмите «Скачать» ещё раз, загрузка продолжится с того же места"
        else -> "Ошибка: ${e.message ?: e.javaClass.simpleName}"
    }
}
