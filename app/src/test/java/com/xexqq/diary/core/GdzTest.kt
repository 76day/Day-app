package com.xexqq.diary.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GdzQueryTest {
    @Test
    fun parsesTheExampleFromTheTask() {
        val q = parseGdzQuery("найди гдз по русскому языку 11 класс 280 упражнение")
        assertEquals("russkii_yazik", q.subject?.slug)
        assertEquals(11, q.grade)
        assertEquals("280", q.number)
        assertTrue(q.complete)
        assertEquals(emptyList<String>(), q.missing())
    }

    @Test
    fun variousPhrasings() {
        parseGdzQuery("алгебра 9 класс номер 345").let { assertEquals("algebra", it.subject?.slug); assertEquals(9, it.grade); assertEquals("345", it.number) }
        parseGdzQuery("геометрия, 8 кл, №123").let { assertEquals("geometria", it.subject?.slug); assertEquals(8, it.grade); assertEquals("123", it.number) }
        parseGdzQuery("гдз английский 7 класс упражнение 12 страница 45").let { assertEquals("english", it.subject?.slug); assertEquals("12", it.number); assertEquals("45", it.page) }
        parseGdzQuery("физика 10 класс задача 5").let { assertEquals(10, it.grade); assertEquals("5", it.number) }
        parseGdzQuery("Русский язык, 11-й класс, упр. 280").let { assertEquals(11, it.grade); assertEquals("280", it.number) }
        parseGdzQuery("химия класс 8 задание 3б").let { assertEquals(8, it.grade); assertEquals("3б", it.number) }
        // одинокое число после класса считаем номером
        parseGdzQuery("математика 6 класс 1024").let { assertEquals(6, it.grade); assertEquals("1024", it.number) }
    }

    @Test
    fun missingPartsAreReportedInRussian() {
        assertEquals(listOf("предмет", "класс", "номер задания"), parseGdzQuery("помоги с домашкой").missing())
        assertEquals(listOf("номер задания"), parseGdzQuery("русский язык 5 класс").missing())
        assertEquals(listOf("класс"), parseGdzQuery("математика упражнение 15").missing())
        assertFalse(parseGdzQuery("русский 5 класс").complete)
        // класс вне диапазона не принимается
        assertNull(parseGdzQuery("русский 25 класс 3 упражнение").grade)
    }
}

class SearchParsingTest {
    @Test
    fun duckDuckGoResultsAreDecoded() {
        val html = """
            <div class="result"><h2 class="result__title"><a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fgdz.ru%2Fclass-11%2Frusskii_yazik%2F280-nom%2F&amp;rut=abc">ГДЗ по русскому языку <b>11 класс</b> упражнение 280</a></h2>
            <a class="result__snippet" href="x">...</a></div>
            <div class="result"><h2><a class="result__a" href="https://reshak.ru/otvet/280">Решак &amp; ответ</a></h2></div>
        """.trimIndent()
        val r = parseDuckDuckGo(html)
        assertEquals(2, r.size)
        assertEquals("https://gdz.ru/class-11/russkii_yazik/280-nom/", r[0].url)
        assertEquals("ГДЗ по русскому языку 11 класс упражнение 280", r[0].title)
        assertEquals("https://reshak.ru/otvet/280", r[1].url)
        assertEquals("Решак & ответ", r[1].title)
        assertEquals(emptyList<SearchHit>(), parseDuckDuckGo("<html>captcha</html>"))
    }

    @Test
    fun bingResultsIncludingEncodedLinks() {
        val enc = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("https://euroki.org/gdz/ru/russkiy_yazyk/11_klass/280".toByteArray())
        val html = """
            <ol><li class="b_algo"><h2><a href="https://www.bing.com/ck/a?!&&p=1&u=a1$enc&ntb=1">Еуроки <strong>11 класс</strong></a></h2></li>
            <li class="b_algo" data-id=""><h2 class="x"><a href="https://gdz.top/class-11/russkiy/280/" h="ID=SERP">gdz.top 280</a></h2></li></ol>
        """.trimIndent()
        val r = parseBing(html)
        assertEquals(2, r.size)
        assertEquals("https://euroki.org/gdz/ru/russkiy_yazyk/11_klass/280", r[0].url)
        assertEquals("Еуроки 11 класс", r[0].title)
        assertEquals("https://gdz.top/class-11/russkiy/280/", r[1].url)
    }

    @Test
    fun scoringPrefersTheRightPage() {
        val q = parseGdzQuery("русский язык 11 класс 280 упражнение")
        val good = scoreCandidate(q, "https://gdz.ru/class-11/russkii_yazik/gold-2/280-nom/", "ГДЗ Русский язык 11 класс упражнение 280")
        val wrongGrade = scoreCandidate(q, "https://gdz.ru/class-9/russkii_yazik/gold-2/280-nom/", "ГДЗ Русский язык 9 класс упражнение 280")
        val wrongNumber = scoreCandidate(q, "https://gdz.ru/class-11/russkii_yazik/gold-2/281-nom/", "ГДЗ Русский язык 11 класс упражнение 281")
        val listing = scoreCandidate(q, "https://gdz.ru/class-11/russkii_yazik/", "ГДЗ Русский язык 11 класс")
        val wrongSubject = scoreCandidate(q, "https://gdz.ru/class-11/algebra/alimov/280-nom/", "ГДЗ Алгебра 11 класс номер 280")
        assertTrue(good > wrongGrade)
        assertTrue(good > wrongNumber)
        assertTrue(good > listing)
        assertTrue(good > wrongSubject)
    }

    @Test
    fun numberMatchingDoesNotConfuseSubstrings() {
        val q = parseGdzQuery("русский язык 11 класс 28 упражнение")
        val a = scoreCandidate(q, "https://s.ru/class-11/russkii_yazik/b/280-nom/", "")
        val b = scoreCandidate(q, "https://s.ru/class-11/russkii_yazik/b/28-nom/", "")
        assertTrue(b > a)
    }
}

class GdzExtractTest {
    private val page = """
        <html><head><title>ГДЗ 280 упражнение</title></head><body>
        <header><img src="/img/logo.png"></header>
        <nav><a href="/">Главная</a></nav>
        <h1>Упражнение 280. Русский язык 11 класс</h1>
        <img src="/img/avatar/u.jpg" width="40" height="40">
        <img data-src="https://cdn.gdz.ru/files/280.jpg" width="800" height="600" alt="решение">
        <img src="/files/280-2.png">
        <img src="/img/icons/star.svg">
        <p>Подписывайтесь на наш Telegram-канал</p>
        <p>Мы живём в удивительное время, когда знания доступны каждому.</p>
        <footer><p>Copyright 2026</p></footer>
        <script>var x = "<img src='bad.jpg'>";</script>
        </body></html>
    """.trimIndent()

    @Test
    fun imagesAreFilteredAndPreferred() {
        val c = extractGdzContent(page, "https://gdz.ru/class-11/russkii_yazik/b/280-nom/")
        assertEquals("Упражнение 280. Русский язык 11 класс", c.title)
        assertEquals(listOf("https://cdn.gdz.ru/files/280.jpg", "https://gdz.ru/files/280-2.png"), c.images)
        assertEquals(GdzKind.IMAGES, c.kind)
        assertTrue(c.text.contains("удивительное время"))
        assertFalse(c.text.contains("Telegram") || c.text.contains("Copyright"))
    }

    @Test
    fun textOnlyPageGivesText() {
        val c = extractGdzContent("<html><title>Т</title><body><h1>Номер 5</h1><p>Решение: x = 5, так как 2x + 3 = 13, значит 2x = 10.</p><p>Ответ: 5</p></body></html>", "https://a.ru/")
        assertEquals(GdzKind.TEXT, c.kind)
        assertTrue(c.images.isEmpty())
        assertTrue(c.text.contains("x = 5"))
    }

    @Test
    fun emptyOrJunkPageGivesNone() {
        assertEquals(GdzKind.NONE, extractGdzContent("<html><body><p>Войти</p><img src='/logo.png'></body></html>", "https://a.ru/").kind)
        assertEquals(GdzKind.NONE, extractGdzContent("", "https://a.ru/").kind)
    }

    @Test
    fun entitiesAndUrls() {
        assertEquals("a & b «c» ё", decodeEntities("a &amp; b &laquo;c&raquo; &#1105;"))
        assertEquals("https://x.ru/a/b.jpg", resolveUrl("https://x.ru/c/d/", "/a/b.jpg"))
        assertEquals("https://cdn.x/y.png", resolveUrl("https://x.ru/", "//cdn.x/y.png"))
        assertNull(resolveUrl("https://x.ru/", "javascript:alert(1)"))
        assertNull(resolveUrl("https://x.ru/", "data:image/png;base64,AAA"))
    }
}

class GdzRuNavigationTest {
    private val russian = GDZ_SUBJECTS.first { it.slug == "russkii_yazik" }

    @Test
    fun booksAreReadFromTheSubjectPage() {
        val html = """
            <a href="/class-11/russkii_yazik/gold-2/" title="ГДЗ Русский язык 11 класс  Гольцова Н.Г. 2019">x</a>
            <a href="https://gdz.ru/class-11/russkii_yazik/mihaylova/" title="ГДЗ Русский язык 11 класс  Михайлова 2021">y</a>
            <a href="/class-11/russkii_yazik/gold-2/">дубль</a>
            <a href="/class-10/russkii_yazik/other/" title="не тот класс">z</a>
            <a href="/class-11/algebra/alimov/" title="не тот предмет">z</a>
            <a href="/class-11/russkii_yazik/gold-2/280-nom/">глубже</a>
        """.trimIndent()
        val b = parseBookLinks(html, 11, russian)
        assertEquals(2, b.size)
        assertEquals("https://gdz.ru/class-11/russkii_yazik/gold-2/", b[0].url)
        assertEquals("Русский язык 11 класс Гольцова Н.Г. 2019", b[0].title)
        assertEquals("https://gdz.ru/class-11/russkii_yazik/mihaylova/", b[1].url)
        assertEquals("https://gdz.ru/class-11/russkii_yazik/", gdzRuListUrl(11, russian))
    }

    @Test
    fun taskLinkByTextOrHref() {
        val html = """<a href="/class-11/russkii_yazik/gold-2/279-nom/">279</a><a href="/class-11/russkii_yazik/gold-2/280-nom/">280</a><a href="/x/28-nom/">28</a>"""
        assertEquals("https://gdz.ru/class-11/russkii_yazik/gold-2/280-nom/", findTaskLink(html, "https://gdz.ru/class-11/russkii_yazik/gold-2/", "280"))
        assertEquals("https://gdz.ru/x/28-nom/", findTaskLink(html, "https://gdz.ru/class-11/russkii_yazik/gold-2/", "28"))
        // по адресу, когда текст ссылки другой
        val h2 = """<a href="/b/280-nom/">Упражнение</a>"""
        assertEquals("https://gdz.ru/b/280-nom/", findTaskLink(h2, "https://gdz.ru/", "280"))
        assertNull(findTaskLink(html, "https://gdz.ru/", "999"))
    }

    @Test
    fun sourcesHaveHosts() {
        assertEquals(8, GDZ_SOURCES.size)
        assertEquals(listOf("gdz.ru", "gdz.top", "budu5.com", "pomogalka.me", "reshak.ru", "gdz-raketa.ru", "euroki.org", "otvetkin.info"), GDZ_SOURCES.map { it.host })
        assertNotNull(GDZ_SOURCES.firstOrNull { it.host == "otvetkin.info" })
    }
}
