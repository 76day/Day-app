package com.xexqq.diary.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val GB = 1_000_000_000L

class ModelCatalogTest {
    @Test
    fun catalogIsConsistent() {
        assertEquals(4, MODEL_CATALOG.size)
        assertEquals(MODEL_CATALOG.size, MODEL_CATALOG.map { it.id }.toSet().size)
        for (m in MODEL_CATALOG) {
            assertTrue(m.file.endsWith(".task"))
            assertTrue(m.url.startsWith("https://huggingface.co/") && m.url.endsWith("/resolve/main/${m.file}"))
            assertTrue(m.peakMemBytes > m.sizeBytes)
            assertTrue(validateModelUrl(m.url) is UrlCheck.Ok)
            assertEquals(m.file, (validateModelUrl(m.url) as UrlCheck.Ok).fileName)
        }
        // открытые модели не требуют токена, Gemma требует
        assertFalse(MODEL_CATALOG.first { it.id == "qwen25-05b" }.gated)
        assertTrue(MODEL_CATALOG.first { it.id == "gemma3-1b" }.gated)
    }

    @Test
    fun fitDependsOnRamAndStorage() {
        val q15 = MODEL_CATALOG.first { it.id == "qwen25-15b" }
        assertEquals(Fit.GOOD, fitFor(q15, 8 * GB, 50 * GB))
        assertEquals(Fit.TIGHT, fitFor(q15, (3.4 * GB).toLong(), 50 * GB))
        assertEquals(Fit.NO_RAM, fitFor(q15, 2 * GB, 50 * GB))
        assertEquals(Fit.NO_SPACE, fitFor(q15, 8 * GB, 1 * GB))
        // уже докачано почти всё: места нужно мало
        assertEquals(Fit.GOOD, fitFor(q15, 8 * GB, 400_000_000L, alreadyBytes = 1_500_000_000L))
        val big = MODEL_CATALOG.first { it.id == "gemma3n-e2b" }
        assertEquals(Fit.GOOD, fitFor(big, 12 * GB, 50 * GB))
        assertEquals(Fit.TIGHT, fitFor(big, (7.4 * GB).toLong(), 50 * GB))
        assertEquals(Fit.NO_RAM, fitFor(big, 4 * GB, 50 * GB))
    }

    @Test
    fun recommendationsAreOrderedForTheDevice() {
        val strong = recommendedModels(12 * GB, 50 * GB)
        assertTrue(strong.all { it.second == Fit.GOOD })
        // при одинаковой пригодности крупнее (умнее) выше
        assertEquals(strong.sortedByDescending { it.first.sizeBytes }.map { it.first.id }, strong.map { it.first.id })
        val weak = recommendedModels((2.5 * GB).toLong(), 50 * GB)
        assertEquals(Fit.GOOD, weak.first().second)
        assertEquals("qwen25-05b", weak.first().first.id)
        assertEquals(Fit.NO_RAM, weak.last().second)
        // без места все в конце и помечены
        assertTrue(recommendedModels(12 * GB, 100_000_000L).all { it.second == Fit.NO_SPACE })
    }

    @Test
    fun sizesAreHumanReadable() {
        assertEquals("547 МБ", formatSize(547_000_000L))
        assertEquals("1,6 ГБ", formatSize(1_625_493_432L))
        assertEquals("3,1 ГБ", formatSize(3_136_226_711L))
        assertEquals("0 МБ", formatSize(0))
        assertEquals("?", formatSize(-1))
    }

    @Test
    fun customUrlValidation() {
        assertEquals("model.task", (validateModelUrl("https://example.com/files/model.task?download=true") as UrlCheck.Ok).fileName)
        assertEquals("a.bin", (validateModelUrl("  https://x.org/a.bin ") as UrlCheck.Ok).fileName)
        assertTrue(validateModelUrl("") is UrlCheck.Bad)
        assertTrue(validateModelUrl("http://example.com/m.task") is UrlCheck.Bad)
        assertTrue(validateModelUrl("ftp://example.com/m.task") is UrlCheck.Bad)
        assertTrue(validateModelUrl("https://example.com/") is UrlCheck.Bad)
        assertTrue(validateModelUrl("https://example.com/readme.txt") is UrlCheck.Bad)
        assertTrue((validateModelUrl("https://example.com/m.litertlm") as UrlCheck.Bad).reason.contains("litertlm"))
        assertTrue(validateModelUrl("не ссылка") is UrlCheck.Bad)
        // опасные символы в имени не пропускаются
        val n = (validateModelUrl("https://example.com/..%2F..%2Fevil.task") as UrlCheck.Ok).fileName
        assertFalse(n.contains("/") || n.contains("\\"))
    }

    @Test
    fun tokenOnlyGoesToHuggingFace() {
        assertTrue(shouldSendToken("https://huggingface.co/a/b/resolve/main/f.task", "hf_x"))
        assertTrue(shouldSendToken("https://cdn.huggingface.co/f", "hf_x"))
        // CDN, на который идёт перенаправление, и чужие сайты токен не получают
        assertFalse(shouldSendToken("https://cas-bridge.xethub.hf.co/x", "hf_x"))
        assertFalse(shouldSendToken("https://evil.com/huggingface.co/f", "hf_x"))
        assertFalse(shouldSendToken("https://huggingface.co.evil.com/f", "hf_x"))
        assertFalse(shouldSendToken("http://huggingface.co/f", "hf_x"))
        assertFalse(shouldSendToken("https://huggingface.co/f", ""))
        assertFalse(shouldSendToken("не url", "hf_x"))
    }

    @Test
    fun resumeHelpers() {
        assertNull(rangeHeader(0))
        assertEquals("bytes=1024-", rangeHeader(1024))
        assertEquals(1000L, parseContentRangeTotal("bytes 100-999/1000"))
        assertNull(parseContentRangeTotal("bytes */1000"))
        assertNull(parseContentRangeTotal(null))
        assertEquals(500L, resumeFrom(500, 206))
        // сервер проигнорировал Range и отдал файл целиком: начинаем заново
        assertEquals(0L, resumeFrom(500, 200))
    }
}
