package com.xexqq.diary.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TimingTest {
    private val monday = DEFAULT_SCHEDULE[0]

    /** Формула из версии 4: slot(i, len) = START + i*len + сумма первых i перемен. */
    private fun legacySlot(i: Int, len: Int): Pair<Int, Int> {
        val s = DEFAULT_START + i * len + DEFAULT_BREAKS.take(i).sum()
        return s to s + len
    }

    @Test
    fun withoutCancellationsMatchesLegacyFormula() {
        for (len in listOf(10, 30, 40, 45)) {
            val plan = planDay(monday, { false }, TimingConfig(len = len), 0)
            for (i in monday.indices) {
                val (s, e) = legacySlot(i, len)
                assertEquals("start $i len $len", s, plan.slots[i].start)
                assertEquals("end $i len $len", e, plan.slots[i].end)
            }
        }
    }

    @Test
    fun cancelFirstShiftsEverythingAndDayStartsWithSecond() {
        val plan = planDay(monday, { it.id == monday[0].id }, TimingConfig(), 0)
        assertEquals(false, plan.slots[0].active)
        assertEquals(-1, plan.slots[0].start)
        assertEquals(DEFAULT_START, plan.slots[1].start)
        assertEquals(DEFAULT_START, plan.first)
        assertEquals(6, plan.activeCount)
        // между 2-м и 3-м уроками теперь первая перемена (10), а не 10 по счёту исходных
        assertEquals(plan.slots[1].end + 10, plan.slots[2].start)
    }

    @Test
    fun cancelMiddleLessonRemovesItsTimeAndClosesTheGap() {
        val without = planDay(monday, { false }, TimingConfig(), 0)
        val plan = planDay(monday, { it.id == monday[2].id }, TimingConfig(), 0)
        // четвёртый урок теперь начинается раньше, чем начинался бы без отмены третьего
        assertTrue(plan.slots[3].start < without.slots[3].start)
        // первые два урока не сдвинулись
        assertEquals(without.slots[0].start, plan.slots[0].start)
        assertEquals(without.slots[1].start, plan.slots[1].start)
        // четвёртый урок занял место третьего во времени: после 2-го идёт перемена breaks[1]=10
        assertEquals(plan.slots[1].end + 10, plan.slots[3].start)
        assertEquals(false, plan.slots[2].active)
        // день закончился раньше: ушло 45 минут урока и одна перемена
        assertTrue(plan.last < without.last)
    }

    @Test
    fun cancelAndRestoreIsExactlyReversible() {
        val a = planDay(monday, { false }, TimingConfig(), 0)
        val b = planDay(monday, { it.id == monday[3].id }, TimingConfig(), 0)
        val c = planDay(monday, { false }, TimingConfig(), 0)
        assertTrue(a.slots.map { it.start } != b.slots.map { it.start })
        assertEquals(a.slots.map { it.start }, c.slots.map { it.start })
    }

    @Test
    fun allCancelledGivesNoLessons() {
        val plan = planDay(monday, { true }, TimingConfig(), 0)
        assertEquals(0, plan.activeCount)
        assertEquals(Phase.NoLessons, phaseAt(plan, 600))
        assertEquals(null, dayProgress(plan, 600))
    }

    @Test
    fun emptyDayIsSafe() {
        val plan = planDay(emptyList(), { false }, TimingConfig(), 2)
        assertEquals(0, plan.slots.size)
        assertEquals(Phase.NoLessons, phaseAt(plan, 600))
    }

    @Test
    fun dayStartOverrideAndGlobalStart() {
        val cfg = TimingConfig(start = 9 * 60, dayStart = mapOf(1 to 8 * 60))
        assertEquals(9 * 60, planDay(monday, { false }, cfg, 0).first)
        assertEquals(8 * 60, planDay(monday, { false }, cfg, 1).first)
    }

    @Test
    fun customBreaksAndFallbackToLastValue() {
        val cfg = TimingConfig(len = 40, start = 480, breaks = listOf(5, 15))
        val plan = planDay(monday, { false }, cfg, 0)
        assertEquals(480, plan.slots[0].start)
        assertEquals(480 + 40 + 5, plan.slots[1].start)
        assertEquals(480 + 40 + 5 + 40 + 15, plan.slots[2].start)
        // третья и далее перемены: последнее значение (15)
        assertEquals(plan.slots[2].end + 15, plan.slots[3].start)
    }

    @Test
    fun phases() {
        val plan = planDay(monday, { false }, TimingConfig(), 0)
        val s0 = plan.slots[0]
        val s1 = plan.slots[1]
        assertTrue(phaseAt(plan, s0.start - 1) is Phase.NotStarted)
        val inL = phaseAt(plan, s0.start + 5) as Phase.InLesson
        assertEquals(s0.index, inL.cur.index)
        assertEquals(s1.index, inL.next?.index)
        assertEquals(40, inL.minutesLeft)
        val br = phaseAt(plan, s0.end + 3) as Phase.Break
        assertEquals(s1.index, br.next.index)
        assertEquals(7, br.minutesTo)
        assertEquals(Phase.Finished, phaseAt(plan, plan.last))
        val last = phaseAt(plan, plan.last - 1) as Phase.InLesson
        assertEquals(null, last.next)
    }

    @Test
    fun cancelledLessonIsNeverCurrent() {
        val plan = planDay(monday, { it.id == monday[0].id }, TimingConfig(), 0)
        // в 08:30 по старому расписанию шёл бы 1-й урок, теперь идёт 2-й
        val p = phaseAt(plan, DEFAULT_START + 1) as Phase.InLesson
        assertEquals(1, p.cur.index)
    }

    @Test
    fun progressIsBetweenZeroAndOne() {
        val plan = planDay(monday, { false }, TimingConfig(), 0)
        assertEquals(null, dayProgress(plan, plan.first - 1))
        assertEquals(0f, dayProgress(plan, plan.first))
        val mid = dayProgress(plan, (plan.first + plan.last) / 2)!!
        assertTrue(mid > 0.45f && mid < 0.55f)
    }

    @Test
    fun sanitizedClampsValues() {
        val c = TimingConfig(len = 500, start = -5, breaks = listOf(-1, 999), dayStart = mapOf(9 to 100, 2 to 5000)).sanitized()
        assertEquals(TimingConfig.MAX_LEN, c.len)
        assertEquals(0, c.start)
        assertEquals(listOf(0, TimingConfig.MAX_BREAK), c.breaks)
        assertEquals(setOf(2), c.dayStart.keys)
        assertEquals(23 * 60 + 59, c.dayStart[2])
    }
}

class PlanForTest {
    private val thursday = LocalDate.of(2026, 11, 12)

    @Test
    fun cancelEditShiftsAndRemovingEditRestores() {
        val cfg = TimingConfig()
        val base = planFor(thursday, DEFAULT_SCHEDULE, emptyMap(), cfg)
        assertEquals(7, base.activeCount)
        assertEquals(DEFAULT_START, base.first)
        val first = DEFAULT_SCHEDULE[3][0]
        val cancelled = planFor(thursday, DEFAULT_SCHEDULE, mapOf(ekey(thursday, first.id) to Edit(cancel = true)), cfg)
        assertEquals(6, cancelled.activeCount)
        assertEquals(DEFAULT_START, cancelled.first)
        assertEquals(DEFAULT_SCHEDULE[3][1].id, cancelled.active.first().period.id)
        val restored = planFor(thursday, DEFAULT_SCHEDULE, emptyMap(), cfg)
        assertEquals(base.slots.map { it.start }, restored.slots.map { it.start })
    }

    @Test
    fun editOnAnotherDateOrNonCancelEditDoesNotAffectTiming() {
        val cfg = TimingConfig()
        val base = planFor(thursday, DEFAULT_SCHEDULE, emptyMap(), cfg)
        val id = DEFAULT_SCHEDULE[3][2].id
        val other = planFor(thursday, DEFAULT_SCHEDULE, mapOf(ekey(thursday.plusDays(7), id) to Edit(cancel = true)), cfg)
        val hw = planFor(thursday, DEFAULT_SCHEDULE, mapOf(ekey(thursday, id) to Edit(hw = "x", subject = "Физика")), cfg)
        assertEquals(base.slots.map { it.start }, other.slots.map { it.start })
        assertEquals(base.slots.map { it.start }, hw.slots.map { it.start })
    }

    @Test
    fun weekendAndReorderedDay() {
        assertEquals(0, planFor(LocalDate.of(2026, 11, 14), DEFAULT_SCHEDULE, emptyMap(), TimingConfig()).slots.size)
        val reordered = DEFAULT_SCHEDULE.withDay(3, DEFAULT_SCHEDULE[3].moved(6, 0))
        val plan = planFor(thursday, reordered, emptyMap(), TimingConfig())
        assertEquals(DEFAULT_SCHEDULE[3][6].id, plan.slots[0].period.id)
        assertEquals(DEFAULT_START, plan.slots[0].start)
        // время идёт по позиции, а не по уроку: изменилась последовательность, но не сетка
        assertEquals(planFor(thursday, DEFAULT_SCHEDULE, emptyMap(), TimingConfig()).slots.map { it.start }, plan.slots.map { it.start })
    }

    @Test
    fun perWeekdayStartAppliesOnlyToThatDay() {
        val cfg = TimingConfig(dayStart = mapOf(3 to 9 * 60))
        assertEquals(9 * 60, planFor(thursday, DEFAULT_SCHEDULE, emptyMap(), cfg).first)
        assertEquals(DEFAULT_START, planFor(thursday.plusDays(1), DEFAULT_SCHEDULE, emptyMap(), cfg).first)
    }
}

class ModelTest {
    @Test
    fun defaultScheduleIsTheV4One() {
        assertEquals(5, DEFAULT_SCHEDULE.size)
        assertEquals(listOf(7, 7, 7, 7, 7), DEFAULT_SCHEDULE.map { it.size })
        assertEquals("Разговоры о важном", DEFAULT_SCHEDULE[0][0].lesson.name)
        assertEquals("207", DEFAULT_SCHEDULE[0][0].lesson.room)
        assertEquals("Физическая культура", DEFAULT_SCHEDULE[4][6].lesson.name)
        assertEquals("d3p6", DEFAULT_SCHEDULE[3][6].id)
        assertEquals(35, DEFAULT_SCHEDULE.flatten().map { it.id }.toSet().size)
    }

    @Test
    fun legacyEditKeysMigrateToPeriodIds() {
        val thursday = LocalDate.of(2026, 11, 12) // четверг
        val e = Edit(hw = "параграф 5", done = true)
        val out = migrateEditKeys(mapOf("2026-11-12:3" to e, "2026-11-13:0" to Edit(cancel = true)))
        assertEquals(e, out["2026-11-12#d3p3"])
        assertEquals(true, out["2026-11-13#d4p0"]?.cancel)
        assertEquals(2, out.size)
        assertEquals(DEFAULT_SCHEDULE[3][3].id, "d3p3")
        assertEquals(3, thursday.dayOfWeek.value - 1)
    }

    @Test
    fun migrationNeverLosesUnmappableEditsAndPrefersNewKeys() {
        val sat = migrateEditKeys(mapOf("2026-11-14:2" to Edit(hw = "x")))
        assertEquals(1, sat.size)
        assertEquals("x", sat["2026-11-14#x2"]?.hw)
        val both = migrateEditKeys(mapOf("2026-11-12:3" to Edit(hw = "old"), "2026-11-12#d3p3" to Edit(hw = "new")))
        assertEquals(1, both.size)
        assertEquals("new", both["2026-11-12#d3p3"]?.hw)
        assertEquals(mapOf("2026-11-12#d3p3" to Edit(hw = "a")), migrateEditKeys(mapOf("2026-11-12#d3p3" to Edit(hw = "a"))))
    }

    @Test
    fun parseKeys() {
        assertEquals("d1p2", parseEkey("2026-11-10#d1p2")?.periodId)
        assertEquals(2, parseEkey("2026-11-10:2")?.legacyIndex)
        assertEquals(null, parseEkey("garbage"))
        assertEquals(null, parseEkey("2026-13-40#a"))
        assertEquals(null, parseEkey("2026-11-10#"))
    }

    @Test
    fun editsStayWithLessonAfterReorder() {
        val day = DEFAULT_SCHEDULE[0]
        val moved = day.moved(0, 3)
        assertEquals(day[0].id, moved[3].id)
        assertEquals(day.size, moved.size)
        val key = ekey(LocalDate.of(2026, 11, 9), day[0].id)
        // правка привязана к id, а не к позиции: после переноса урок найдётся по тому же ключу
        assertEquals(day[0], moved.first { ekey(LocalDate.of(2026, 11, 9), it.id) == key })
    }

    @Test
    fun moveWithinDayAndAcrossDays() {
        val s = DEFAULT_SCHEDULE
        assertEquals(s[0], s[0].moved(2, 2))
        assertEquals(s[0], s[0].moved(-1, 2))
        assertEquals(s[0], s[0].moved(1, 99))
        val across = s.movedAcross(0, 0, 1, 7)!!
        assertEquals(6, across[0].size)
        assertEquals(8, across[1].size)
        assertEquals(s[0][0].id, across[1].last().id)
        assertEquals(35, across.flatten().size)
        val full = s.withDay(1, List(MAX_LESSONS_PER_DAY) { Period("f$it", Lesson("x", "")) })
        assertEquals(null, full.movedAcross(0, 0, 1, 0))
        assertEquals(null, s.movedAcross(0, 9, 1, 0))
    }

    @Test
    fun effectiveLessonAppliesReplacement() {
        val base = Lesson("История", "107", "Дмитрий Владимирович")
        assertEquals(base, effective(base, null))
        val r = effective(base, Edit(subject = "Физика"))
        assertEquals("Физика", r.name)
        assertEquals("Татьяна Леонидовна", r.teacher)
        assertEquals("107", r.room)
        assertEquals("200", effective(base, Edit(room = "200")).room)
    }
}
