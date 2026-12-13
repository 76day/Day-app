package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import java.time.LocalDate

const val DEFAULT_START = 8 * 60 + 30
val DEFAULT_BREAKS: List<Int> = listOf(10, 10, 20, 10, 20, 10)

/**
 * Настройки времени. Все значения в минутах.
 * [breaks] — перемены между активными уроками: breaks[0] между 1-м и 2-м активным уроком и т.д.
 * Если список короче нужного, берётся последнее значение.
 * [dayStart] — своё время начала для дня недели (0 = Пн), иначе [start].
 */
@Immutable
data class TimingConfig(
    val len: Int = 45,
    val start: Int = DEFAULT_START,
    val breaks: List<Int> = DEFAULT_BREAKS,
    val dayStart: Map<Int, Int> = emptyMap()
) {
    fun startFor(weekday: Int): Int = dayStart[weekday] ?: start
    fun breakAfter(k: Int): Int = breaks.getOrElse(k) { breaks.lastOrNull() ?: 10 }

    /** Приводит значения к допустимым диапазонам: используется при чтении настроек и импорте. */
    fun sanitized(): TimingConfig = TimingConfig(
        len = len.coerceIn(MIN_LEN, MAX_LEN),
        start = start.coerceIn(0, 23 * 60 + 59),
        breaks = breaks.take(MAX_LESSONS_PER_DAY).map { it.coerceIn(0, MAX_BREAK) }.ifEmpty { DEFAULT_BREAKS },
        dayStart = dayStart.filterKeys { it in 0..4 }.mapValues { it.value.coerceIn(0, 23 * 60 + 59) }
    )

    companion object {
        const val MIN_LEN = 10
        const val MAX_LEN = 90
        const val MAX_BREAK = 60
    }
}

/** Урок дня с рассчитанным временем. У неактивного (отменённого) урока [start] и [end] равны -1. */
@Immutable
data class Slot(val index: Int, val period: Period, val active: Boolean, val start: Int, val end: Int)

@Immutable
class DayPlan(val slots: List<Slot>) {
    val active: List<Slot> = slots.filter { it.active }
    val first: Int get() = active.firstOrNull()?.start ?: -1
    val last: Int get() = active.lastOrNull()?.end ?: -1
    val activeCount: Int get() = active.size
}

/**
 * Время считается по последовательности АКТИВНЫХ уроков: отменённый урок выпадает,
 * следующие сдвигаются, если отменён первый — день начинается со следующего.
 */
fun planDay(periods: List<Period>, isCancelled: (Period) -> Boolean, cfg: TimingConfig, weekday: Int): DayPlan {
    var t = cfg.startFor(weekday)
    var k = 0
    val out = ArrayList<Slot>(periods.size)
    periods.forEachIndexed { i, p ->
        if (isCancelled(p)) {
            out.add(Slot(i, p, false, -1, -1))
        } else {
            if (k > 0) t += cfg.breakAfter(k - 1)
            out.add(Slot(i, p, true, t, t + cfg.len))
            t += cfg.len
            k++
        }
    }
    return DayPlan(out)
}

/** Что происходит в данную минуту дня. */
sealed interface Phase {
    /** В расписании нет ни одного активного урока. */
    data object NoLessons : Phase
    data class NotStarted(val first: Slot) : Phase
    data class InLesson(val cur: Slot, val next: Slot?, val minutesLeft: Int) : Phase
    data class Break(val next: Slot, val minutesTo: Int) : Phase
    data object Finished : Phase
}

fun phaseAt(plan: DayPlan, minutes: Int): Phase {
    val a = plan.active
    if (a.isEmpty()) return Phase.NoLessons
    val cur = a.indexOfFirst { minutes >= it.start && minutes < it.end }
    if (cur >= 0) return Phase.InLesson(a[cur], a.getOrNull(cur + 1), a[cur].end - minutes)
    if (minutes < a.first().start) return Phase.NotStarted(a.first())
    val nx = a.firstOrNull { minutes < it.start }
    return if (nx != null) Phase.Break(nx, nx.start - minutes) else Phase.Finished
}

/** Доля пройденного учебного дня от 0 до 1 или null, если сейчас вне уроков. */
fun dayProgress(plan: DayPlan, minutes: Int): Float? {
    if (plan.activeCount == 0) return null
    val a = plan.first
    val z = plan.last
    return if (minutes in a..z && z > a) (minutes - a).toFloat() / (z - a) else null
}

/**
 * Единая точка расчёта дня: расписание недели + правки на дату (отмена) + настройки времени.
 * Все экраны берут время отсюда, поэтому расхождений между карточками, hero и календарём быть не может.
 */
fun planFor(date: LocalDate, schedule: List<List<Period>>, edits: Map<String, Edit>, cfg: TimingConfig): DayPlan {
    val wd = date.dayOfWeek.value - 1
    val periods = schedule.getOrNull(wd).orEmpty()
    return planDay(periods, { edits[ekey(date, it.id)]?.cancel == true }, cfg, wd)
}
