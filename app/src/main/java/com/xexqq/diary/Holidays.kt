package com.xexqq.diary

import androidx.compose.runtime.staticCompositionLocalOf
import com.xexqq.diary.core.CalendarData
import com.xexqq.diary.core.DEFAULT_REGION
import com.xexqq.diary.core.calendarFor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Календарь выбранного региона (каникулы, выходные, четверти). Сами данные и логика лежат в core/Regions.kt и core/Calendar.kt,
 * здесь только передача вниз по дереву интерфейса и форматирование дат.
 */
val LocalCal = staticCompositionLocalOf<CalendarData> { calendarFor(DEFAULT_REGION) }

val RU: Locale = Locale.forLanguageTag("ru")
val FULL_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", RU)

fun dateLabel(d: LocalDate) = d.format(FULL_DAY).replaceFirstChar { it.uppercase() }

private val MON = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

fun dm(d: LocalDate) = "${d.dayOfMonth} ${MON[d.monthValue - 1]}"

fun rng(a: LocalDate, b: LocalDate) = if (a == b) dm(a) else "${dm(a)} – ${dm(b)}"
