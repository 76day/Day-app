package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import java.time.LocalDate

/**
 * Что показывают виджеты. Вся логика здесь, без Android: виджет только рисует готовые модели,
 * поэтому его поведение (какой день показать, что считать «сейчас») проверяется тестами.
 */
enum class RowState { NORMAL, NOW, DONE, CANCELLED }

@Immutable
data class LessonRow(val number: Int, val name: String, val time: String, val room: String, val state: RowState)

@Immutable
data class TodayModel(val title: String, val subtitle: String, val rows: List<LessonRow>, val message: String)

@Immutable
data class NextModel(val kicker: String, val title: String, val sub: String, val progress: Float?)

@Immutable
data class TaskLine(val date: LocalDate, val when_: String, val subject: String, val text: String)

@Immutable
data class TasksModel(val lines: List<TaskLine>, val total: Int)

@Immutable
data class WeekDay(val short: String, val dayNum: Int, val today: Boolean, val kind: Kind, val label: String, val count: Int, val first: String)

private val MONTHS_SHORT = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

fun shortDate(d: LocalDate) = "${d.dayOfMonth} ${MONTHS_SHORT[d.monthValue - 1]}"

/** «Сегодня», «Завтра» или название дня недели. */
fun relativeDayName(target: LocalDate, today: LocalDate): String = when {
    target == today -> "Сегодня"
    target == today.plusDays(1) -> "Завтра"
    else -> (DAYS.getOrNull(target.dayOfWeek.value - 1) ?: if (target.dayOfWeek.value == 6) "Суббота" else "Воскресенье")
}

private fun dayPlanIfSchool(date: LocalDate, schedule: List<List<Period>>, edits: Map<String, Edit>, timing: TimingConfig, cal: CalendarData): DayPlan? =
    if (dayInfo(date, cal).kind == Kind.SCHOOL) planFor(date, schedule, edits, timing) else null

/** Ближайший день, начиная с [from], в который есть хотя бы один действующий урок. Ищем не дальше [maxDays] вперёд. */
fun nextStudyDay(
    from: LocalDate, schedule: List<List<Period>>, edits: Map<String, Edit>, timing: TimingConfig, cal: CalendarData, maxDays: Int = 21
): Pair<LocalDate, DayPlan>? {
    for (i in 0..maxDays) {
        val d = from.plusDays(i.toLong())
        val p = dayPlanIfSchool(d, schedule, edits, timing, cal)
        if (p != null && p.activeCount > 0) return d to p
    }
    return null
}

private fun nameOf(date: LocalDate, s: Slot, edits: Map<String, Edit>) = effective(s.period.lesson, edits[ekey(date, s.period.id)])

private fun roomText(l: Lesson) = if (l.room.isEmpty()) "" else room(l.room)

fun todayModel(
    today: LocalDate, minutes: Int, schedule: List<List<Period>>, edits: Map<String, Edit>, timing: TimingConfig, cal: CalendarData
): TodayModel {
    val info = dayInfo(today, cal)
    val tp = dayPlanIfSchool(today, schedule, edits, timing, cal)
    val phase = if (tp != null && tp.activeCount > 0) phaseAt(tp, minutes) else null
    val showToday = tp != null && tp.activeCount > 0 && phase != Phase.Finished
    val target: Pair<LocalDate, DayPlan>? = if (showToday) today to tp!! else nextStudyDay(today.plusDays(1), schedule, edits, timing, cal)
    if (target == null) {
        return TodayModel("Сегодня", shortDate(today), emptyList(), info.title)
    }
    val (date, plan) = target
    val why = when {
        showToday -> when (phase) {
            is Phase.InLesson -> "Идёт урок, ещё ${phase.minutesLeft} мин"
            is Phase.Break -> "Перемена, до урока ${phase.minutesTo} мин"
            is Phase.NotStarted -> "Первый урок в ${fmt(phase.first.start)}"
            else -> ""
        }
        info.kind != Kind.SCHOOL -> "Сегодня: ${info.title.lowercase()}"
        tp != null && tp.activeCount == 0 && tp.slots.isNotEmpty() -> "Сегодня все уроки отменены"
        phase == Phase.Finished -> "Уроки на сегодня закончились"
        else -> ""
    }
    val rows = plan.slots.map { s ->
        val l = nameOf(date, s, edits)
        val state = when {
            !s.active -> RowState.CANCELLED
            date == today && minutes >= s.start && minutes < s.end -> RowState.NOW
            date == today && minutes >= s.end -> RowState.DONE
            else -> RowState.NORMAL
        }
        LessonRow(s.index + 1, l.name, if (s.active) "${fmt(s.start)}–${fmt(s.end)}" else "отмена", roomText(l), state)
    }
    val head = shortDate(date) + if (why.isNotEmpty()) " · $why" else ""
    return TodayModel(relativeDayName(date, today), head, rows, "")
}

fun nextModel(
    today: LocalDate, minutes: Int, schedule: List<List<Period>>, edits: Map<String, Edit>, timing: TimingConfig, cal: CalendarData
): NextModel {
    val info = dayInfo(today, cal)
    val tp = dayPlanIfSchool(today, schedule, edits, timing, cal)
    if (tp != null && tp.activeCount > 0) {
        when (val ph = phaseAt(tp, minutes)) {
            is Phase.InLesson -> {
                val l = nameOf(today, ph.cur, edits)
                val len = (ph.cur.end - ph.cur.start).coerceAtLeast(1)
                return NextModel(
                    "Идёт урок", l.name,
                    listOf("до ${fmt(ph.cur.end)}", roomText(l)).filter { it.isNotEmpty() }.joinToString(", "),
                    ((minutes - ph.cur.start).toFloat() / len).coerceIn(0f, 1f)
                )
            }
            is Phase.Break -> {
                val l = nameOf(today, ph.next, edits)
                return NextModel(
                    "Перемена", l.name,
                    listOf("через ${ph.minutesTo} мин, в ${fmt(ph.next.start)}", roomText(l)).filter { it.isNotEmpty() }.joinToString(", "), null
                )
            }
            is Phase.NotStarted -> {
                val l = nameOf(today, ph.first, edits)
                return NextModel(
                    "Первый урок", l.name,
                    listOf("в ${fmt(ph.first.start)}", roomText(l)).filter { it.isNotEmpty() }.joinToString(", "), null
                )
            }
            else -> {}
        }
    }
    val nxt = nextStudyDay(today.plusDays(1), schedule, edits, timing, cal)
    if (nxt != null) {
        val (d, p) = nxt
        val first = p.active.first()
        val l = nameOf(d, first, edits)
        return NextModel(
            relativeDayName(d, today) + ", первый урок", l.name,
            listOf("в ${fmt(first.start)}", roomText(l)).filter { it.isNotEmpty() }.joinToString(", "), null
        )
    }
    return NextModel("Уроков нет", info.title, "", null)
}

fun tasksModel(today: LocalDate, schedule: List<List<Period>>, edits: Map<String, Edit>, limit: Int): TasksModel {
    class Raw(val date: LocalDate, val order: Int, val subject: String, val text: String)
    val all = ArrayList<Raw>()
    for ((k, e) in edits) {
        if (e.hw.isBlank() || e.done) continue
        val pk = parseEkey(k) ?: continue
        if (pk.date.isBefore(today)) continue
        val day = schedule.getOrNull(pk.date.dayOfWeek.value - 1).orEmpty()
        val idx = if (pk.periodId != null) day.indexOfFirst { it.id == pk.periodId } else -1
        val subject = if (idx >= 0) effective(day[idx].lesson, e).name else e.subject.ifEmpty { "Урок удалён" }
        all.add(Raw(pk.date, if (idx >= 0) idx else 99, subject, e.hw.trim().replace(Regex("\\s+"), " ")))
    }
    all.sortWith(compareBy<Raw>({ it.date }, { it.order }))
    return TasksModel(
        all.take(limit).map { r ->
            val whenText = when (r.date) {
                today -> "Сегодня"
                today.plusDays(1) -> "Завтра"
                else -> shortDate(r.date)
            }
            TaskLine(r.date, whenText, r.subject, r.text)
        },
        all.size
    )
}

fun weekModel(today: LocalDate, schedule: List<List<Period>>, edits: Map<String, Edit>, timing: TimingConfig, cal: CalendarData): List<WeekDay> {
    var monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    // в субботу и воскресенье показываем следующую неделю
    if (today.dayOfWeek.value >= 6) monday = monday.plusWeeks(1)
    return (0 until 5).map { i ->
        val d = monday.plusDays(i.toLong())
        val info = dayInfo(d, cal)
        if (info.kind == Kind.SCHOOL) {
            val plan = planFor(d, schedule, edits, timing)
            when {
                plan.slots.isEmpty() -> WeekDay(SHORT[i], d.dayOfMonth, d == today, info.kind, "нет уроков", 0, "")
                plan.activeCount == 0 -> WeekDay(SHORT[i], d.dayOfMonth, d == today, info.kind, "отмена", 0, "")
                else -> WeekDay(SHORT[i], d.dayOfMonth, d == today, info.kind, "", plan.activeCount, fmt(plan.first))
            }
        } else {
            val label = when (info.kind) {
                Kind.VACATION -> "каникулы"
                Kind.OFF -> "выходной"
                else -> "—"
            }
            WeekDay(SHORT[i], d.dayOfMonth, d == today, info.kind, label, 0, "")
        }
    }
}

/**
 * Ближайшая минута сегодняшнего дня, когда содержимое виджета меняется: начало или конец урока. null, если больше нет.
 * По ней ставится точное обновление виджета.
 */
fun nextBoundary(plan: DayPlan?, minutes: Int): Int? {
    if (plan == null) return null
    return plan.active.flatMap { listOf(it.start, it.end) }.filter { it > minutes }.minOrNull()
}
