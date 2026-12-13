package com.xexqq.diary.core

import androidx.compose.runtime.Immutable

@Immutable
sealed interface MdInline {
    data class Text(val s: String) : MdInline
    data class Bold(val s: String) : MdInline
    data class Italic(val s: String) : MdInline
    data class Code(val s: String) : MdInline
    data class Link(val label: String, val url: String) : MdInline
}

@Immutable
sealed interface MdBlock {
    data class Heading(val level: Int, val inlines: List<MdInline>) : MdBlock
    data class Paragraph(val inlines: List<MdInline>) : MdBlock
    data class CodeBlock(val lang: String, val text: String) : MdBlock
    data class Item(val ordered: Boolean, val number: Int, val indent: Int, val inlines: List<MdInline>) : MdBlock
    data class Quote(val inlines: List<MdInline>) : MdBlock
    data object Rule : MdBlock
}

private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
private val BULLET = Regex("^(\\s*)[-*+]\\s+(.*)$")
private val ORDERED = Regex("^(\\s*)(\\d{1,3})[.)]\\s+(.*)$")
private val RULE = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")

/**
 * Небольшой markdown для ответов модели: заголовки, списки, цитаты, блоки кода, **жирный**, *курсив*, `код`, [ссылки](url).
 * Работает и на недописанном тексте во время стриминга: незакрытый блок кода просто остаётся кодом до конца.
 */
fun parseMarkdown(src: String): List<MdBlock> {
    val out = ArrayList<MdBlock>()
    val lines = src.replace("\r\n", "\n").split("\n")
    var i = 0
    val para = StringBuilder()
    fun flush() {
        if (para.isNotEmpty()) {
            out.add(MdBlock.Paragraph(parseInline(para.toString().trim())))
            para.setLength(0)
        }
    }
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            flush()
            val lang = trimmed.removePrefix("```").trim()
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                if (code.isNotEmpty()) code.append('\n')
                code.append(lines[i])
                i++
            }
            out.add(MdBlock.CodeBlock(lang, code.toString()))
            i++
            continue
        }
        if (line.isBlank()) {
            flush(); i++; continue
        }
        val h = HEADING.matchEntire(line)
        val ol = ORDERED.matchEntire(line)
        val ul = BULLET.matchEntire(line)
        when {
            RULE.matches(line) -> { flush(); out.add(MdBlock.Rule) }
            h != null -> { flush(); out.add(MdBlock.Heading(h.groupValues[1].length, parseInline(h.groupValues[2].trim()))) }
            ol != null -> {
                flush()
                out.add(MdBlock.Item(true, ol.groupValues[2].toInt(), ol.groupValues[1].length / 2, parseInline(ol.groupValues[3].trim())))
            }
            ul != null -> {
                flush()
                out.add(MdBlock.Item(false, 0, ul.groupValues[1].length / 2, parseInline(ul.groupValues[2].trim())))
            }
            trimmed.startsWith(">") -> { flush(); out.add(MdBlock.Quote(parseInline(trimmed.removePrefix(">").trim()))) }
            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(line.trim())
            }
        }
        i++
    }
    flush()
    return out
}

fun parseInline(s: String): List<MdInline> {
    val out = ArrayList<MdInline>()
    val buf = StringBuilder()
    fun flush() {
        if (buf.isNotEmpty()) {
            out.add(MdInline.Text(buf.toString()))
            buf.setLength(0)
        }
    }
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            c == '`' -> {
                val e = s.indexOf('`', i + 1)
                if (e > i + 1) { flush(); out.add(MdInline.Code(s.substring(i + 1, e))); i = e + 1 } else { buf.append(c); i++ }
            }
            c == '*' && s.startsWith("**", i) -> {
                val e = s.indexOf("**", i + 2)
                if (e > i + 2) { flush(); out.add(MdInline.Bold(s.substring(i + 2, e))); i = e + 2 } else { buf.append("**"); i += 2 }
            }
            (c == '*' || c == '_') && i + 1 < s.length && !s[i + 1].isWhitespace() && (i == 0 || !s[i - 1].isLetterOrDigit()) -> {
                val e = s.indexOf(c, i + 1)
                if (e > i + 1 && !s[e - 1].isWhitespace() && (e + 1 >= s.length || !s[e + 1].isLetterOrDigit())) {
                    flush(); out.add(MdInline.Italic(s.substring(i + 1, e))); i = e + 1
                } else { buf.append(c); i++ }
            }
            c == '[' -> {
                val close = s.indexOf(']', i + 1)
                if (close > i && close + 1 < s.length && s[close + 1] == '(') {
                    val end = s.indexOf(')', close + 2)
                    if (end > close + 2) {
                        flush()
                        out.add(MdInline.Link(s.substring(i + 1, close), s.substring(close + 2, end)))
                        i = end + 1
                    } else { buf.append(c); i++ }
                } else { buf.append(c); i++ }
            }
            else -> { buf.append(c); i++ }
        }
    }
    flush()
    return out
}

/** Простой текст без разметки: для копирования ответа и для экспорта. */
fun mdPlain(inlines: List<MdInline>): String = inlines.joinToString("") {
    when (it) {
        is MdInline.Text -> it.s
        is MdInline.Bold -> it.s
        is MdInline.Italic -> it.s
        is MdInline.Code -> it.s
        is MdInline.Link -> it.label
    }
}
