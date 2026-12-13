package com.xexqq.diary.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class PaletteTest {
    private fun solid(c: Int, n: Int = 900) = IntArray(n) { c }
    private fun hsv(h: Float, s: Float, v: Float): Int {
        val c = v * s
        val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1))
        val m = v - c
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0f); h < 120 -> Triple(x, c, 0f); h < 180 -> Triple(0f, c, x)
            h < 240 -> Triple(0f, x, c); h < 300 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        fun ch(f: Float) = ((f + m) * 255).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    private fun check(px: IntArray, label: String) {
        for (mode in PaletteMode.values()) {
            val t = PaletteBuilder.build(px, mode)
            val v = PaletteBuilder.violations(t)
            assertTrue("$label/$mode: нарушения контраста $v", v.isEmpty())
            if (mode == PaletteMode.DARK) assertTrue("$label dark", t.dark)
            if (mode == PaletteMode.LIGHT) assertTrue("$label light", !t.dark)
        }
    }

    @Test
    fun hueSweepAlwaysPassesAA() {
        var h = 0f
        while (h < 360f) {
            for (s in listOf(0.15f, 0.5f, 0.9f, 1f)) for (v in listOf(0.1f, 0.4f, 0.7f, 1f)) {
                check(solid(hsv(h, s, v), 200), "h=$h s=$s v=$v")
            }
            h += 20f
        }
    }

    @Test
    fun degenerateImagesAreSafe() {
        check(solid(0xFFFFFFFF.toInt()), "white")
        check(solid(0xFF000000.toInt()), "black")
        check(solid(0xFF808080.toInt()), "gray")
        check(IntArray(0), "empty")
        check(IntArray(50) { 0x00123456 }, "transparent")
        check(IntArray(1) { 0xFFFF0000.toInt() }, "single")
    }

    @Test
    fun noiseAndGradientsPassAA() {
        val rnd = Random(7)
        for (k in 0 until 40) check(IntArray(1000) { (0xFF shl 24) or rnd.nextInt(0xFFFFFF) }, "noise$k")
        check(IntArray(4000) { i -> val g = i * 255 / 3999; (0xFF shl 24) or (g shl 16) or (g shl 8) or g }, "grad")
        check(IntArray(4000) { i -> if (i % 3 == 0) 0xFFE63946.toInt() else if (i % 3 == 1) 0xFF1D3557.toInt() else 0xFFF1FAEE.toInt() }, "tricolor")
    }

    @Test
    fun deterministicAndModeAware() {
        val rnd = Random(3)
        val px = IntArray(1500) { (0xFF shl 24) or rnd.nextInt(0xFFFFFF) }
        assertEquals(PaletteBuilder.build(px), PaletteBuilder.build(px))
        assertTrue(PaletteBuilder.build(solid(0xFF05070C.toInt())).dark)
        assertTrue(!PaletteBuilder.build(solid(0xFFF5F0E6.toInt())).dark)
    }

    @Test
    fun accentFollowsDominantHue() {
        val t = PaletteBuilder.build(solid(0xFF2E8B57.toInt()), PaletteMode.LIGHT)
        val r = (t.accent shr 16) and 0xFF
        val g = (t.accent shr 8) and 0xFF
        assertTrue("зелёный акцент должен быть зеленее красного: r=$r g=$g", g > r)
    }

    @Test
    fun manualAccentKeepsContrast() {
        val base = PaletteBuilder.build(solid(0xFF2E8B57.toInt()), PaletteMode.LIGHT)
        for (c in listOf(0xFFFFFF00.toInt(), 0xFF000000.toInt(), 0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF7F7F7F.toInt())) {
            val t = PaletteBuilder.withAccent(base, c)
            assertTrue("accent $c", PaletteBuilder.violations(t).isEmpty())
        }
    }

    @Test
    fun wcagKnownValues() {
        assertEquals(21.0, Wcag.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(1.0, Wcag.contrast(0xFF123456.toInt(), 0xFF123456.toInt()), 0.0001)
    }
}
