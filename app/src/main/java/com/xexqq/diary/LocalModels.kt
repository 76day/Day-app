package com.xexqq.diary

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class LocalModel(val name: String, val size: Long)

class ModelImportException(message: String) : Exception(message)

/** Файлы локальных моделей во внутреннем хранилище приложения (filesDir/models). */
class LocalModels(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "models").also { it.mkdirs() }

    fun list(): List<LocalModel> =
        (dir.listFiles { f -> f.isFile && !f.name.endsWith(".part") } ?: emptyArray())
            .map { LocalModel(it.name, it.length()) }.sortedBy { it.name.lowercase() }

    fun fileFor(name: String) = File(dir, name)

    /** Недокачанная часть: лежит рядом под именем «.part», по ней скачивание продолжается. */
    fun partFor(name: String) = File(dir, "$name.part")

    fun partialBytes(name: String): Long = partFor(name).takeIf { it.isFile }?.length() ?: 0L

    fun freeBytes(): Long = dir.usableSpace

    fun pathOf(name: String): String? = File(dir, name).takeIf { name.isNotEmpty() && it.isFile }?.absolutePath

    fun delete(name: String) {
        File(dir, name).delete()
    }

    private fun safeName(raw: String): String {
        val n = raw.substringAfterLast('/').replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").trim().ifEmpty { "model.task" }
        return n.take(120)
    }

    /**
     * Копирует выбранный файл модели в память приложения. Файлы бывают в несколько гигабайт, поэтому: проверяем место заранее,
     * пишем во временный .part-файл и переименовываем только после полного копирования, прогресс отдаём в [onProgress] (0..1).
     * Возвращает имя сохранённой модели.
     */
    suspend fun import(uri: Uri, onProgress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        var name = "model.task"
        var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) name = safeName(c.getString(ni) ?: name)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        if (size > 0 && dir.usableSpace < size + 64L * 1024 * 1024) {
            throw ModelImportException("Не хватает места: нужно ${size / (1024 * 1024)} МБ, свободно ${dir.usableSpace / (1024 * 1024)} МБ")
        }
        val part = File(dir, "$name.part")
        try {
            val input = ctx.contentResolver.openInputStream(uri) ?: throw ModelImportException("Не удалось открыть файл")
            input.use { ins ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1024 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        ensureActive()
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (size > 0 && done - lastReport > 8L * 1024 * 1024) {
                            lastReport = done
                            onProgress((done.toFloat() / size).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            val dst = File(dir, name)
            dst.delete()
            if (!part.renameTo(dst)) throw ModelImportException("Не удалось сохранить модель")
            onProgress(1f)
            name
        } catch (e: Throwable) {
            part.delete()
            throw e
        }
    }
}
