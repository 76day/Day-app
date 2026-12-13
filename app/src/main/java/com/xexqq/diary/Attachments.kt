package com.xexqq.diary

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.xexqq.diary.core.AttKind
import com.xexqq.diary.core.Attachment
import com.xexqq.diary.core.docxXmlToText
import com.xexqq.diary.core.limitAttachmentText
import com.xexqq.diary.core.looksLikeScan
import com.xexqq.diary.core.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

class AttachException(message: String) : Exception(message)

/**
 * Превращает выбранный файл во вложение: достаёт текст (PDF, TXT/MD, DOCX) или готовит картинку.
 * У каждого вида есть лимит размера, чтобы большой файл не съел память и не раздул запрос.
 */
class AttachmentProcessor(private val ctx: Context, private val store: ChatStore, private val ocr: OcrService) {
    private var pdfBoxReady = false

    private data class Info(val name: String, val size: Long, val mime: String)

    private fun info(uri: Uri): Info {
        var name = "файл"
        var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) name = c.getString(ni) ?: name
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        return Info(name, size, ctx.contentResolver.getType(uri).orEmpty())
    }

    private fun mb(n: Long) = n / (1024 * 1024)

    suspend fun fromUri(uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val inf = info(uri)
        val lower = inf.name.lowercase()
        val kind = when {
            inf.mime.startsWith("image/") || lower.matches(Regex(".*\\.(jpe?g|png|webp|heic|bmp|gif)$")) -> AttKind.IMAGE
            inf.mime == "application/pdf" || lower.endsWith(".pdf") -> AttKind.PDF
            lower.endsWith(".docx") || inf.mime.contains("wordprocessingml") -> AttKind.DOCX
            inf.mime.startsWith("text/") || lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".markdown") -> AttKind.TEXT
            else -> throw AttachException("Этот тип файла не поддерживается. Подходят фото, PDF, TXT, MD и DOCX")
        }
        val limit = when (kind) {
            AttKind.IMAGE -> 25L
            AttKind.PDF -> 30L
            AttKind.DOCX -> 20L
            AttKind.TEXT -> 5L
        }
        if (inf.size > limit * 1024 * 1024) throw AttachException("Файл слишком большой: максимум $limit МБ, а здесь ${mb(inf.size)} МБ")
        val id = newId()
        when (kind) {
            AttKind.IMAGE -> image(uri, inf.name, id)
            AttKind.PDF -> pdf(uri, inf.name, id)
            AttKind.DOCX -> docx(uri, inf.name, id)
            AttKind.TEXT -> text(uri, inf.name, id)
        }
    }

    private suspend fun image(uri: Uri, name: String, id: String): Attachment {
        val bmp = Wallpaper.decodeBitmap({ ctx.contentResolver.openInputStream(uri) }, 1568)
            ?: throw AttachException("Не удалось прочитать изображение")
        val file = store.saveImage(id, bmp)
        bmp.recycle()
        return Attachment(id, AttKind.IMAGE, name, image = file)
    }

    /** Текст картинки нужен, когда модель не умеет смотреть на картинки (локальная или без vision). */
    suspend fun ocrImage(a: Attachment): Attachment {
        if (a.kind != AttKind.IMAGE || a.text.isNotBlank() || a.image == null) return a
        val f = store.imageFile(a.image)
        val bmp = withContext(Dispatchers.IO) { Wallpaper.decodeBitmap({ f.inputStream() }, 2000) } ?: return a
        val raw = try {
            ocr.engine.recognize(bmp)
        } finally {
            bmp.recycle()
        }
        val (t, note) = limitAttachmentText(raw)
        return a.copy(text = t, note = listOf("распознано OCR", note).filter { it.isNotEmpty() }.joinToString(", "))
    }

    private fun text(uri: Uri, name: String, id: String): Attachment {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw AttachException("Не удалось открыть файл")
        if (raw.isBlank()) throw AttachException("Файл пустой")
        val (t, note) = limitAttachmentText(raw)
        return Attachment(id, AttKind.TEXT, name, t, note = note)
    }

    private fun docx(uri: Uri, name: String, id: String): Attachment {
        var xml: String? = null
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            ZipInputStream(ins).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name == "word/document.xml") {
                        xml = z.readBytes().toString(Charsets.UTF_8)
                        break
                    }
                }
            }
        }
        val x = xml ?: throw AttachException("Не удалось прочитать DOCX: файл повреждён или это другой формат")
        val raw = docxXmlToText(x)
        if (raw.isBlank()) throw AttachException("В документе нет текста")
        val (t, note) = limitAttachmentText(raw)
        return Attachment(id, AttKind.DOCX, name, t, note = note)
    }

    private suspend fun pdf(uri: Uri, name: String, id: String): Attachment {
        // PDFBox и PdfRenderer лучше работают с настоящим файлом, поэтому сначала копируем во временный
        val tmp = File(ctx.cacheDir, "att_$id.pdf")
        try {
            ctx.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                ?: throw AttachException("Не удалось открыть файл")
            var pages = 0
            var extracted = ""
            try {
                if (!pdfBoxReady) {
                    PDFBoxResourceLoader.init(ctx.applicationContext)
                    pdfBoxReady = true
                }
                PDDocument.load(tmp).use { d ->
                    pages = d.numberOfPages
                    val s = PDFTextStripper()
                    s.endPage = minOf(pages, MAX_TEXT_PAGES)
                    extracted = s.getText(d)
                }
            } catch (e: Throwable) {
                // зашифрованный или нестандартный PDF: попробуем OCR ниже
            }
            if (extracted.isNotBlank() && !looksLikeScan(extracted, pages)) {
                val (t, note) = limitAttachmentText(extracted)
                val extra = if (pages > MAX_TEXT_PAGES) "прочитаны первые $MAX_TEXT_PAGES стр. из $pages" else ""
                return Attachment(id, AttKind.PDF, name, t, note = listOf(note, extra).filter { it.isNotEmpty() }.joinToString(", "))
            }
            // Скан: рисуем первые страницы и распознаём
            val text = ocrPdf(tmp)
            if (text.isBlank()) throw AttachException("В PDF не нашлось текста, а распознать страницы не получилось")
            val (t, note) = limitAttachmentText(text)
            return Attachment(id, AttKind.PDF, name, t, note = listOf("скан, распознано OCR (первые $OCR_PAGES стр.)", note).filter { it.isNotEmpty() }.joinToString(", "))
        } finally {
            tmp.delete()
        }
    }

    private suspend fun ocrPdf(f: File): String {
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        val r = try {
            PdfRenderer(pfd)
        } catch (e: Exception) {
            pfd.close()
            throw AttachException("Не удалось открыть PDF")
        }
        val sb = StringBuilder()
        try {
            val n = minOf(r.pageCount, OCR_PAGES)
            for (i in 0 until n) {
                currentCoroutineContext().ensureActive()
                val p = r.openPage(i)
                val w = 1600
                val h = (w.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                p.close()
                try {
                    val t = ocr.engine.recognize(bmp)
                    if (t.isNotBlank()) sb.append(t).append("\n\n")
                } finally {
                    bmp.recycle()
                }
            }
        } finally {
            r.close()
        }
        return sb.toString().trim()
    }

    companion object {
        const val MAX_TEXT_PAGES = 300
        const val OCR_PAGES = 12
    }
}
