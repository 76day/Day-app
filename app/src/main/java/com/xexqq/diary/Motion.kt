package com.xexqq.diary

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.xexqq.diary.core.AnimMode

/**
 * Единое место, где режим анимаций превращается в конкретные параметры. Любая анимация в приложении берёт их отсюда,
 * поэтому выбор в настройках действует сразу и везде.
 */
@Immutable
class Motion(val mode: AnimMode) {
    val off: Boolean get() = mode == AnimMode.OFF

    /** Скалярная анимация (прозрачность, цвет, масштаб); [ms] — желаемая длительность в обычном режиме. */
    fun <T> spec(ms: Int = 300): FiniteAnimationSpec<T> = when (mode) {
        AnimMode.OFF -> snap()
        AnimMode.FAST -> tween((ms / 2).coerceAtLeast(60))
        AnimMode.SMOOTH -> tween(ms, easing = FastOutSlowInEasing)
        AnimMode.SPRING -> spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)
        AnimMode.FADE -> tween(ms)
    }

    /** Нажатие кнопки: насколько уменьшается и как возвращается. */
    fun pressScale(): Float = when (mode) {
        AnimMode.OFF, AnimMode.FADE -> 1f
        AnimMode.FAST -> 0.97f
        AnimMode.SMOOTH -> 0.94f
        AnimMode.SPRING -> 0.88f
    }

    fun <T> pressSpec(): FiniteAnimationSpec<T> = when (mode) {
        AnimMode.OFF -> snap()
        AnimMode.FAST -> tween(80)
        AnimMode.SMOOTH -> spring(dampingRatio = 0.5f, stiffness = 500f)
        AnimMode.SPRING -> spring(dampingRatio = 0.32f, stiffness = 380f)
        AnimMode.FADE -> tween(120)
    }

    /** Переход между вкладками. [dir] = 1, если новая вкладка правее. */
    fun screen(dir: Int): ContentTransform = when (mode) {
        AnimMode.OFF -> EnterTransition.None togetherWith ExitTransition.None
        AnimMode.FAST -> fadeIn(tween(120)) togetherWith fadeOut(tween(90))
        AnimMode.SMOOTH ->
            (fadeIn(tween(260, delayMillis = 60)) + slideInHorizontally(tween(320)) { it / 10 * dir }) togetherWith
                (fadeOut(tween(160)) + slideOutHorizontally(tween(320)) { -it / 10 * dir })
        AnimMode.SPRING ->
            (fadeIn(tween(200)) + slideInHorizontally(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) { it / 6 * dir }) togetherWith
                (fadeOut(tween(120)) + slideOutHorizontally(tween(220)) { -it / 8 * dir })
        AnimMode.FADE -> fadeIn(tween(260)) togetherWith fadeOut(tween(200))
    }

    /** Листание месяцев и подобные переходы внутри экрана. */
    fun slide(dir: Int): ContentTransform = when (mode) {
        AnimMode.OFF -> EnterTransition.None togetherWith ExitTransition.None
        AnimMode.FAST -> fadeIn(tween(100)) togetherWith fadeOut(tween(80))
        AnimMode.SMOOTH ->
            (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 6 * dir }) togetherWith
                (fadeOut(tween(160)) + slideOutHorizontally(tween(260)) { -it / 6 * dir })
        AnimMode.SPRING ->
            (fadeIn(tween(180)) + slideInHorizontally(spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow)) { it / 4 * dir }) togetherWith
                (fadeOut(tween(120)) + slideOutHorizontally(tween(200)) { -it / 6 * dir })
        AnimMode.FADE -> fadeIn(tween(240)) togetherWith fadeOut(tween(160))
    }

    /** Только смена содержимого без движения. */
    fun crossfade(): ContentTransform = when (mode) {
        AnimMode.OFF -> EnterTransition.None togetherWith ExitTransition.None
        AnimMode.FAST -> fadeIn(tween(100)) togetherWith fadeOut(tween(80))
        else -> fadeIn(tween(260)) togetherWith fadeOut(tween(160))
    }

    /** Открытие читалки поверх экрана. */
    fun sheet(): ContentTransform = when (mode) {
        AnimMode.OFF -> EnterTransition.None togetherWith ExitTransition.None
        AnimMode.FAST -> fadeIn(tween(120)) togetherWith fadeOut(tween(90))
        AnimMode.SMOOTH ->
            (slideInVertically(tween(320)) { it / 5 } + fadeIn(tween(260))) togetherWith
                (slideOutVertically(tween(260)) { it / 5 } + fadeOut(tween(200)))
        AnimMode.SPRING ->
            (slideInVertically(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessLow)) { it / 3 } + fadeIn(tween(200))) togetherWith
                (slideOutVertically(tween(240)) { it / 4 } + fadeOut(tween(180)))
        AnimMode.FADE -> fadeIn(tween(280)) togetherWith fadeOut(tween(220))
    }

    /** Раскрытие карточки (задание, заметка). */
    fun expand(): EnterTransition = when (mode) {
        AnimMode.OFF -> EnterTransition.None
        AnimMode.FADE -> fadeIn()
        else -> fadeIn() + expandVertically()
    }

    fun shrink(): ExitTransition = when (mode) {
        AnimMode.OFF -> ExitTransition.None
        AnimMode.FADE -> fadeOut()
        else -> fadeOut() + shrinkVertically()
    }
}

val LocalMotion = staticCompositionLocalOf { Motion(AnimMode.SMOOTH) }
