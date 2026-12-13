package com.xexqq.diary.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemesTest {
    @Test
    fun atLeastTwelveUniqueThemesWithBothKinds() {
        assertTrue(BUILTIN_THEMES.size >= 12)
        assertEquals(BUILTIN_THEMES.size, BUILTIN_THEMES.map { it.id }.toSet().size)
        assertEquals(BUILTIN_THEMES.size, BUILTIN_THEMES.map { it.name }.toSet().size)
        assertTrue(BUILTIN_THEMES.count { it.colors.dark } >= 4)
        assertTrue(BUILTIN_THEMES.count { !it.colors.dark } >= 6)
        assertEquals(DEFAULT_THEME_ID, BUILTIN_THEMES[0].id)
    }

    @Test
    fun newThemesPassWcagAA() {
        for (t in BUILTIN_THEMES.filter { it.id in NEW_THEME_IDS }) {
            assertEquals("тема ${t.id}", emptyList<String>(), PaletteBuilder.violations(t.colors))
        }
    }

    @Test
    fun darkFlagMatchesBackgroundLuminance() {
        for (t in BUILTIN_THEMES) {
            val dark = Wcag.luminance(t.colors.bg) < 0.3
            assertEquals("тема ${t.id}", dark, t.colors.dark)
        }
    }

    @Test
    fun oldThemesAreUnchanged() {
        val k = builtinTheme("kletka")
        assertEquals(0xFF2F5BEA.toInt(), k.colors.accent)
        assertTrue(k.grid)
        assertEquals(0xA3FFFFFF.toInt(), builtinTheme("zakat").colors.card)
        assertEquals("kletka", builtinTheme("unknown-id").id)
    }

    @Test
    fun resolveUsesCustomAndAccentOverride() {
        val custom = PaletteBuilder.build(IntArray(300) { 0xFF8B3A3A.toInt() })
        val s = AppSettings(theme = CUSTOM_THEME_ID, custom = custom)
        assertEquals(custom, resolveColors(s).colors)
        // своя тема, но данных нет: безопасно откатываемся на тему по умолчанию
        assertEquals(DEFAULT_THEME_ID, resolveColors(AppSettings(theme = CUSTOM_THEME_ID)).id)
        val over = resolveColors(AppSettings(theme = "les", accent = 0xFFFF00FF.toInt()))
        assertTrue(over.colors.accent != builtinTheme("les").colors.accent)
        assertEquals(emptyList<String>(), PaletteBuilder.violations(over.colors.copy(muted = builtinTheme("les").colors.ink)).filter { it.startsWith("accent") || it.startsWith("onAccent") })
    }
}
