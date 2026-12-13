package com.xexqq.diary.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WidgetModelTest {
    private val cal = calendarFor("ru-moscow")
    private val sched = DEFAULT_SCHEDULE
    private val timing = TimingConfig()
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun min(h: Int, m: Int) = h * 60 + m

    // четверг 12 ноября 2026: обычный учебный день, 7 уроков с 08:30
    private val thu = d(2026, 11, 12)

    @Test
    fun todayDuringLessonMarksNowAndDone() {
        val m = todayModel(thu, min(9, 30), sched, emptyMap(), timing, cal)
        assertEquals("Сегодня", m.title)
        assertEquals(7, m.rows.size)
        assertEquals(RowState.DONE, m.rows[0].state)
        assertEquals(RowState.NOW, m.rows[1].state)
        assertEquals(RowState.NORMAL, m.rows[2].state)
        assertTrue(m.subtitle.contains("Идёт урок"))
        assertEquals("08:30–09:15", m.rows[0].time)
    }

    @Test
    fun todayBeforeSchoolAndOnBreak() {
        assertTrue(todayModel(thu, min(7, 0), sched, emptyMap(), timing, cal).subtitle.contains("Первый урок в 08:30"))
        val br = todayModel(thu, min(9, 18), sched, emptyMap(), timing, cal)
        assertTrue(br.subtitle.contains("Перемена"))
        assertEquals(RowState.DONE, br.rows[0].state)
    }

    @Test
    fun afterLastLessonShowsTomorrow() {
        val m = todayModel(thu, min(18, 0), sched, emptyMap(), timing, cal)
        assertEquals("Завтра", m.title)
        assertTrue(m.subtitle.contains("Уроки на сегодня закончились"))
        assertTrue(m.rows.all { it.state == RowState.NORMAL })
    }

    @Test
    fun weekendAndVacationShowNextStudyDay() {
        val sat = todayModel(d(2026, 11, 14), min(12, 0), sched, emptyMap(), timing, cal)
        assertEquals("Понедельник", sat.title)
        // каникулы: 28 октября 2026 среда, ближайший учебный день 5 ноября (4 ноября праздник)
        val vac = todayModel(d(2026, 10, 28), min(12, 0), sched, emptyMap(), timing, cal)
        assertEquals(d(2026, 11, 5).dayOfMonth.toString(), vac.subtitle.substringBefore(' '))
        assertTrue(vac.subtitle.contains("осенние каникулы"))
    }

    @Test
    fun cancelledFirstLessonShiftsTimesAndMarksRow() {
        val edits = mapOf(ekey(thu, sched[3][0].id) to Edit(cancel = true))
        val m = todayModel(thu, min(7, 0), sched, edits, timing, cal)
        assertEquals(RowState.CANCELLED, m.rows[0].state)
        assertEquals("отмена", m.rows[0].time)
        assertEquals("08:30–09:15", m.rows[1].time)
        assertTrue(m.subtitle.contains("Первый урок в 08:30"))
    }

    @Test
    fun replacementNameIsShown() {
        val edits = mapOf(ekey(thu, sched[3][1].id) to Edit(subject = "Физика"))
        assertEquals("Физика", todayModel(thu, min(7, 0), sched, edits, timing, cal).rows[1].name)
    }

    @Test
    fun noStudyDaysAtAllGivesMessage() {
        // конец августа: дальше нет учебных дней в расчётном окне
        val m = todayModel(d(2027, 8, 20), min(10, 0), sched, emptyMap(), timing, cal)
        assertTrue(m.rows.isEmpty())
        assertTrue(m.message.isNotEmpty())
    }

    @Test
    fun nextLessonPhases() {
        val during = nextModel(thu, min(9, 0), sched, emptyMap(), timing, cal)
        assertEquals("Идёт урок", during.kicker)
        assertEquals(sched[3][0].lesson.name, during.title)
        assertNotNull(during.progress)
        assertTrue(during.progress!! > 0.6f && during.progress!! < 0.7f)
        val br = nextModel(thu, min(9, 18), sched, emptyMap(), timing, cal)
        assertEquals("Перемена", br.kicker)
        assertEquals(sched[3][1].lesson.name, br.title)
        assertNull(br.progress)
        assertEquals("Первый урок", nextModel(thu, min(6, 0), sched, emptyMap(), timing, cal).kicker)
    }

    @Test
    fun nextLessonAfterSchoolPointsToTomorrow() {
        val m = nextModel(thu, min(17, 0), sched, emptyMap(), timing, cal)
        assertTrue(m.kicker.startsWith("Завтра"))
        assertEquals(sched[4][0].lesson.name, m.title)
        assertTrue(m.sub.startsWith("в 08:30"))
        // в пятницу после уроков показываем понедельник
        assertTrue(nextModel(d(2026, 11, 13), min(17, 0), sched, emptyMap(), timing, cal).kicker.startsWith("Понедельник"))
    }

    @Test
    fun tasksAreSortedFilteredAndLimited() {
        val e = mapOf(
            ekey(thu, sched[3][2].id) to Edit(hw = "стр. 5"),
            ekey(thu, sched[3][1].id) to Edit(hw = "задача\n7"),
            ekey(thu.plusDays(1), sched[4][0].id) to Edit(hw = "завтра"),
            ekey(thu.plusDays(20), sched[3][0].id) to Edit(hw = "далеко"),
            ekey(thu, sched[3][3].id) to Edit(hw = "готово", done = true),
            ekey(thu.minusDays(7), sched[3][0].id) to Edit(hw = "старое"),
            ekey(thu, sched[3][4].id) to Edit(note = "без задания")
        )
        val m = tasksModel(thu, sched, e, 3)
        assertEquals(4, m.total)
        assertEquals(3, m.lines.size)
        assertEquals(listOf("Сегодня", "Сегодня", "Завтра"), m.lines.map { it.when_ })
        assertEquals("задача 7", m.lines[0].text)
        assertEquals(sched[3][1].lesson.name, m.lines[0].subject)
        assertFalse(m.lines.any { it.text == "готово" || it.text == "старое" })
    }

    @Test
    fun deletedLessonTasksStayVisible() {
        val e = mapOf("${thu}#gone" to Edit(hw = "осталось", subject = "Химия"))
        assertEquals("Химия", tasksModel(thu, sched, e, 5).lines.single().subject)
        assertEquals("Урок удалён", tasksModel(thu, sched, mapOf("${thu}#gone" to Edit(hw = "x")), 5).lines.single().subject)
    }

    @Test
    fun weekModelCountsLessonsAndMarksHolidays() {
        val w = weekModel(thu, sched, emptyMap(), timing, cal)
        assertEquals(5, w.size)
        assertEquals(listOf("Пн", "Вт", "Ср", "Чт", "Пт"), w.map { it.short })
        assertTrue(w[3].today)
        assertEquals(7, w[3].count)
        assertEquals("08:30", w[3].first)
        // неделя с каникулами и праздником
        val v = weekModel(d(2026, 11, 2), sched, emptyMap(), timing, cal)
        assertEquals("каникулы", v[0].label)
        assertEquals("выходной", v[2].label)
    }

    @Test
    fun weekModelOnWeekendShowsNextWeek() {
        val w = weekModel(d(2026, 11, 14), sched, emptyMap(), timing, cal)
        assertEquals(16, w[0].dayNum)
        assertFalse(w.any { it.today })
    }

    @Test
    fun cancelledWholeDayIsLabelled() {
        val e = sched[3].associate { ekey(thu, it.id) to Edit(cancel = true) }
        val w = weekModel(thu, sched, e, timing, cal)
        assertEquals("отмена", w[3].label)
        assertEquals(0, w[3].count)
    }

    @Test
    fun nextBoundaryIsLessonStartOrEnd() {
        val plan = planFor(thu, sched, emptyMap(), timing)
        assertEquals(min(8, 30), nextBoundary(plan, min(7, 0)))
        assertEquals(min(9, 15), nextBoundary(plan, min(8, 30)))
        assertEquals(min(9, 25), nextBoundary(plan, min(9, 15)))
        assertNull(nextBoundary(plan, min(23, 0)))
        assertNull(nextBoundary(null, 0))
    }

    @Test
    fun relativeNames() {
        assertEquals("Сегодня", relativeDayName(thu, thu))
        assertEquals("Завтра", relativeDayName(thu.plusDays(1), thu))
        assertEquals("Понедельник", relativeDayName(d(2026, 11, 16), thu))
        assertEquals("Суббота", relativeDayName(d(2026, 11, 14), d(2026, 11, 10)))
        assertEquals("5 мая", shortDate(d(2027, 5, 5)))
    }
}
