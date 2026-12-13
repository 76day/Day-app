package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import java.io.File
import java.security.MessageDigest

@Immutable
class OcrHit(val page: Int, val snippet: String)

/** Ключ документа для кэша: хэш uri, чтобы не зависеть от символов в имени файла. */
fun ocrKey(uri: String): String =
    MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }

/** Для поиска: регистр и «ё» не важны. Длина строки не меняется, поэтому индексы совпадают с исходным текстом. */
fun normalizeForSearch(s: String): String = buildString(s.length) {
    for (ch in s) append(if (ch == 'ё' || ch == 'Ё') 'е' else ch.lowercaseChar())
}

/** Фрагмент вокруг первого совпадения; пробелы и переносы схлопываются. Пустая строка, если совпадения нет. */
fun snippetAround(text: String, query: String, radius: Int = 40): String {
    val q = normalizeForSearch(query.trim())
    if (q.isEmpty()) return ""
    val idx = normalizeForSearch(text).indexOf(q)
    if (idx < 0) return ""
    val from = (idx - radius).coerceAtLeast(0)
    val to = (idx + q.length + radius).coerceAtMost(text.length)
    val body = text.substring(from, to).replace(Regex("\\s+"), " ").trim()
    return (if (from > 0) "…" else "") + body + (if (to < text.length) "…" else "")
}

/**
 * Кэш распознанного текста по (документ, страница): по одному файлу на страницу.
 * Запись идёт через временный файл, поэтому обрыв посреди записи не оставит битую страницу.
 */
class OcrCache(private val root: File) {
    private fun dir(key: String) = File(root, key)
    private fun file(key: String, page: Int) = File(dir(key), "$page.txt")

    fun get(key: String, page: Int): String? = try {
        val f = file(key, page)
        if (f.isFile) f.readText() else null
    } catch (e: Exception) {
        null
    }

    fun put(key: String, page: Int, text: String) {
        val d = dir(key)
        d.mkdirs()
        val tmp = File(d, "$page.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file(key, page))) {
            file(key, page).writeText(text)
            tmp.delete()
        }
    }

    fun pages(key: String): Set<Int> =
        dir(key).listFiles()?.mapNotNull { f -> f.name.removeSuffix(".txt").takeIf { f.name.endsWith(".txt") }?.toIntOrNull() }?.toSet()
            ?: emptySet()

    fun count(key: String): Int = pages(key).size

    /** Поиск по всем распознанным страницам документа, результаты по порядку страниц. */
    fun search(key: String, query: String, maxHits: Int = 300): List<OcrHit> {
        val q = normalizeForSearch(query.trim())
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<OcrHit>()
        for (p in pages(key).sorted()) {
            val t = get(key, p) ?: continue
            if (normalizeForSearch(t).contains(q)) out.add(OcrHit(p, snippetAround(t, query)))
            if (out.size >= maxHits) break
        }
        return out
    }

    fun clear(key: String) {
        dir(key).deleteRecursively()
    }
}
