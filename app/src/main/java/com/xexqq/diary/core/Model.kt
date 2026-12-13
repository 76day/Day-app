package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import java.time.LocalDate

/** Урок как предмет: название, кабинет, учитель. */
@Immutable
data class Lesson(val name: String, val room: String, val teacher: String = "")

/**
 * Урок в недельном шаблоне. [id] стабилен при перестановках и редактировании:
 * к нему привязаны правки на конкретные даты (см. [ekey]).
 */
@Immutable
data class Period(val id: String, val lesson: Lesson)

/** Правка конкретного урока на конкретную дату: отмена, замена, задание, заметка. */
@Immutable
data class Edit(
    val cancel: Boolean = false,
    val subject: String = "",
    val teacher: String = "",
    val room: String = "",
    val hw: String = "",
    val done: Boolean = false,
    val note: String = ""
) {
    val empty: Boolean
        get() = !cancel && subject.isEmpty() && teacher.isEmpty() && room.isEmpty() && hw.isEmpty() && note.isEmpty()
}

val DAYS = listOf("Понедельник", "Вторник", "Среда", "Четверг", "Пятница")
val SHORT = listOf("Пн", "Вт", "Ср", "Чт", "Пт")

val TEACHERS: Map<String, String> = mapOf(
    "География" to "Анна Николаевна",
    "История" to "Дмитрий Владимирович",
    "Алгебра" to "Екатерина Дмитриевна",
    "Русский язык" to "Наталья Борисовна",
    "Физика" to "Татьяна Леонидовна",
    "Труд (технология)" to "Татьяна Алексеевна",
    "Физическая культура" to "Денис Вячеславович",
    "Биология" to "Анна Игоревна",
    "Ин.яз. (англ.)" to "Анастасия Юрьевна",
    "Математика" to "Екатерина Дмитриевна",
    "Химия" to "Наталья Николаевна",
    "Информатика" to "Ирина Тодосевна",
    "Геометрия" to "Екатерина Дмитриевна",
    "Вероятность и статистика" to "Екатерина Дмитриевна",
    "Литература" to "Наталья Борисовна",
    "ОБЗР" to "Дмитрий Владимирович",
    "Музыка" to "Мария Анатольевна"
)

private fun l(name: String, room: String = "") = Lesson(name, room, TEACHERS[name] ?: "")

private val DEFAULT_LESSONS: List<List<Lesson>> = listOf(
    listOf(
        l("Разговоры о важном", "207"), l("География", "204"), l("История", "107"),
        l("Алгебра", "207"), l("Русский язык", "111"), l("Физика", "207"), l("Труд (технология)", "102")
    ),
    listOf(
        l("Физическая культура", "207"), l("Алгебра", "207"), l("История", "107"),
        l("Русский язык", "103"), l("Биология", "103"), l("Ин.яз. (англ.)", "207/118"), l("Математика")
    ),
    listOf(
        l("Химия", "111"), l("Ин.яз. (англ.)", "205/117"), l("Информатика", "205/117"),
        l("Физика", "207"), l("Геометрия", "216"), l("Вероятность и статистика", "104"), l("Русский язык")
    ),
    listOf(
        l("Химия", "111"), l("Алгебра", "207"), l("Биология", "207"),
        l("География", "207"), l("Литература", "207"), l("История", "207"), l("Разговоры о важном 2")
    ),
    listOf(
        l("Геометрия", "204"), l("ОБЗР", "ОБЗР"), l("Ин.яз. (англ.)"),
        l("Биология", "103"), l("Музыка", "104"), l("Литература", "103"), l("Физическая культура")
    )
)

/** Идентификатор урока из зашитого в v4 расписания: день недели 0..4 и позиция. */
fun defaultPeriodId(weekday: Int, index: Int) = "d${weekday}p$index"

/** Расписание по умолчанию — ровно то, что было зашито в приложение до версии 5.0. */
val DEFAULT_SCHEDULE: List<List<Period>> = DEFAULT_LESSONS.mapIndexed { w, day ->
    day.mapIndexed { i, ls -> Period(defaultPeriodId(w, i), ls) }
}

const val MAX_LESSONS_PER_DAY = 12

fun newPeriodId(): String = "u" + java.util.UUID.randomUUID().toString().replace("-", "").take(10)

/** Ключ правки: дата и id урока. */
fun ekey(d: LocalDate, periodId: String) = "$d#$periodId"

/** Разбор ключа правки. Старые ключи вида «дата:индекс» тоже понимаем, id тогда null. */
@Immutable
class EditKey(val date: LocalDate, val periodId: String?, val legacyIndex: Int?)

fun parseEkey(k: String): EditKey? {
    val h = k.indexOf('#')
    if (h > 0) {
        val d = runCatching { LocalDate.parse(k.substring(0, h)) }.getOrNull() ?: return null
        val id = k.substring(h + 1)
        return if (id.isEmpty()) null else EditKey(d, id, null)
    }
    val c = k.indexOf(':')
    if (c > 0) {
        val d = runCatching { LocalDate.parse(k.substring(0, c)) }.getOrNull() ?: return null
        val i = k.substring(c + 1).toIntOrNull() ?: return null
        return EditKey(d, null, i)
    }
    return null
}

/**
 * Переносит правки из формата v4 (ключ «дата:номер урока») в формат v5 (ключ «дата#id урока»).
 * Правки в v4 делались поверх зашитого расписания, поэтому номер урока однозначно превращается
 * в id урока из [DEFAULT_SCHEDULE]. Ничего не теряется: правка, которой нет места в расписании
 * (например, на выходной), сохраняется под ключом «дата#x<номер>».
 */
fun migrateEditKeys(src: Map<String, Edit>): Map<String, Edit> {
    val out = LinkedHashMap<String, Edit>()
    val legacy = ArrayList<Pair<String, Edit>>()
    for ((k, v) in src) if (k.indexOf('#') > 0) out[k] = v else legacy.add(k to v)
    for ((k, v) in legacy) {
        val p = parseEkey(k)
        if (p == null || p.legacyIndex == null) {
            out[k] = v
            continue
        }
        val wd = p.date.dayOfWeek.value - 1
        val id = DEFAULT_SCHEDULE.getOrNull(wd)?.getOrNull(p.legacyIndex)?.id ?: "x${p.legacyIndex}"
        out.putIfAbsent("${p.date}#$id", v)
    }
    return out
}

/** Урок с учётом правки. */
fun effective(base: Lesson, e: Edit?): Lesson {
    if (e == null) return base
    val name = e.subject.ifEmpty { base.name }
    val teacher = when {
        e.teacher.isNotEmpty() -> e.teacher
        e.subject.isNotEmpty() && e.subject != base.name -> TEACHERS[e.subject] ?: ""
        else -> base.teacher
    }
    return Lesson(name, e.room.ifEmpty { base.room }, teacher)
}

fun room(r: String) = when {
    r.isEmpty() -> ""
    r[0].isDigit() -> "каб. $r"
    else -> r
}

fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)

/** Копия расписания с правкой одного дня; остальные дни не затрагиваются. */
fun List<List<Period>>.withDay(day: Int, periods: List<Period>): List<List<Period>> =
    mapIndexed { i, d -> if (i == day) periods else d }

/** Перенос урока внутри дня (drag&drop). Индексы вне диапазона игнорируются. */
fun List<Period>.moved(from: Int, to: Int): List<Period> {
    if (from !in indices || to !in indices || from == to) return this
    val m = toMutableList()
    m.add(to, m.removeAt(from))
    return m
}

/** Перенос урока между днями. Возвращает null, если в целевом дне уже максимум уроков. */
fun List<List<Period>>.movedAcross(fromDay: Int, from: Int, toDay: Int, to: Int): List<List<Period>>? {
    if (fromDay == toDay) return withDay(fromDay, this[fromDay].moved(from, to.coerceIn(0, this[fromDay].lastIndex)))
    val src = getOrNull(fromDay) ?: return null
    val dst = getOrNull(toDay) ?: return null
    if (from !in src.indices || dst.size >= MAX_LESSONS_PER_DAY) return null
    val item = src[from]
    val ns = src.toMutableList().also { it.removeAt(from) }
    val nd = dst.toMutableList().also { it.add(to.coerceIn(0, dst.size), item) }
    return withDay(fromDay, ns).withDay(toDay, nd)
}
