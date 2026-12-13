package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import java.time.DayOfWeek
import java.time.LocalDate

/** Период дат: каникулы, праздник, четверть. [to] включительно. */
@Immutable
class Span(val from: LocalDate, val to: LocalDate, val title: String, val note: String = "") {
    fun has(d: LocalDate) = !d.isBefore(from) && !d.isAfter(to)
}

/** Границы учебного года, которые показывает календарь (общие для всех стран). */
val YEAR_START: LocalDate = LocalDate.of(2026, 9, 1)
val YEAR_END: LocalDate = LocalDate.of(2027, 8, 31)

enum class Kind { SCHOOL, WEEKEND, OFF, VACATION, OUT }

@Immutable
class DayInfo(val kind: Kind, val title: String, val note: String)

/**
 * Календарь одного региона: государственные и региональные выходные, каникулы, четверти.
 * [offDays] упорядочены по приоритету: региональные выходные стоят раньше общегосударственных.
 */
@Immutable
class CalendarData(
    val regionId: String,
    val regionName: String,
    val countryName: String,
    val offDays: List<Span>,
    val vacations: List<Span>,
    val quarters: List<Span>,
    /** Откуда взяты каникулы: показывается в календаре. */
    val schoolNote: String,
    /** Насколько полон список праздников. Пустая строка, если сверено с официальными актами. */
    val holidayNote: String
) {
    val title: String get() = if (regionName == countryName) countryName else "$regionName, $countryName"
}

/**
 * Что за день: учебный, выходной, праздник, каникулы. Приоритет: праздник (региональный выше общего), каникулы, суббота и воскресенье.
 * Один и тот же код работает для любой страны и региона, различаются только данные.
 */
fun dayInfo(day: LocalDate, cal: CalendarData): DayInfo {
    if (day.isBefore(YEAR_START) || day.isAfter(YEAR_END)) return DayInfo(Kind.OUT, "Вне учебного года", "")
    val off = cal.offDays.firstOrNull { it.has(day) }
    if (off != null) return DayInfo(Kind.OFF, off.title, off.note)
    val vac = cal.vacations.firstOrNull { it.has(day) }
    if (vac != null) return DayInfo(Kind.VACATION, vac.title, vac.note)
    val w = day.dayOfWeek
    if (w == DayOfWeek.SATURDAY) return DayInfo(Kind.WEEKEND, "Суббота", "Выходной")
    if (w == DayOfWeek.SUNDAY) return DayInfo(Kind.WEEKEND, "Воскресенье", "Выходной")
    val q = cal.quarters.firstOrNull { it.has(day) }?.title ?: ""
    return DayInfo(Kind.SCHOOL, "Учебный день", q)
}

/** Ближайшие каникулы и выходные, начиная с [today], по порядку. */
fun upcomingBreaks(cal: CalendarData, today: LocalDate, limit: Int = 6): List<Span> =
    (cal.vacations + cal.offDays).filter { !it.to.isBefore(today) }.sortedBy { it.from }.take(limit)
