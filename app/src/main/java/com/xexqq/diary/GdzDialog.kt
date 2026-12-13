package com.xexqq.diary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.size
import com.xexqq.diary.core.GdzKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Картинка решения по ссылке. Показывается на всю ширину; при ошибке остаётся ссылка на сайт. */
@Composable
private fun RemoteImage(url: String, referer: String, onOpen: () -> Unit) {
    val t = LocalT.current
    val state by produceState<Result<android.graphics.Bitmap?>?>(null, url) {
        value = withContext(Dispatchers.IO) { runCatching { ImageCache.load(url, referer) } }
    }
    val r = state
    when {
        r == null -> Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), color = t.accent, strokeWidth = 2.dp)
        }
        r.getOrNull() != null -> Image(
            r.getOrNull()!!.asImageBitmap(), "Решение", Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.FillWidth
        )
        else -> Tx("Картинка не загрузилась. Откройте решение на сайте.", t.muted, 12.sp, m = Modifier.padding(4.dp))
    }
}

private fun order(r: SourceResult): Int = when (r.status) {
    SrcStatus.FOUND -> 0
    SrcStatus.CHOOSE -> 1
    SrcStatus.SEARCHING, SrcStatus.WAITING -> 2
    SrcStatus.NOT_FOUND -> 3
    SrcStatus.FAILED -> 4
}

/**
 * ГДЗ: одна строка запроса, ниже результаты по каждому сайту. Лучший открыт сразу. Под каждым решением указан источник.
 * Картинка показывается, если на сайте картинка, текст, если на сайте текст.
 */
@Composable
fun GdzDialog(g: GdzController, onClose: () -> Unit, onAsk: (String) -> Unit) {
    val t = LocalT.current
    val uri = LocalUriHandler.current
    var text by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    val shape = RoundedCornerShape(28.dp)
    val sorted = g.results.sortedWith(compareBy<SourceResult> { order(it) }.thenByDescending { it.score })
    val best = sorted.firstOrNull { it.status == SrcStatus.FOUND }

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 680.dp).clip(shape).background(t.bg).panel(shape)
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Tx("ГДЗ", t.ink, 22.sp, FontWeight.Bold)
            Tx("Напишите предмет, класс и номер: приложение проверит 8 сайтов и покажет, где нашлось решение. Источник указан под каждым ответом.", t.muted, 13.sp)
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), colors = fieldColors(), maxLines = 3,
                placeholder = { Tx("найди гдз по русскому языку 11 класс 280 упражнение", t.muted, 13.sp) }
            )
            g.hint?.let { Tx(it, OFF_COLOR, 13.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                DlgBtn("Найти", t.onAccent, t.accent) { open = null; g.search(text) }
                if (g.running) DlgBtn("Остановить", t.ink, t.accent.copy(alpha = .12f)) { g.stop() }
                Spacer(Modifier.weight(1f))
                DlgBtn("Закрыть", t.ink, t.accent.copy(alpha = .12f), onClose)
            }

            sorted.forEach { r ->
                val expanded = (open ?: best?.source?.id) == r.source.id
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.accent.copy(alpha = .08f)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().bounceClick { open = if (expanded) "" else r.source.id },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Tx(r.source.name, t.ink, 15.sp, FontWeight.SemiBold, Modifier.weight(1f))
                        if (r.status == SrcStatus.SEARCHING) CircularProgressIndicator(Modifier.size(14.dp), color = t.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.size(6.dp))
                        Tx(
                            r.status.label,
                            when (r.status) { SrcStatus.FOUND -> VAC_COLOR; SrcStatus.FAILED -> OFF_COLOR; else -> t.muted },
                            12.sp, FontWeight.SemiBold
                        )
                    }
                    if (r.message.isNotEmpty() && r.status != SrcStatus.SEARCHING) Tx(r.message, t.muted, 12.sp)
                    if (r.status == SrcStatus.CHOOSE) {
                        r.books.forEach { b ->
                            Tx(
                                b.title, t.ink, 13.sp, FontWeight.Medium,
                                Modifier.fillMaxWidth().bounceClick { g.chooseBook(r.source, b) }.clip(RoundedCornerShape(10.dp))
                                    .background(t.accent.copy(alpha = .12f)).padding(10.dp)
                            )
                        }
                    }
                    val c = r.content
                    if (r.status == SrcStatus.FOUND && c != null && expanded) {
                        if (c.title.isNotEmpty()) Tx(c.title, t.ink, 14.sp, FontWeight.SemiBold)
                        if (c.kind == GdzKind.IMAGES) {
                            c.images.take(6).forEach { RemoteImage(it, r.source.url) { r.url?.let(uri::openUri) } }
                        } else {
                            SelectionContainer { Tx(c.text, t.ink, 14.sp) }
                        }
                        Tx("Источник: ${r.source.host}", t.muted, 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            r.url?.let { u -> DlgBtn("Открыть на сайте", t.ink, t.accent.copy(alpha = .12f)) { uri.openUri(u) } }
                            if (c.kind == GdzKind.TEXT) DlgBtn("Объяснить с ИИ", t.onAccent, t.accent) { onAsk(c.text) }
                        }
                    } else if (r.url != null && (r.status == SrcStatus.NOT_FOUND || r.status == SrcStatus.CHOOSE)) {
                        DlgBtn("Открыть на сайте", t.ink, t.accent.copy(alpha = .12f)) { uri.openUri(r.url) }
                    }
                }
            }
        }
    }
}
