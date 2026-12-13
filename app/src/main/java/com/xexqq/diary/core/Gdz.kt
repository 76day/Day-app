package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/** Сайты, на которых ассистент ищет решения. */
@Immutable
class GdzSource(val id: String, val name: String, val url: String) {
    val host: String get() = (try { URI(url).host } catch (e: Exception) { null } ?: "").removePrefix("www.")
}

val GDZ_SOURCES: List<GdzSource> = listOf(
    GdzSource("gdz-ru", "gdz.ru", "https://gdz.ru/"),
    GdzSource("gdz-top", "gdz.top", "https://gdz.top/"),
    GdzSource("budu5", "budu5.com", "https://budu5.com/"),
    GdzSource("pomogalka", "pomogalka.me", "https://pomogalka.me/"),
    GdzSource("reshak", "reshak.ru", "https://reshak.ru/"),
    GdzSource("gdz-raketa", "gdz-raketa.ru", "https://gdz-raketa.ru/"),
    GdzSource("euroki", "euroki.org", "https://www.euroki.org/"),
    GdzSource("otvetkin", "otvetkin.info", "https://otvetkin.info")
)

// ---------- разбор запроса ----------

/** Предмет: [slug] как в адресах gdz.ru, [stems] — корни слов в запросе, [translit] — корни в адресах сайтов. */
@Immutable
class GdzSubject(val slug: String, val name: String, val stems: List<String>, val translit: List<String>)

val GDZ_SUBJECTS: List<GdzSubject> = listOf(
    GdzSubject("russkii_yazik", "Русский язык", listOf("русск"), listOf("russk")),
    GdzSubject("matematika", "Математика", listOf("математик"), listOf("matem")),
    GdzSubject("algebra", "Алгебра", listOf("алгебр"), listOf("algebr")),
    GdzSubject("geometria", "Геометрия", listOf("геометр"), listOf("geometr")),
    GdzSubject("fizika", "Физика", listOf("физик"), listOf("fizik")),
    GdzSubject("himiya", "Химия", listOf("хими"), listOf("himi", "khimi")),
    GdzSubject("biologiya", "Биология", listOf("биолог"), listOf("biolog")),
    GdzSubject("istoriya", "История", listOf("истори"), listOf("istori")),
    GdzSubject("geografiya", "География", listOf("географ"), listOf("geograf")),
    GdzSubject("english", "Английский язык", listOf("англ"), listOf("english", "angl")),
    GdzSubject("nemeckiy_yazik", "Немецкий язык", listOf("немец"), listOf("nemec", "german", "deutsch")),
    GdzSubject("francuzskiy_yazik", "Французский язык", listOf("француз"), listOf("francuz", "french")),
    GdzSubject("literatura", "Литература", listOf("литератур"), listOf("literatur")),
    GdzSubject("informatika", "Информатика", listOf("информат"), listOf("informat")),
    GdzSubject("obshhestvoznanie", "Обществознание", listOf("обществ"), listOf("obshhest", "obschest")),
    GdzSubject("obj", "ОБЖ", listOf("обж", "безопасност"), listOf("obj", "bezopas"))
)

@Immutable
class GdzQuery(val subject: GdzSubject?, val grade: Int?, val number: String?, val page: String?, val raw: String) {
    val complete: Boolean get() = subject != null && grade != null && number != null

    /** Чего не хватает, по-русски: показывается пользователю. */
    fun missing(): List<String> = listOfNotNull(
        if (subject == null) "предмет" else null,
        if (grade == null) "класс" else null,
        if (number == null) "номер задания" else null
    )
}

// Внимание: \b рядом с кириллицей не используем. В Java он по умолчанию знает только латиницу, а на Android ведёт себя иначе.
// Вместо него явная проверка, что дальше нет буквы.
private const val NL = "(?![а-яa-z])"
private val GRADE_A = Regex("""(\d{1,2})\s*(?:-?\s*(?:й|ый|ой|го|ого|е))?\s*(?:класс[а-я]*|кл$NL\.?)""")
private val GRADE_B = Regex("""(?:класс[а-я]*|кл$NL\.?)\s*(\d{1,2})""")
private val PAGE_RE = Regex("""(?:стр$NL\.?|страниц[а-я]*)\s*(\d{1,4})""")
private val NUM_BEFORE = Regex("""(\d{1,4}[а-яa-z]?)\s*(?:-?\s*(?:е|й|ое|ой|я|ая))?\s*(?:упражнени[а-я]*|упр$NL\.?|номер[а-я]*|задани[а-я]*|задач[а-я]*|пример[а-я]*)""")
private val NUM_AFTER = Regex("""(?:№|#|номер[а-я]*|упражнени[а-я]*|упр$NL\.?|задани[а-я]*|задач[а-я]*|пример[а-я]*)\s*[№#]?\s*(\d{1,4}[а-яa-z]?)""")

/** Разбор строки вроде «найди гдз по русскому языку 11 класс 280 упражнение». */
fun parseGdzQuery(raw: String): GdzQuery {
    var s = raw.lowercase().replace('ё', 'е')
    val subject = GDZ_SUBJECTS.firstOrNull { sub -> sub.stems.any { s.contains(it.replace('ё', 'е')) } }
    var grade: Int? = null
    (GRADE_A.find(s) ?: GRADE_B.find(s))?.let { m ->
        val g = m.groupValues[1].toIntOrNull()
        if (g != null && g in 1..11) {
            grade = g
            s = s.removeRange(m.range)
        }
    }
    var page: String? = null
    PAGE_RE.find(s)?.let { m ->
        page = m.groupValues[1]
        s = s.removeRange(m.range)
    }
    var number = (NUM_BEFORE.find(s) ?: NUM_AFTER.find(s))?.groupValues?.get(1)
    if (number == null) {
        // одинокое число, оставшееся после класса и страницы
        val nums = Regex("""(?<![\d.])(\d{1,4})(?![\d.])""").findAll(s).map { it.groupValues[1] }.toList()
        if (nums.size == 1) number = nums[0]
    }
    return GdzQuery(subject, grade, number, page, raw.trim())
}

// ---------- разбор выдачи поисковиков ----------

@Immutable
class SearchHit(val title: String, val url: String)

private val ENTITIES = mapOf("&nbsp;" to " ", "&amp;" to "&", "&quot;" to "\"", "&lt;" to "<", "&gt;" to ">", "&#39;" to "'", "&apos;" to "'", "&laquo;" to "«", "&raquo;" to "»", "&mdash;" to "—", "&ndash;" to "–")

fun decodeEntities(s: String): String {
    var r = s
    for ((k, v) in ENTITIES) r = r.replace(k, v)
    r = Regex("&#(\\d+);").replace(r) { it.groupValues[1].toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: "" }
    return Regex("&#x([0-9a-fA-F]+);").replace(r) { it.groupValues[1].toIntOrNull(16)?.let { c -> String(Character.toChars(c)) } ?: "" }
}

fun htmlToText(s: String): String = decodeEntities(Regex("<[^>]+>").replace(s, " ")).replace(Regex("\\s+"), " ").trim()

/** Значение атрибута из тега. */
fun tagAttr(tag: String, name: String): String? {
    val m = Regex("""\b${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE).find(tag) ?: return null
    return decodeEntities(m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] })
}

fun resolveUrl(base: String, ref: String): String? = try {
    val r = ref.trim()
    val u = if (r.startsWith("//")) URI("https:$r") else URI(base).resolve(r)
    if (u.scheme == "http" || u.scheme == "https") u.toString() else null
} catch (e: Exception) {
    null
}

private fun queryParam(url: String, name: String): String? {
    val q = url.substringAfter('?', "")
    for (p in q.split('&')) {
        val k = p.substringBefore('=')
        if (k == name) return try { URLDecoder.decode(p.substringAfter('=', ""), "UTF-8") } catch (e: Exception) { null }
    }
    return null
}

/** Результаты DuckDuckGo (html-версия): ссылки идут через редирект с параметром uddg. */
fun parseDuckDuckGo(html: String): List<SearchHit> {
    val re = Regex("""(<a\b[^>]*class="[^"]*result__a[^"]*"[^>]*>)(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    return re.findAll(html).mapNotNull { m ->
        val href = tagAttr(m.groupValues[1], "href") ?: return@mapNotNull null
        val real = queryParam(href, "uddg") ?: resolveUrl("https://duckduckgo.com/", href) ?: return@mapNotNull null
        if (!(real.startsWith("http://") || real.startsWith("https://"))) return@mapNotNull null
        SearchHit(htmlToText(m.groupValues[2]), real)
    }.toList()
}

/** Результаты Bing: ссылки бывают закодированы (параметр u, префикс «a1» и base64). */
fun parseBing(html: String): List<SearchHit> {
    val re = Regex("""<li[^>]*class="[^"]*b_algo[^"]*"[^>]*>.*?<h2[^>]*>\s*<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    return re.findAll(html).mapNotNull { m ->
        var url = decodeEntities(m.groupValues[1])
        if (url.contains("bing.com/ck/a")) {
            val u = queryParam(url, "u") ?: return@mapNotNull null
            url = try {
                String(Base64.getUrlDecoder().decode(u.removePrefix("a1")))
            } catch (e: Exception) {
                return@mapNotNull null
            }
        }
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return@mapNotNull null
        SearchHit(htmlToText(m.groupValues[2]), url)
    }.toList()
}

// ---------- оценка найденных страниц ----------

private fun hasNumber(hay: String, n: String): Boolean {
    val h = hay.lowercase()
    val e = Regex.escape(n.lowercase())
    return Regex("""(?:^|[/_\-\s№#.])$e(?:-?nom|-?nomer|-?upr|-?zadanie|-?ex|-?task)?(?:[/_\-\s.?#]|$)""").containsMatchIn(h) ||
        Regex("""(?:nom|nomer|upr|упражнение|номер|№|задание)\s*[-_/]?\s*$e(?![\d])""").containsMatchIn(h)
}

/** Чем выше, тем вероятнее, что страница с нужным заданием: класс, предмет и номер в адресе и заголовке. */
fun scoreCandidate(q: GdzQuery, url: String, title: String): Int {
    val u = url.lowercase()
    val t = title.lowercase().replace('ё', 'е')
    var s = 0
    val g = q.grade
    if (g != null) {
        if (Regex("""(?:class|klass|klasse)?[-_/]$g(?:[-_/]|klass|class|$)|(?:^|[/_\-])${g}[-_]?(?:klass|class|kl)""").containsMatchIn(u)) s += 4
        if (Regex("""(?<!\d)$g\s*(?:-?\w{0,3})?\s*класс""").containsMatchIn(t)) s += 4
    }
    q.subject?.let { sub ->
        if (sub.translit.any { u.contains(it) }) s += 3
        if (sub.stems.any { t.contains(it) }) s += 3
    }
    q.number?.let { n ->
        if (hasNumber(u, n)) s += 8
        if (hasNumber(t, n)) s += 6
    }
    // у страницы самого задания адрес глубже, чем у списка учебников
    s += minOf(3, u.removePrefix("https://").removePrefix("http://").split('/').count { it.isNotEmpty() } - 1)
    return s
}

// ---------- извлечение решения со страницы ----------

enum class GdzKind { IMAGES, TEXT, NONE }

@Immutable
class GdzContent(val title: String, val images: List<String>, val text: String, val kind: GdzKind)

private val SKIP_BLOCKS = Regex("""<(script|style|noscript|nav|header|footer|aside|form|svg|iframe)\b.*?</\1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val JUNK_IMG = Regex("""logo|icon|avatar|banner|sprite|pixel|counter|mc\.yandex|/ads?/|adfox|emoji|favicon|button|badge|mascot|placeholder|loader|\.svg|\.gif|\.ico|share|social|rating|star""", RegexOption.IGNORE_CASE)
private val JUNK_TEXT = Regex("""cookie|куки|реклам|copyright|подпис|telegram|вконтакт|политика конфиденциальности|пользовательское соглашение|скачай|приложени|премиум|войти|регистрац|комментар|нашли ошибку|поделиться""", RegexOption.IGNORE_CASE)

/**
 * Универсальное извлечение: берём то, что похоже на содержимое решения. Картинки крупные и не служебные, текст из абзацев и пунктов.
 * Если на странице картинки, показываем их, иначе текст.
 */
fun extractGdzContent(html: String, baseUrl: String): GdzContent {
    val clean = SKIP_BLOCKS.replace(html, " ")
    val h1 = Regex("""<h1\b[^>]*>(.*?)</h1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(clean)?.groupValues?.get(1)?.let { htmlToText(it) }
    val title = h1?.takeIf { it.isNotEmpty() }
        ?: Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(html)?.groupValues?.get(1)?.let { htmlToText(it) }
        ?: ""
    val images = LinkedHashSet<String>()
    for (m in Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(clean)) {
        val tag = m.value
        val src = tagAttr(tag, "data-src") ?: tagAttr(tag, "data-original") ?: tagAttr(tag, "data-lazy-src") ?: tagAttr(tag, "src") ?: continue
        val url = resolveUrl(baseUrl, src) ?: continue
        if (JUNK_IMG.containsMatchIn(url)) continue
        val w = tagAttr(tag, "width")?.toIntOrNull()
        val hgt = tagAttr(tag, "height")?.toIntOrNull()
        if ((w != null && w < 200) || (hgt != null && hgt < 80)) continue
        if (!Regex("""\.(jpe?g|png|webp)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url) && !url.contains("/img") && !url.contains("image")) continue
        images.add(url)
        if (images.size >= 8) break
    }
    val paras = ArrayList<String>()
    for (m in Regex("""<(p|li|h2|h3|pre|td)\b[^>]*>(.*?)</\1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(clean)) {
        val t = htmlToText(m.groupValues[2])
        if (t.length >= 8 && !JUNK_TEXT.containsMatchIn(t) && t !in paras) paras.add(t)
    }
    val text = paras.joinToString("\n\n").take(3500)
    val kind = when {
        images.isNotEmpty() -> GdzKind.IMAGES
        text.length >= 20 -> GdzKind.TEXT
        else -> GdzKind.NONE
    }
    return GdzContent(title, images.toList(), text, kind)
}

// ---------- gdz.ru: переход по каталогу ----------

@Immutable
class BookLink(val title: String, val url: String)

fun gdzRuListUrl(grade: Int, subject: GdzSubject) = "https://gdz.ru/class-$grade/${subject.slug}/"

/** Учебники на странице «класс/предмет»: ссылки вида /class-11/russkii_yazik/<книга>/, подпись берётся из title. */
fun parseBookLinks(html: String, grade: Int, subject: GdzSubject): List<BookLink> {
    val prefix = "/class-$grade/${subject.slug}/"
    val out = LinkedHashMap<String, BookLink>()
    for (m in Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)) {
        val href = tagAttr(m.value, "href") ?: continue
        val path = try { URI(resolveUrl("https://gdz.ru/", href) ?: continue).path } catch (e: Exception) { continue }
        if (!path.startsWith(prefix)) continue
        val rest = path.removePrefix(prefix).trim('/')
        if (rest.isEmpty() || rest.contains('/')) continue
        val title = (tagAttr(m.value, "title") ?: rest).replace(Regex("\\s+"), " ").trim().removePrefix("ГДЗ ").trim()
        out.putIfAbsent(rest, BookLink(title, "https://gdz.ru$prefix$rest/"))
    }
    return out.values.toList()
}

/** Ссылка на задание с номером [number] на странице учебника: по тексту ссылки или по адресу. */
fun findTaskLink(html: String, baseUrl: String, number: String): String? {
    val n = Regex.escape(number.lowercase())
    var byHref: String? = null
    for (m in Regex("""(<a\b[^>]*>)(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(html)) {
        val href = tagAttr(m.groupValues[1], "href") ?: continue
        val url = resolveUrl(baseUrl, href) ?: continue
        val text = htmlToText(m.groupValues[2]).lowercase().removePrefix("№").trim()
        if (text == number.lowercase()) return url
        if (byHref == null && Regex("""/(?:$n-?nom|nom-?$n|$n)/?$""").containsMatchIn(url.substringBefore('?').lowercase())) byHref = url
    }
    return byHref
}
