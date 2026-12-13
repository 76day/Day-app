package com.xexqq.diary

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.xexqq.diary.core.OcrCache
import com.xexqq.diary.core.ocrKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class OcrException(message: String) : Exception(message)

/**
 * Распознавание текста на устройстве (Tesseract, русский и английский). Работает без сети и на minSdk 26.
 * Почему не ML Kit: у ML Kit Text Recognition v2 нет модуля для кириллицы (только латиница, китайский, деванагари,
 * японский и корейский), русский текст он распознать не может. Модели rus и eng лежат в assets приложения.
 */
class OcrEngine(private val ctx: Context) {
    private companion object {
        const val MODELS_VERSION = "1"
        const val MIN_MODEL_BYTES = 1_000_000L
    }

    private val lock = Mutex()
    private var api: TessBaseAPI? = null
    private val dataRoot = File(ctx.filesDir, "tess")

    /**
     * Модели лежат в assets. Читаем через open(), а не openFd(): openFd работает только с несжатыми файлами
     * и падал с «This file cannot be opened as a file descriptor; it probably compressed».
     * Копируем один раз; версия в файле-метке позволяет обновить модели вместе с приложением.
     */
    private fun copyModels() {
        val dir = File(dataRoot, "tessdata").also { it.mkdirs() }
        val marker = File(dataRoot, "models.version")
        val langs = listOf("rus", "eng")
        val ready = marker.isFile && marker.readText() == MODELS_VERSION &&
            langs.all { File(dir, "$it.traineddata").length() > MIN_MODEL_BYTES }
        if (ready) return
        for (lang in langs) {
            val out = File(dir, "$lang.traineddata")
            val tmp = File(dir, "$lang.tmp")
            ctx.assets.open("tessdata/$lang.traineddata").use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (tmp.length() <= MIN_MODEL_BYTES) {
                tmp.delete()
                throw OcrException("Файл языковой модели «$lang» повреждён")
            }
            out.delete()
            if (!tmp.renameTo(out)) throw OcrException("Не удалось сохранить языковую модель «$lang»")
        }
        marker.writeText(MODELS_VERSION)
    }

    private fun ensure(): TessBaseAPI {
        api?.let { return it }
        try {
            copyModels()
            val t = TessBaseAPI()
            if (!t.init(dataRoot.absolutePath, "rus+eng")) {
                t.recycle()
                throw OcrException("Не удалось запустить распознавание текста")
            }
            t.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            api = t
            return t
        } catch (e: OcrException) {
            throw e
        } catch (e: Throwable) {
            throw OcrException("Распознавание текста недоступно на этом устройстве: ${e.message?.take(100) ?: e.javaClass.simpleName}")
        }
    }

    /** Распознаёт одну картинку. Вызовы выполняются по одному: Tesseract не потокобезопасен. */
    suspend fun recognize(bmp: Bitmap): String = withContext(Dispatchers.Default) {
        lock.withLock {
            val t = ensure()
            try {
                t.setImage(bmp)
                (t.utF8Text ?: "").trim()
            } finally {
                t.clear()
            }
        }
    }

    fun release() {
        try {
            api?.recycle()
        } catch (e: Throwable) {
        }
        api = null
    }
}

/** OCR + кэш: уже распознанные страницы повторно не обрабатываются. */
class OcrService(ctx: Context) {
    val engine = OcrEngine(ctx)
    val cache = OcrCache(File(ctx.filesDir, "ocr"))

    fun key(uri: String) = ocrKey(uri)

    fun cached(uri: String, page: Int): String? = cache.get(key(uri), page)

    fun recognizedPages(uri: String): Set<Int> = cache.pages(key(uri))

    /** Страница PDF: из кэша или распознать сейчас и сохранить. */
    suspend fun page(doc: PdfDoc, uri: String, page: Int): String {
        cached(uri, page)?.let { return it }
        val r = doc.render(page, OCR_WIDTH, cached = false) ?: throw OcrException("Не удалось отрисовать страницу ${page + 1}")
        val text = try {
            engine.recognize(r.bmp)
        } finally {
            r.bmp.recycle()
        }
        cache.put(key(uri), page, text)
        return text
    }

    companion object {
        /** Ширина рендера страницы для OCR: достаточно, чтобы различить мелкий шрифт учебника. */
        const val OCR_WIDTH = 2000
    }
}
