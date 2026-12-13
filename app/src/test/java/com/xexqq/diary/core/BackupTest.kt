package com.xexqq.diary.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class BackupTest {
    private val timing = TimingConfig(len = 40, start = 9 * 60, breaks = listOf(5, 10, 15), dayStart = mapOf(2 to 10 * 60))

    private fun schedule() = DEFAULT_SCHEDULE.withDay(0, DEFAULT_SCHEDULE[0].moved(0, 3) + Period("u123", Lesson("Кружок", "1", "Иван")))

    private fun fails(text: String, part: String) {
        try {
            parseBackup(text)
            fail("ожидалась ошибка: $part")
        } catch (e: BackupException) {
            assertTrue("сообщение «${e.message}» должно содержать «$part»", e.message!!.contains(part))
        }
    }

    @Test
    fun roundTripKeepsScheduleAndTiming() {
        val p = parseBackup(exportBackup(schedule(), timing, "2026-12-04T10:00:00Z"))
        assertEquals(BACKUP_SCHEMA, p.schemaVersion)
        assertEquals(schedule(), p.schedule)
        assertEquals(timing, p.timing)
    }

    @Test
    fun exportContainsOnlyScheduleAndTiming() {
        val o = JSONObject(exportBackup(schedule(), timing, "x"))
        assertEquals(setOf("app", "schemaVersion", "exportedAt", "schedule", "timing"), o.keys().asSequence().toSet())
        val s = o.toString().lowercase()
        for (word in listOf("edits", "hw", "note", "theme", "glass", "accent", "apikey", "api_key", "wallpaper", "custom", "fontscale")) {
            assertFalse("в файле не должно быть «$word»", s.contains(word))
        }
        // уроки несут только предмет, учителя и кабинет
        val lesson = o.getJSONObject("schedule").getJSONArray("days").getJSONArray(0).getJSONObject(0)
        assertEquals(setOf("id", "name", "room", "teacher"), lesson.keys().asSequence().toSet())
    }

    @Test
    fun oldFormat2IsReadButOnlyScheduleAndTimingAreTaken() {
        val sched = scheduleToJson(DEFAULT_SCHEDULE)
        val v2 = JSONObject().put("app", "dnevnik").put("schemaVersion", 2).put("schedule", sched)
            .put("edits", JSONObject().put("2026-11-12#d3p1", JSONObject().put("hw", "секрет")))
            .put("settings", JSONObject().put("theme", "noch").put("len", 40).put("start", 540).put("breaks", org.json.JSONArray(listOf(5, 5))))
            .toString()
        val p = parseBackup(v2)
        assertTrue(p.schemaVersion < BACKUP_SCHEMA)
        assertEquals(DEFAULT_SCHEDULE, p.schedule)
        assertEquals(40, p.timing!!.len)
        assertEquals(540, p.timing!!.start)
        assertEquals(listOf(5, 5), p.timing!!.breaks)
        val pv = previewImport(DEFAULT_SCHEDULE, p)
        assertTrue(pv.migrated)
    }

    @Test
    fun format2WithoutTimingGivesNullTiming() {
        val v2 = JSONObject().put("app", "dnevnik").put("schemaVersion", 2).put("schedule", scheduleToJson(DEFAULT_SCHEDULE))
            .put("settings", JSONObject().put("theme", "les")).toString()
        assertNull(parseBackup(v2).timing)
    }

    @Test
    fun validationRejectsBadFiles() {
        fails("не json", "JSON")
        fails("""{"schemaVersion":99}""", "более новой")
        fails("""{"app":"dnevnik"}""", "schemaVersion")
        fails("""{"schemaVersion":1}""", "не поддерживается")
        fails("""{"app":"other","schemaVersion":3}""", "другим приложением")
        fails("""{"schemaVersion":3}""", "нет расписания")
        fails("""{"schemaVersion":3,"schedule":{"days":[[],[]]}}""", "5 дней")
        val dup = """{"schemaVersion":3,"schedule":{"days":[[{"id":"a","name":"X"},{"id":"a","name":"Y"}],[],[],[],[]]}}"""
        fails(dup, "Повторяющийся")
        fails("""{"schemaVersion":3,"schedule":{"days":[[{"id":"a b","name":"X"}],[],[],[],[]]}}""", "идентификатор")
        fails("""{"schemaVersion":3,"schedule":{"days":[[{"id":"a","name":" "}],[],[],[],[]]}}""", "нет названия")
        val many = (0..12).joinToString(",") { """{"id":"i$it","name":"X"}""" }
        fails("""{"schemaVersion":3,"schedule":{"days":[[$many],[],[],[],[]]}}""", "больше")
        fails("""{"schemaVersion":3,"schedule":{"days":[[{"id":"a","name":"${"я".repeat(200)}"}],[],[],[],[]]}}""", "слишком длинное")
        fails("x".repeat(MAX_BACKUP_CHARS + 1), "большой")
    }

    @Test
    fun timingIsSanitized() {
        val txt = """{"schemaVersion":3,"schedule":{"days":[[],[],[],[],[]]},"timing":{"len":9999,"start":-4,"breaks":[-3,400],"dayStart":{"9":1,"2":5000}}}"""
        val t = parseBackup(txt).timing!!
        assertEquals(TimingConfig.MAX_LEN, t.len)
        assertEquals(0, t.start)
        assertEquals(listOf(0, 60), t.breaks)
        assertEquals(setOf(2), t.dayStart.keys)
    }

    @Test
    fun replaceTakesFileScheduleAndTiming() {
        val other = DEFAULT_SCHEDULE.withDay(1, emptyList())
        val p = parseBackup(exportBackup(other, timing, "x"))
        val (s, t) = applyBackup(schedule(), TimingConfig(), p, ImportMode.REPLACE)
        assertEquals(other, s)
        assertEquals(timing, t)
    }

    @Test
    fun replaceKeepsLocalTimingIfFileHasNone() {
        val v2 = JSONObject().put("app", "dnevnik").put("schemaVersion", 2).put("schedule", scheduleToJson(DEFAULT_SCHEDULE)).toString()
        val (s, t) = applyBackup(schedule(), timing, parseBackup(v2), ImportMode.REPLACE)
        assertEquals(DEFAULT_SCHEDULE, s)
        assertEquals(timing, t)
    }

    @Test
    fun mergeAddsMissingLessonsAndKeepsLocalTiming() {
        val local = schedule()
        val imported = DEFAULT_SCHEDULE.withDay(1, DEFAULT_SCHEDULE[1] + Period("zz1", Lesson("Шахматы", "9")))
        val p = parseBackup(exportBackup(imported, timing, "x"))
        val pv = previewImport(local, p)
        assertEquals(1, pv.newLessons)
        assertTrue(pv.hasTiming)
        val (s, t) = applyBackup(local, TimingConfig(), p, ImportMode.MERGE)
        assertEquals(local[0], s[0])
        assertEquals("zz1", s[1].last().id)
        assertEquals(8, s[1].size)
        assertEquals(TimingConfig(), t)
    }

    @Test
    fun mergeNeverExceedsDayLimitAndNeverDuplicates() {
        val full = DEFAULT_SCHEDULE.withDay(0, List(MAX_LESSONS_PER_DAY) { Period("f$it", Lesson("A", "")) })
        assertEquals(MAX_LESSONS_PER_DAY, mergeSchedule(full, DEFAULT_SCHEDULE)[0].size)
        assertEquals(DEFAULT_SCHEDULE, mergeSchedule(DEFAULT_SCHEDULE, DEFAULT_SCHEDULE))
    }

    @Test
    fun fileNameHasDate() {
        assertEquals("dnevnik-raspisanie-2026-12-04.json", backupFileName(LocalDate.of(2026, 12, 4)))
    }

    @Test
    fun customThemeColorsJsonRoundTrip() {
        val t = PaletteBuilder.build(IntArray(400) { 0xFF2A6F97.toInt() })
        assertEquals(t, themeColorsFromJson(t.toJson()))
        assertNull(themeColorsFromJson(JSONObject("{}")))
        assertNotNull(themeColorsFromJson(t.toJson()))
    }

    @Test
    fun animModes() {
        assertEquals(5, AnimMode.values().size)
        assertEquals(AnimMode.SMOOTH, AppSettings().anim)
        assertEquals(AnimMode.values().size, AnimMode.values().map { it.label }.toSet().size)
    }
}
