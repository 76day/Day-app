package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import org.json.JSONObject

/** Режим анимаций интерфейса. [label] показывается в настройках. */
enum class AnimMode(val label: String, val hint: String) {
    OFF("Выкл", "Без анимаций: всё меняется мгновенно"),
    FAST("Быстрые", "Короткие и сдержанные переходы"),
    SMOOTH("Плавные", "Обычные плавные переходы"),
    SPRING("Пружинистые", "Мягкие отскоки у карточек и кнопок"),
    FADE("Затухание", "Только появление и исчезновение, без движения")
}

/**
 * Все настройки внешнего вида и времени. Ключи API и чат сюда не входят
 * и никогда не попадают в резервную копию.
 * [accent] = 0 означает «акцент темы без переопределения».
 */
@Immutable
data class AppSettings(
    val theme: String = "kletka",
    val glass: Boolean = false,
    val timing: TimingConfig = TimingConfig(),
    val fontScale: Float = 1f,
    val corner: Int = 18,
    val density: Int = 1,
    val accent: Int = 0,
    val wallDim: Float = 0.55f,
    val wallBlur: Int = 0,
    val custom: ThemeColors? = null,
    val anim: AnimMode = AnimMode.SMOOTH
) {
    fun sanitized() = copy(
        timing = timing.sanitized(),
        fontScale = fontScale.coerceIn(0.8f, 1.5f),
        corner = corner.coerceIn(6, 32),
        density = density.coerceIn(0, 2),
        wallDim = wallDim.coerceIn(0f, 0.8f),
        wallBlur = wallBlur.coerceIn(0, 25)
    )
}

fun ThemeColors.toJson(): JSONObject = JSONObject()
    .put("bg", bg).put("bg2", bg2).put("card", card).put("ink", ink).put("muted", muted)
    .put("accent", accent).put("onAccent", onAccent).put("line", line)
    .put("blob1", blob1).put("blob2", blob2).put("dark", dark)

fun themeColorsFromJson(j: JSONObject): ThemeColors? = try {
    ThemeColors(
        j.getInt("bg"), j.getInt("bg2"), j.getInt("card"), j.getInt("ink"), j.getInt("muted"),
        j.getInt("accent"), j.getInt("onAccent"), j.getInt("line"), j.getInt("blob1"), j.getInt("blob2"),
        j.getBoolean("dark")
    )
} catch (e: Exception) {
    null
}
