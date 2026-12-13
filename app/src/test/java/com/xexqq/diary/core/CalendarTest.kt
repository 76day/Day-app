package com.xexqq.diary.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CalendarTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun info(region: String, date: LocalDate) = dayInfo(date, calendarFor(region))
    private val allRegions = ALL_COUNTRIES.flatMap { c -> c.regions.map { c to it } }

    @Test
    fun crimeaKeepsEverythingTheAppHadBefore() {
        val c = "ru-crimea"
        assertEquals(Kind.OFF, info(c, d(2026, 11, 4)).kind)
        assertEquals("День народного единства", info(c, d(2026, 11, 4)).title)
        assertEquals(Kind.VACATION, info(c, d(2026, 10, 28)).kind)
        assertEquals(Kind.VACATION, info(c, d(2027, 1, 5)).kind)
        assertEquals(Kind.OFF, info(c, d(2027, 2, 22)).kind)
        assertEquals("День защитника Отечества", info(c, d(2027, 2, 22)).title)
        assertEquals(Kind.OFF, info(c, d(2027, 3, 9)).kind)
        assertEquals("Ураза-байрам", info(c, d(2027, 3, 9)).title)
        assertEquals("День воссоединения Крыма с Россией", info(c, d(2027, 3, 18)).title)
        assertEquals(Kind.OFF, info(c, d(2027, 5, 2)).kind)
        assertEquals("Курбан-байрам", info(c, d(2027, 5, 16)).title)
        assertEquals(Kind.VACATION, info(c, d(2027, 7, 1)).kind)
        assertEquals(Kind.SCHOOL, info(c, d(2026, 9, 2)).kind)
        assertEquals("1-я четверть", info(c, d(2026, 9, 2)).note)
        assertEquals(Kind.WEEKEND, info(c, d(2026, 9, 5)).kind)
        assertEquals(Kind.OUT, info(c, d(2026, 8, 31)).kind)
    }

    @Test
    fun crimeanHolidaysAreNoLongerMarkedPreliminary() {
        for ((_, reg) in allRegions) {
            val cal = calendarFor(reg.id)
            for (s in cal.offDays + cal.vacations) {
                assertFalse("предварительно: ${reg.id} ${s.title}", (s.note + s.title).lowercase().contains("предвар"))
            }
            assertFalse(cal.holidayNote.lowercase().contains("предвар"))
        }
        assertFalse(info("ru-crimea", d(2027, 3, 18)).note.contains("Предварительно"))
    }

    @Test
    fun regionWithoutOwnHolidaysFollowsTheFederalCalendar() {
        for (reg in listOf("ru-moscow", "ru-spb", "ru-nsk", "ru-other", "ru-sevastopol")) {
            assertEquals(Kind.SCHOOL, info(reg, d(2027, 3, 9)).kind)
            assertEquals(Kind.SCHOOL, info(reg, d(2027, 3, 18)).kind)
            assertEquals(Kind.OFF, info(reg, d(2027, 3, 8)).kind)
            assertEquals(Kind.OFF, info(reg, d(2027, 5, 10)).kind)
            assertEquals(Kind.VACATION, info(reg, d(2027, 1, 4)).kind)
        }
    }

    @Test
    fun otherRussianRegionsGetTheirOwnDaysOnly() {
        assertEquals("Ураза-байрам", info("ru-tatarstan", d(2027, 3, 9)).title)
        assertEquals(Kind.OFF, info("ru-chechnya", d(2027, 3, 9)).kind)
        assertEquals(Kind.SCHOOL, info("ru-tatarstan", d(2027, 3, 18)).kind)
        assertEquals("День Республики Башкортостан", info("ru-bashkortostan", d(2026, 10, 11)).title)
        // Башкирский выходной не должен появляться в соседнем регионе
        assertEquals(Kind.WEEKEND, info("ru-tatarstan", d(2026, 10, 11)).kind)
    }

    @Test
    fun belarusMatchesMinistrySchedule() {
        val b = "by-minsk"
        assertEquals(Kind.SCHOOL, info(b, d(2026, 10, 30)).kind)
        assertEquals(Kind.VACATION, info(b, d(2026, 11, 2)).kind)
        assertEquals(Kind.VACATION, info(b, d(2026, 11, 8)).kind)
        assertEquals(Kind.SCHOOL, info(b, d(2026, 11, 10)).kind)
        assertEquals("2-я четверть", info(b, d(2026, 11, 10)).note)
        assertEquals(Kind.OFF, info(b, d(2026, 12, 25)).kind)
        assertEquals(Kind.VACATION, info(b, d(2026, 12, 28)).kind)
        assertEquals(Kind.VACATION, info(b, d(2027, 1, 10)).kind)
        assertEquals(Kind.SCHOOL, info(b, d(2027, 1, 11)).kind)
        assertEquals(Kind.OFF, info(b, d(2027, 1, 7)).kind)
        assertEquals(Kind.VACATION, info(b, d(2027, 3, 24)).kind)
        assertEquals(Kind.SCHOOL, info(b, d(2027, 3, 29)).kind)
        assertEquals(Kind.OFF, info(b, d(2027, 5, 10)).kind)
        assertEquals("Радуница", info(b, d(2027, 5, 11)).title)
        assertEquals(Kind.VACATION, info(b, d(2027, 6, 1)).kind)
        // Крымский выходной в Беларуси не действует
        assertEquals(Kind.SCHOOL, info(b, d(2027, 3, 18)).kind)
    }

    @Test
    fun kazakhstanMatchesOrderAndProductionCalendar() {
        val k = "kz-astana"
        assertEquals(Kind.VACATION, info(k, d(2026, 10, 27)).kind)
        assertEquals(Kind.SCHOOL, info(k, d(2026, 11, 2)).kind)
        assertEquals(Kind.OFF, info(k, d(2026, 12, 16)).kind)
        assertEquals(Kind.VACATION, info(k, d(2026, 12, 29)).kind)
        assertEquals(Kind.OFF, info(k, d(2027, 1, 4)).kind)
        assertEquals(Kind.OFF, info(k, d(2027, 3, 15)).kind)
        assertEquals("День Конституции", info(k, d(2027, 3, 15)).title)
        assertEquals(Kind.OFF, info(k, d(2027, 3, 24)).kind)
        // 25 марта взрослые уже на работе, а школьники ещё на весенних каникулах (22–28 марта)
        assertEquals(Kind.VACATION, info(k, d(2027, 3, 25)).kind)
        assertEquals(Kind.SCHOOL, info(k, d(2027, 3, 29)).kind)
        assertEquals(Kind.OFF, info(k, d(2027, 5, 3)).kind)
        assertEquals(Kind.OFF, info(k, d(2027, 5, 10)).kind)
        assertEquals(Kind.SCHOOL, info(k, d(2027, 5, 11)).kind)
        assertEquals(Kind.SCHOOL, info(k, d(2027, 5, 25)).kind)
        assertEquals(Kind.VACATION, info(k, d(2027, 5, 26)).kind)
        // 30 августа больше не День Конституции
        assertEquals(Kind.VACATION, info(k, d(2027, 8, 30)).kind)
        assertNull(calendarFor(k).offDays.firstOrNull { it.has(d(2027, 8, 30)) })
    }

    @Test
    fun kyrgyzstanSchoolYearStartsOnSeptember15() {
        val b = "kg-bishkek"
        assertEquals(Kind.VACATION, info(b, d(2026, 9, 10)).kind)
        assertEquals(Kind.SCHOOL, info(b, d(2026, 9, 15)).kind)
        assertEquals(Kind.VACATION, info(b, d(2026, 11, 12)).kind)
        assertEquals(Kind.SCHOOL, info(b, d(2026, 11, 16)).kind)
        assertEquals(Kind.VACATION, info(b, d(2027, 1, 6)).kind)
        assertEquals(Kind.VACATION, info(b, d(2027, 3, 4)).kind)
        assertEquals(Kind.SCHOOL, info(b, d(2027, 3, 10)).kind)
        assertEquals(Kind.OFF, info(b, d(2027, 5, 5)).kind)
        assertEquals(Kind.SCHOOL, info(b, d(2027, 5, 11)).kind)
    }

    @Test
    fun otherCountriesShowTheirHolidays() {
        assertEquals(Kind.OFF, info("am-yerevan", d(2026, 9, 21)).kind)
        assertEquals(Kind.OFF, info("am-yerevan", d(2027, 1, 6)).kind)
        assertEquals(Kind.OFF, info("az-baku", d(2027, 3, 22)).kind)
        assertEquals(Kind.OFF, info("az-baku", d(2027, 1, 4)).kind)
        assertEquals(Kind.OFF, info("md-chisinau", d(2027, 5, 3)).kind)
        assertEquals(Kind.OFF, info("md-chisinau", d(2027, 5, 10)).kind)
        assertEquals(Kind.OFF, info("tm-ashgabat", d(2026, 12, 12)).kind)
        assertEquals(Kind.OFF, info("tm-ashgabat", d(2027, 5, 18)).kind)
        assertEquals(Kind.OFF, info("uz-tashkent", d(2026, 12, 31)).kind)
        assertEquals(Kind.OFF, info("tj-dushanbe", d(2027, 3, 23)).kind)
    }

    @Test
    fun countriesWithoutKnownVacationsAreHonestAboutIt() {
        for (id in listOf("uz", "tj", "am", "az", "md", "tm")) {
            val c = ALL_COUNTRIES.first { it.id == id }
            assertTrue("$id: должна быть пометка", c.schoolNote.contains("не внесены"))
            // ориентировочный перерыв только летом, остальные учебные месяцы не выдумываются
            assertEquals(1, c.vacations.size)
            assertEquals(7, c.vacations[0].from.monthValue)
            assertTrue(c.vacations[0].note.contains("Ориентировочно"))
        }
        for (id in listOf("ru", "by", "kz", "kg")) {
            assertFalse(ALL_COUNTRIES.first { it.id == id }.schoolNote.contains("не внесены"))
        }
    }

    @Test
    fun registryIsConsistent() {
        assertEquals(10, ALL_COUNTRIES.size)
        val ids = allRegions.map { it.second.id }
        assertEquals("id регионов уникальны", ids.size, ids.toSet().size)
        assertTrue(ids.all { id -> ALL_COUNTRIES.any { c -> id.startsWith(c.id + "-") } })
        assertNotNull(findRegion(DEFAULT_REGION))
        assertEquals("Республика Крым", calendarFor(DEFAULT_REGION).regionName)
        assertEquals(DEFAULT_REGION, calendarFor("нет-такого").regionId)
        assertEquals("Россия", ALL_COUNTRIES.first().name)
        assertTrue(ALL_COUNTRIES.all { it.regions.isNotEmpty() })
        assertEquals("Москва, Россия", calendarFor("ru-moscow").title)
    }

    @Test
    fun allSpansAreValidAndCoverEveryDayWithoutErrors() {
        val lo = d(2026, 8, 1)
        val hi = d(2027, 12, 31)
        for ((country, reg) in allRegions) {
            val cal = calendarFor(reg.id)
            for (s in cal.offDays + cal.vacations + cal.quarters) {
                assertTrue("${reg.id} ${s.title}: from > to", !s.from.isAfter(s.to))
                assertTrue("${reg.id} ${s.title}: вне диапазона", !s.from.isBefore(lo) && !s.to.isAfter(hi))
                assertTrue("${reg.id}: пустое название", s.title.isNotBlank())
            }
            // каникулы страны не пересекаются между собой
            val v = cal.vacations.sortedBy { it.from }
            for (i in 1 until v.size) assertTrue("${country.id}: пересечение каникул ${v[i - 1].title}/${v[i].title}", v[i].from.isAfter(v[i - 1].to))
            var day = YEAR_START
            var school = 0
            while (!day.isAfter(YEAR_END)) {
                if (dayInfo(day, cal).kind == Kind.SCHOOL) school++
                day = day.plusDays(1)
            }
            // без внесённых каникул (есть только летний перерыв) учебных дней закономерно больше
            val max = if (country.vacations.size == 1) 235 else 200
            assertTrue("${reg.id}: учебных дней $school", school in 100..max)
        }
    }

    @Test
    fun regionalDaysAreOnlyInTheirRegion() {
        for ((country, reg) in allRegions) {
            for (extra in reg.extraOff) {
                for ((c2, other) in allRegions) {
                    if (other.id == reg.id || c2.id != country.id) continue
                    if (other.extraOff.any { it.title == extra.title && it.from == extra.from }) continue
                    val i = dayInfo(extra.from, calendarFor(other.id))
                    assertTrue("${other.id} не должен иметь «${extra.title}»", i.title != extra.title)
                }
            }
        }
    }

    @Test
    fun upcomingBreaksAreSortedAndLimited() {
        val cal = calendarFor("kz-astana")
        val u = upcomingBreaks(cal, d(2026, 12, 6), 5)
        assertEquals(5, u.size)
        assertEquals(u.sortedBy { it.from }, u)
        assertTrue(u.all { !it.to.isBefore(d(2026, 12, 6)) })
        assertEquals(emptyList<Span>(), upcomingBreaks(cal, d(2028, 1, 1)))
    }

    @Test
    fun searchFindsRegionsAndCountries() {
        assertEquals(ALL_COUNTRIES.size, searchRegions("").size)
        assertEquals(listOf("ru-moscow"), searchRegions("моск").flatMap { it.second }.map { it.id })
        assertEquals("kz", searchRegions("казах").single().first.id)
        assertEquals(ALL_COUNTRIES.first { it.id == "kz" }.regions.size, searchRegions("казах").single().second.size)
        assertEquals(emptyList<Any>(), searchRegions("атлантида"))
        // «ё» и регистр не важны
        assertTrue(searchRegions("МОГИЛЕВ").flatMap { it.second }.any { it.id == "by-mogilev" })
    }
}

class GdzSourcesTest {
    @Test
    fun allEightSourcesAreListedOnceOverHttps() {
        assertEquals(8, GDZ_SOURCES.size)
        assertEquals(8, GDZ_SOURCES.map { it.id }.toSet().size)
        assertTrue(GDZ_SOURCES.all { it.url.startsWith("https://") })
        assertTrue(GDZ_SOURCES.any { it.url.contains("otvetkin.info") })
    }
}
