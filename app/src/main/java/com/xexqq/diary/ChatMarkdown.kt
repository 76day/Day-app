package com.xexqq.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xexqq.diary.core.MdBlock
import com.xexqq.diary.core.MdInline
import com.xexqq.diary.core.parseMarkdown

/** Очень длинные ответы во время стриминга рисуем простым текстом: разбор markdown на каждый кусок дорог. */
private const val PLAIN_ABOVE = 24_000

private fun List<MdInline>.toAnnotated(linkColor: Color, codeBg: Color): AnnotatedString = buildAnnotatedString {
    for (i in this@toAnnotated) {
        when (i) {
            is MdInline.Text -> append(i.s)
            is MdInline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(i.s) }
            is MdInline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(i.s) }
            is MdInline.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(i.s) }
            is MdInline.Link -> {
                // Открываем только обычные веб-ссылки: адрес приходит от модели и не должен запускать чужие схемы
                if (i.url.startsWith("https://") || i.url.startsWith("http://")) {
                    withLink(LinkAnnotation.Url(i.url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) {
                        append(i.label)
                    }
                } else {
                    append(i.label)
                }
            }
        }
    }
}

@Composable
fun MarkdownText(src: String, color: Color, modifier: Modifier = Modifier) {
    val t = LocalT.current
    if (src.length > PLAIN_ABOVE) {
        Text(src, modifier, color = color, fontSize = 16.sp)
        return
    }
    val blocks = remember(src) { parseMarkdown(src) }
    val codeBg = t.accent.copy(alpha = .12f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in blocks) {
            when (b) {
                is MdBlock.Heading -> Text(
                    b.inlines.toAnnotated(t.accent, codeBg), color = color, fontWeight = FontWeight.Bold,
                    fontSize = when (b.level) { 1 -> 22.sp; 2 -> 20.sp; 3 -> 18.sp; else -> 16.sp },
                    modifier = Modifier.padding(top = 4.dp)
                )
                is MdBlock.Paragraph -> Text(b.inlines.toAnnotated(t.accent, codeBg), color = color, fontSize = 16.sp, lineHeight = 22.sp)
                is MdBlock.Item -> Row(Modifier.padding(start = (b.indent * 14).dp)) {
                    Text(if (b.ordered) "${b.number}." else "•", color = t.muted, fontSize = 16.sp, modifier = Modifier.width(24.dp))
                    Text(b.inlines.toAnnotated(t.accent, codeBg), color = color, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f))
                }
                is MdBlock.Quote -> Row(Modifier.fillMaxWidth()) {
                    Box(Modifier.width(3.dp).height(20.dp).background(t.accent.copy(alpha = .6f)))
                    Text(
                        b.inlines.toAnnotated(t.accent, codeBg), color = t.muted, fontSize = 15.sp,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
                is MdBlock.CodeBlock -> Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(codeBg)
                        .horizontalScroll(rememberScrollState()).padding(10.dp)
                ) {
                    Text(b.text, color = color, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp)
                }
                MdBlock.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
            }
        }
    }
}
