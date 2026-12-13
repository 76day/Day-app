package com.xexqq.diary.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class ChatTest {
    private fun msg(role: Role, text: String, atts: List<Attachment> = emptyList()) = ChatMessage(newId(), role, text, atts, 1L)

    @Test
    fun sseParsing() {
        assertEquals(SseEvent.Delta("При"), parseSseLine("""data: {"choices":[{"delta":{"content":"При"}}]}"""))
        assertEquals(SseEvent.Done, parseSseLine("data: [DONE]"))
        assertEquals(SseEvent.Ignore, parseSseLine(": keep-alive"))
        assertEquals(SseEvent.Ignore, parseSseLine(""))
        assertEquals(SseEvent.Ignore, parseSseLine("""data: {"choices":[{"delta":{"role":"assistant"}}]}"""))
        assertEquals(SseEvent.Ignore, parseSseLine("""data: {"choices":[{"delta":{"content":null}}]}"""))
        assertEquals(SseEvent.Ignore, parseSseLine("data: {oops"))
        assertEquals(SseEvent.Error("Rate limit"), parseSseLine("""data: {"error":{"message":"Rate limit"}}"""))
        assertEquals(SseEvent.Delta("ё\n"), parseSseLine("data: {\"choices\":[{\"delta\":{\"content\":\"ё\\n\"}}]}"))
    }

    @Test
    fun nonStreamingFallback() {
        assertEquals(SseEvent.Delta("Ответ"), parseCompletion("""{"choices":[{"message":{"role":"assistant","content":"Ответ"}}]}"""))
        assertTrue(parseCompletion("not json") is SseEvent.Error)
        assertEquals(SseEvent.Error("bad key"), parseCompletion("""{"error":{"message":"bad key"}}"""))
    }

    @Test
    fun requestBodyTextOnly() {
        val body = JSONObject(buildChatBody("m1", 0.7, 512, "Ты помощник", listOf(msg(Role.USER, "Привет")), true, { null }))
        assertEquals("m1", body.getString("model"))
        assertEquals(true, body.getBoolean("stream"))
        assertEquals(512, body.getInt("max_tokens"))
        assertEquals(0.7, body.getDouble("temperature"), 1e-9)
        val ms = body.getJSONArray("messages")
        assertEquals(2, ms.length())
        assertEquals("system", ms.getJSONObject(0).getString("role"))
        assertEquals("Привет", ms.getJSONObject(1).getString("content"))
    }

    @Test
    fun requestBodyWithImageUsesContentParts() {
        val img = Attachment("a1", AttKind.IMAGE, "p.jpg", text = "распознано", image = "a1.jpg")
        val m = msg(Role.USER, "Что тут?", listOf(img))
        val withVision = JSONObject(buildChatBody("m", 0.2, 100, null, listOf(m), true, { "data:image/jpeg;base64,AAA" }))
        val content = withVision.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,AAA", content.getJSONObject(1).getJSONObject("image_url").getString("url"))
        assertTrue(content.getJSONObject(0).getString("text").contains("распознано"))
        // без vision картинка не уходит, остаётся только распознанный текст
        val noVision = JSONObject(buildChatBody("m", 0.2, 100, null, listOf(m), false, { "data:x" }))
        assertTrue(noVision.getJSONArray("messages").getJSONObject(0).get("content") is String)
    }

    @Test
    fun errorsAndAssistantRepliesInHistory() {
        val hist = listOf(
            msg(Role.USER, "1"),
            ChatMessage("e", Role.ASSISTANT, "сбой", error = true),
            msg(Role.ASSISTANT, "ответ"),
            msg(Role.USER, "2")
        )
        val ms = JSONObject(buildChatBody("m", 1.0, 10, null, hist, false, { null })).getJSONArray("messages")
        assertEquals(listOf("user", "assistant", "user"), (0 until ms.length()).map { ms.getJSONObject(it).getString("role") })
    }

    @Test
    fun longAttachmentIsTruncatedWithNote() {
        val a = Attachment("a", AttKind.TEXT, "book.txt", text = "x".repeat(50_000))
        val t = composeUserText(msg(Role.USER, "вопрос", listOf(a)), 1000)
        assertTrue(t.contains("текст обрезан"))
        assertTrue(t.contains("book.txt"))
        assertTrue(t.endsWith("вопрос"))
        assertTrue(t.length < 1500)
    }

    @Test
    fun historyIsTrimmedButLastMessageAlwaysKept() {
        val big = "я".repeat(40_000)
        val h = listOf(msg(Role.USER, big), msg(Role.ASSISTANT, big), msg(Role.USER, "последнее"))
        val t = trimHistory(h, 50_000)
        assertEquals("последнее", t.last().text)
        assertTrue(t.size < 3)
        assertEquals(1, trimHistory(listOf(msg(Role.USER, big)), 10).size)
    }

    @Test
    fun conversationJsonRoundTripAndCorruption() {
        val c = Conversation(
            "c1", "Тема", 10L, 20L,
            listOf(
                msg(Role.USER, "Вопрос с \"кавычками\"\nи переносом", listOf(Attachment("a", AttKind.PDF, "f.pdf", "текст", null, "обрезан"))),
                ChatMessage("m2", Role.ASSISTANT, "Ответ ✓", error = true, time = 5L)
            )
        )
        val back = conversationFromJson(conversationToJson(c).toString())
        assertEquals(c, back)
        assertNull(conversationFromJson("{broken"))
        assertNull(conversationFromJson("""{"id":"x","messages":[{"id":"1","role":"BOSS","text":""}]}"""))
        val md = exportConversationMarkdown(c) { "дата" }
        assertTrue(md.contains("# Тема") && md.contains("## Вы") && md.contains("## Ассистент") && md.contains("f.pdf"))
    }

    @Test
    fun titles() {
        assertEquals("Новый диалог", titleFrom("   "))
        assertEquals("Привет, мир", titleFrom("  Привет,\n  мир "))
        val t = titleFrom("а".repeat(200))
        assertEquals(TITLE_MAX, t.length)
        assertTrue(t.endsWith("…"))
    }

    @Test
    fun dayContextReflectsCancellationsReplacementsAndHomework() {
        val thu = LocalDate.of(2026, 11, 12)
        val p = DEFAULT_SCHEDULE[3]
        val edits = mapOf(
            ekey(thu, p[0].id) to Edit(cancel = true),
            ekey(thu, p[1].id) to Edit(subject = "Физика", hw = "стр. 5"),
            ekey(thu.plusDays(1), DEFAULT_SCHEDULE[4][0].id) to Edit(hw = "задача 7"),
            ekey(thu.plusDays(1), DEFAULT_SCHEDULE[4][1].id) to Edit(hw = "сделано", done = true),
            ekey(thu.minusDays(7), p[2].id) to Edit(hw = "старое")
        )
        val s = buildDayContext(thu, DEFAULT_SCHEDULE, edits, TimingConfig())
        assertTrue(s.contains("12.11.2026") && s.contains("четверг"))
        assertTrue(s.contains("(урок отменён) Химия"))
        assertTrue(s.contains("08:30–09:15 Физика") && s.contains("замена вместо «Алгебра»") && s.contains("задание: стр. 5"))
        assertTrue(s.contains("- 13.11 Геометрия: задача 7"))
        assertFalse(s.contains("сделано") || s.contains("старое"))
    }

    @Test
    fun dayContextWeekendAndEmpty() {
        val sat = LocalDate.of(2026, 11, 14)
        val s = buildDayContext(sat, DEFAULT_SCHEDULE, emptyMap(), TimingConfig())
        assertTrue(s.contains("суббота"))
        assertFalse(s.contains("Расписание на сегодня"))
    }

    @Test
    fun endpointAndErrors() {
        assertEquals("https://api.x.com/v1/chat/completions", chatEndpoint(" https://api.x.com/v1/ "))
        assertEquals("http://192.168.1.5:1234/v1/chat/completions", chatEndpoint("http://192.168.1.5:1234/v1"))
        assertEquals("https://a.b/v1/chat/completions", chatEndpoint("https://a.b/v1/chat/completions"))
        assertNull(chatEndpoint("api.x.com"))
        assertNull(chatEndpoint("ftp://x.y/z"))
        assertTrue(httpErrorText(401, null).contains("API-ключ"))
        assertTrue(httpErrorText(429, "slow down").contains("slow down"))
        assertTrue(httpErrorText(503, null).contains("503"))
    }
}

class MarkdownTest {
    @Test
    fun blocks() {
        val md = "# Заголовок\n\nТекст с **жирным** и `кодом`.\n\n- один\n- два\n  - вложенный\n\n1. первый\n2) второй\n\n> цитата\n\n---\n"
        val b = parseMarkdown(md)
        assertTrue(b[0] is MdBlock.Heading && (b[0] as MdBlock.Heading).level == 1)
        val p = b[1] as MdBlock.Paragraph
        assertTrue(p.inlines.any { it is MdInline.Bold && it.s == "жирным" })
        assertTrue(p.inlines.any { it is MdInline.Code && it.s == "кодом" })
        val items = b.filterIsInstance<MdBlock.Item>()
        assertEquals(listOf(false, false, false, true, true), items.map { it.ordered })
        assertEquals(1, items[2].indent)
        assertEquals(listOf(1, 2), items.filter { it.ordered }.map { it.number })
        assertTrue(b.any { it is MdBlock.Quote })
        assertTrue(b.last() is MdBlock.Rule)
    }

    @Test
    fun codeBlockAndUnterminatedStream() {
        val b = parseMarkdown("до\n```kotlin\nval x = 1\n**не жирный**\n```\nпосле")
        val c = b.filterIsInstance<MdBlock.CodeBlock>().single()
        assertEquals("kotlin", c.lang)
        assertEquals("val x = 1\n**не жирный**", c.text)
        // во время стриминга закрывающей ``` ещё нет
        val partial = parseMarkdown("```py\nprint(1)").filterIsInstance<MdBlock.CodeBlock>().single()
        assertEquals("print(1)", partial.text)
    }

    @Test
    fun inlineEdgeCases() {
        assertEquals(listOf(MdInline.Text("2 * 3 = 6")), parseInline("2 * 3 = 6"))
        assertEquals(listOf(MdInline.Text("snake_case_name")), parseInline("snake_case_name"))
        assertEquals(listOf(MdInline.Text("**не закрыто")), parseInline("**не закрыто").let { listOf(MdInline.Text((it[0] as MdInline.Text).s + (it.getOrNull(1) as? MdInline.Text)?.s.orEmpty())) })
        val l = parseInline("см. [сайт](https://a.b/c) и *курсив*")
        assertTrue(l.any { it is MdInline.Link && it.url == "https://a.b/c" && it.label == "сайт" })
        assertTrue(l.any { it is MdInline.Italic && it.s == "курсив" })
        assertEquals("см. сайт и курсив", mdPlain(l))
        assertEquals(emptyList<MdBlock>(), parseMarkdown(""))
    }
}

class OcrCacheTest {
    private fun tmp(): File = java.nio.file.Files.createTempDirectory("ocr").toFile()

    @Test
    fun putGetPagesAndClear() {
        val c = OcrCache(tmp())
        val k = ocrKey("content://docs/книга №1.pdf")
        assertEquals(40, k.length)
        assertNull(c.get(k, 3))
        c.put(k, 3, "Третья страница")
        c.put(k, 12, "Двенадцатая")
        c.put(k, 3, "Третья, исправленная")
        assertEquals("Третья, исправленная", c.get(k, 3))
        assertEquals(setOf(3, 12), c.pages(k))
        assertEquals(2, c.count(k))
        assertEquals(emptySet<Int>(), c.pages(ocrKey("other")))
        c.clear(k)
        assertEquals(0, c.count(k))
    }

    @Test
    fun searchIgnoresCaseAndYo() {
        val c = OcrCache(tmp())
        val k = ocrKey("u")
        c.put(k, 0, "Всё про ЁЖИКОВ и ежей. Подробно о Фотосинтезе в листьях растений.")
        c.put(k, 5, "Про фотосинтез ещё раз")
        c.put(k, 7, "Ничего подходящего")
        val hits = c.search(k, "ёжиков")
        assertEquals(listOf(0), hits.map { it.page })
        assertEquals(listOf(0, 5), c.search(k, "ФОТОСИНТЕЗ").map { it.page })
        assertTrue(c.search(k, "фотосинтез")[0].snippet.contains("Фотосинтезе"))
        assertEquals(emptyList<OcrHit>(), c.search(k, "   "))
        assertEquals(emptyList<OcrHit>(), c.search(k, "квант"))
    }

    @Test
    fun snippetHandlesEdges() {
        assertEquals("", snippetAround("abc", "x"))
        assertEquals("abc", snippetAround("abc", "b", 10))
        val s = snippetAround("a".repeat(100) + "ЦЕЛЬ" + "b".repeat(100), "цель", 5)
        assertTrue(s.startsWith("…") && s.endsWith("…") && s.contains("ЦЕЛЬ"))
        assertEquals("ab cd", snippetAround("ab\n\n  cd", "cd", 10))
    }
}

class LocalPromptTest {
    private fun m(role: Role, t: String) = ChatMessage(newId(), role, t)

    @Test
    fun gemmaFormatPutsSystemInFirstUserTurn() {
        val p = buildGemmaPrompt("Будь краток", listOf(m(Role.USER, "Привет"), m(Role.ASSISTANT, "Здравствуй"), m(Role.USER, "Как дела?")), 10_000)
        assertTrue(p.startsWith("<start_of_turn>user\nБудь краток\n\nПривет<end_of_turn>"))
        assertTrue(p.contains("<start_of_turn>model\nЗдравствуй<end_of_turn>"))
        assertTrue(p.endsWith("<start_of_turn>user\nКак дела?<end_of_turn>\n<start_of_turn>model\n"))
        assertEquals(1, Regex("Будь краток").findAll(p).count())
    }

    @Test
    fun budgetDropsOldTurnsAndStartsWithUser() {
        val h = listOf(m(Role.USER, "a".repeat(500)), m(Role.ASSISTANT, "b".repeat(500)), m(Role.USER, "c".repeat(100)))
        val p = buildGemmaPrompt(null, h, 300)
        assertFalse(p.contains("aaaa") || p.contains("bbbb"))
        assertTrue(p.startsWith("<start_of_turn>user\ncccc"))
        // последнее сообщение остаётся, даже если оно одно больше бюджета
        assertTrue(buildGemmaPrompt(null, listOf(m(Role.USER, "z".repeat(900))), 10).contains("zzzz"))
    }

    @Test
    fun errorRepliesAreSkipped() {
        val p = buildGemmaPrompt(null, listOf(m(Role.USER, "q"), ChatMessage("e", Role.ASSISTANT, "сбой", error = true), m(Role.USER, "q2")), 1000)
        assertFalse(p.contains("сбой"))
    }
}

class DocxTest {
    @Test
    fun extractsParagraphsTabsAndEntities() {
        val xml = """<w:document><w:body><w:p><w:r><w:t>Заголовок</w:t></w:r></w:p>
            <w:p><w:r><w:t xml:space="preserve">Это &amp; то </w:t></w:r><w:r><w:tab/><w:t>&lt;b&gt;</w:t></w:r></w:p>
            <w:p><w:r><w:t>Строка</w:t><w:br/><w:t>вторая &#1105;</w:t></w:r></w:p></w:body></w:document>"""
        val t = docxXmlToText(xml)
        val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals("Заголовок", lines[0])
        assertEquals("Это & то <b>", lines[1].replace(Regex("\\s+"), " "))
        assertTrue(t.contains("\t<b>"))
        assertTrue(t.contains("Строка\nвторая ё"))
    }

    @Test
    fun scanDetectionAndLimits() {
        assertTrue(looksLikeScan("  \n ", 5))
        assertTrue(looksLikeScan("x".repeat(50), 10))
        assertFalse(looksLikeScan("слово ".repeat(200), 10))
        assertEquals("abc" to "", limitAttachmentText("abc", 10))
        val (t, note) = limitAttachmentText("a".repeat(100), 10)
        assertEquals(10, t.length)
        assertTrue(note.contains("обрезан"))
    }
}
