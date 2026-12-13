package com.xexqq.diary.core

import androidx.compose.runtime.Immutable

@Immutable
data class ThemeDef(val id: String, val name: String, val colors: ThemeColors, val grid: Boolean = false)

const val CUSTOM_THEME_ID = "custom"
const val DEFAULT_THEME_ID = "kletka"

private fun c(v: Long) = v.toInt()

private fun t(
    id: String, name: String, dark: Boolean,
    bg: Long, bg2: Long, card: Long, ink: Long, muted: Long, accent: Long, onAccent: Long, line: Long,
    blob1: Long, blob2: Long, grid: Boolean = false
) = ThemeDef(
    id, name,
    ThemeColors(c(bg), c(bg2), c(card), c(ink), c(muted), c(accent), c(onAccent), c(line), c(blob1), c(blob2), dark),
    grid
)

/** Первые пять — темы из версий до 5.0 без изменений. Остальные новые; их контраст проверяется тестом. */
val BUILTIN_THEMES: List<ThemeDef> = listOf(
    t("kletka", "Клетка", false, 0xFFF4F8FF, 0xFFF4F8FF, 0xFFFFFFFF, 0xFF17254A, 0xFF667599, 0xFF2F5BEA, 0xFFFFFFFF, 0xFFDBE4F7, 0xFF6EA8FF, 0xFFB38CFF, grid = true),
    t("noch", "Ночь", true, 0xFF15132E, 0xFF15132E, 0xFF221F47, 0xFFEEEAFF, 0xFFA29CD0, 0xFFFFB454, 0xFF2A1B00, 0xFF35306A, 0xFF7B5CFF, 0xFFFFB454),
    t("zakat", "Закат", false, 0xFFFFD8C4, 0xFFCDB8FF, 0xA3FFFFFF, 0xFF3B1C4F, 0xFF7D5B8F, 0xFFD63F7B, 0xFFFFFFFF, 0x243B1C4F, 0xFFFF8FB1, 0xFF9C7BFF),
    t("les", "Лес", false, 0xFFE4EEE1, 0xFFE4EEE1, 0xFFF8FBF5, 0xFF1C3427, 0xFF587263, 0xFF2D6A4A, 0xFFFFFFFF, 0xFFCFDFCB, 0xFF6FCF97, 0xFFF2D675),
    t("grafit", "Графит", false, 0xFFE9E9EB, 0xFFE9E9EB, 0xFFFFFFFF, 0xFF1A1A1C, 0xFF6F6F76, 0xFF1A1A1C, 0xFFFFFFFF, 0xFFD9D9DD, 0xFF9AA0FF, 0xFFFF9ACB),
    t("okean", "Океан", true, 0xFF0B1A2B, 0xFF0E2238, 0xFF14304D, 0xFFE6F1FF, 0xFF9DB7D3, 0xFF4FC3F7, 0xFF001B2E, 0xFF24486B, 0xFF1E88E5, 0xFF26C6DA),
    t("myata", "Мята", false, 0xFFE8F6F0, 0xFFD6EFE5, 0xFFF7FDFA, 0xFF11302A, 0xFF47685F, 0xFF0F766E, 0xFFFFFFFF, 0xFFC3E3D6, 0xFF5EEAD4, 0xFFA7F3D0),
    t("siren", "Сирень", false, 0xFFF3EEFB, 0xFFE7DDF7, 0xFFFBF9FF, 0xFF2A1B4A, 0xFF635486, 0xFF6D3FD0, 0xFFFFFFFF, 0xFFD9CCF0, 0xFFB794F6, 0xFFF0ABFC),
    t("ugol", "Уголь", true, 0xFF000000, 0xFF0A0A0A, 0xFF141416, 0xFFF2F2F4, 0xFFA0A0A8, 0xFF8AB4FF, 0xFF001A41, 0xFF2A2A2E, 0xFF3D5AFE, 0xFF7C4DFF),
    t("pesok", "Песок", false, 0xFFF7F0E3, 0xFFEFE3CC, 0xFFFFFBF2, 0xFF3A2B14, 0xFF6E5B3C, 0xFFB45309, 0xFFFFFFFF, 0xFFE3D3B3, 0xFFFBBF24, 0xFFFB923C),
    t("sumerki", "Сумерки", true, 0xFF1A1226, 0xFF2A1636, 0xFF2E2040, 0xFFF6EAFB, 0xFFC4A9D6, 0xFFFF7AB6, 0xFF3A0020, 0xFF45305C, 0xFFC026D3, 0xFFF43F5E),
    t("roza", "Роза", false, 0xFFFDEEF1, 0xFFF9DDE4, 0xFFFFFAFB, 0xFF3D1220, 0xFF7A4456, 0xFFBE185D, 0xFFFFFFFF, 0xFFF2C9D4, 0xFFFDA4AF, 0xFFF9A8D4),
    t("kofe", "Кофе", true, 0xFF1C1410, 0xFF281C15, 0xFF33241B, 0xFFF5E9DC, 0xFFC2A98E, 0xFFE0A458, 0xFF2B1700, 0xFF4A3628, 0xFFB45309, 0xFFE0A458)
)

/** Темы, добавленные в 5.0: для них действует гарантия WCAG AA. */
val NEW_THEME_IDS: Set<String> = BUILTIN_THEMES.drop(5).map { it.id }.toSet()

fun builtinTheme(id: String): ThemeDef = BUILTIN_THEMES.firstOrNull { it.id == id } ?: BUILTIN_THEMES[0]

/** Итоговые цвета для настроек: своя тема из картинки или встроенная, затем ручной акцент. */
fun resolveColors(s: AppSettings): ThemeDef {
    val base = if (s.theme == CUSTOM_THEME_ID && s.custom != null) {
        ThemeDef(CUSTOM_THEME_ID, "Из картинки", s.custom)
    } else {
        builtinTheme(s.theme)
    }
    return if (s.accent != 0) base.copy(colors = PaletteBuilder.withAccent(base.colors, s.accent)) else base
}
