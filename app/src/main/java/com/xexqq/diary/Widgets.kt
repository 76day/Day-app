package com.xexqq.diary

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.xexqq.diary.core.Kind
import com.xexqq.diary.core.LessonRow
import com.xexqq.diary.core.RowState
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Номера вкладок приложения, которые открывают виджеты. */
private const val TAB_SCHEDULE = 0
private const val TAB_TASKS = 2

private const val PAD = 12f
private const val GAP = 3f

private fun cp(c: Color) = ColorProvider(c)

/** Общая рамка: фон в стиле приложения, отступы, нажатие открывает приложение на нужной вкладке. */
@Composable
private fun Frame(st: WidgetStyle, tab: Int, hero: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val ctx = LocalContext.current
    val size = LocalSize.current
    val density = ctx.resources.displayMetrics.density
    val bmp = remember(size, st, hero) { WidgetBackdrop.render(st, size.width.value, size.height.value, density, hero) }
    Column(
        GlanceModifier.fillMaxSize().background(ImageProvider(bmp)).padding(PAD.dp)
            .clickable(actionStartActivity(Intent(ctx, MainActivity::class.java).putExtra("tab", tab))),
        content = content
    )
}

@Composable
private fun T(
    text: String, color: Color, size: Float, st: WidgetStyle, bold: Boolean = false, strike: Boolean = false,
    modifier: GlanceModifier = GlanceModifier, maxLines: Int = 1
) {
    Text(
        text, modifier,
        style = TextStyle(
            color = cp(color), fontSize = (size * st.fontScale).sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            textDecoration = if (strike) TextDecoration.LineThrough else TextDecoration.None
        ),
        maxLines = maxLines
    )
}

/** Как поместить [count] строк в [avail] dp: сколько показать и какой высоты каждая (растягиваем, но не слишком). */
private class Fit(val show: Int, val rowH: Float)

private fun fitRows(count: Int, avail: Float, minRow: Float, maxRow: Float, reserveMore: Float): Fit {
    if (count == 0) return Fit(0, minRow)
    var show = floor(avail / minRow).toInt().coerceAtLeast(1)
    if (count > show) {
        // не всё влезает: оставляем место под строку «и ещё N»
        show = floor((avail - reserveMore) / minRow).toInt().coerceAtLeast(1)
    }
    show = min(show, count)
    val h = ((if (count > show) avail - reserveMore else avail) / show).coerceIn(minRow, maxRow)
    return Fit(show, h)
}

@Composable
private fun EmptyMessage(st: WidgetStyle, title: String, sub: String, onHero: Boolean = false) {
    val ink = if (onHero) st.onAccent else st.ink
    val muted = if (onHero) st.onAccent.copy(alpha = .8f) else st.muted
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(title, ink, 16f, st, bold = true, maxLines = 2)
            if (sub.isNotEmpty()) T(sub, muted, 12f, st, maxLines = 2)
        }
    }
}

// ---------- Сегодня ----------

class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent { TodayContent(snap) }
    }
}

@Composable
private fun TodayContent(snap: WidgetSnapshot) {
    val st = snap.style
    val m = snap.today
    val size = LocalSize.current
    val fs = st.fontScale
    val headerH = 38f * fs
    val avail = size.height.value - 2 * PAD - headerH - 4f
    val fit = fitRows(m.rows.size, avail, minRow = 27f * fs + GAP, maxRow = 40f * fs + GAP, reserveMore = 16f * fs)
    Frame(st, TAB_SCHEDULE) {
        Column(GlanceModifier.fillMaxWidth().height(headerH.dp)) {
            T(m.title, st.ink, 18f, st, bold = true)
            T(m.subtitle, st.muted, 11f, st, maxLines = 1)
        }
        Spacer(GlanceModifier.height(4.dp))
        if (m.rows.isEmpty()) {
            EmptyMessage(st, m.message.ifEmpty { "Уроков нет" }, "")
        } else {
            m.rows.take(fit.show).forEach { LessonChip(it, st, fit.rowH - GAP) ; Spacer(GlanceModifier.height(GAP.dp)) }
            if (m.rows.size > fit.show) T("и ещё ${m.rows.size - fit.show}", st.muted, 11f, st)
        }
    }
}

@Composable
private fun LessonChip(r: LessonRow, st: WidgetStyle, h: Float) {
    val now = r.state == RowState.NOW
    val faded = r.state == RowState.DONE || r.state == RowState.CANCELLED
    val bg = when (r.state) {
        RowState.NOW -> st.accent
        RowState.DONE, RowState.CANCELLED -> st.card.copy(alpha = st.card.alpha * .55f)
        RowState.NORMAL -> st.card
    }
    val ink = if (now) st.onAccent else if (faded) st.muted else st.ink
    val sub = if (now) st.onAccent.copy(alpha = .85f) else st.muted
    Row(
        GlanceModifier.fillMaxWidth().height(h.dp).background(cp(bg)).cornerRadius(12.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        T("${r.number}", sub, 12f, st, bold = now, modifier = GlanceModifier.width(18.dp))
        T(r.name, ink, 14f, st, bold = now, strike = r.state == RowState.CANCELLED, modifier = GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(6.dp))
        T(r.time, sub, 12f, st)
    }
}

class TodayReceiver : DiaryReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}

// ---------- Следующий урок ----------

class NextLessonWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent { NextContent(snap) }
    }
}

@Composable
private fun NextContent(snap: WidgetSnapshot) {
    val st = snap.style
    val n = snap.next
    val size = LocalSize.current
    // на низком виджете шрифты меньше, чтобы всё помещалось
    val compact = size.height.value < 110f
    val titleSize = if (compact) 17f else 22f
    Frame(st, TAB_SCHEDULE, hero = true) {
        Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            T(n.kicker, st.onAccent.copy(alpha = .8f), 12f, st, maxLines = 1)
            Spacer(GlanceModifier.height(2.dp))
            T(n.title, st.onAccent, titleSize, st, bold = true, maxLines = if (compact) 1 else 2)
            if (n.sub.isNotEmpty()) {
                Spacer(GlanceModifier.height(2.dp))
                T(n.sub, st.onAccent.copy(alpha = .88f), 13f, st, maxLines = if (compact) 1 else 2)
            }
            val p = n.progress
            if (p != null) {
                Spacer(GlanceModifier.height(if (compact) 6.dp else 10.dp))
                LinearProgressIndicator(
                    progress = p, modifier = GlanceModifier.fillMaxWidth(),
                    color = cp(st.onAccent), backgroundColor = cp(st.onAccent.copy(alpha = .28f))
                )
            }
        }
    }
}

class NextLessonReceiver : DiaryReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NextLessonWidget()
}

// ---------- Задания ----------

class TasksWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent { TasksContent(snap) }
    }
}

@Composable
private fun TasksContent(snap: WidgetSnapshot) {
    val st = snap.style
    val t = snap.tasks
    val size = LocalSize.current
    val fs = st.fontScale
    val headerH = 28f * fs
    val avail = size.height.value - 2 * PAD - headerH - 4f
    val fit = fitRows(t.lines.size, avail, minRow = 38f * fs + GAP, maxRow = 52f * fs + GAP, reserveMore = 16f * fs)
    Frame(st, TAB_TASKS) {
        Row(GlanceModifier.fillMaxWidth().height(headerH.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Задания", st.ink, 18f, st, bold = true, modifier = GlanceModifier.defaultWeight())
            if (t.total > 0) {
                Box(
                    GlanceModifier.background(cp(st.accent)).cornerRadius(10.dp).padding(horizontal = 8.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) { T("${t.total}", st.onAccent, 12f, st, bold = true) }
            }
        }
        Spacer(GlanceModifier.height(4.dp))
        if (t.lines.isEmpty()) {
            EmptyMessage(st, "Всё сделано", "Невыполненных заданий нет")
        } else {
            t.lines.take(fit.show).forEach { l ->
                Row(
                    GlanceModifier.fillMaxWidth().height((fit.rowH - GAP).dp).background(cp(st.card)).cornerRadius(12.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    T(l.when_, st.accent, 11f, st, bold = true, modifier = GlanceModifier.width(54.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        T(l.subject, st.ink, 13f, st, bold = true)
                        T(l.text, st.muted, 12f, st)
                    }
                }
                Spacer(GlanceModifier.height(GAP.dp))
            }
            if (t.total > fit.show) T("и ещё ${t.total - fit.show}", st.muted, 11f, st)
        }
    }
}

class TasksReceiver : DiaryReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TasksWidget()
}

// ---------- Неделя ----------

class WeekWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent { WeekContent(snap) }
    }
}

@Composable
private fun WeekContent(snap: WidgetSnapshot) {
    val st = snap.style
    val size = LocalSize.current
    val narrow = size.width.value < 250f
    val tall = size.height.value >= 110f
    Frame(st, TAB_SCHEDULE) {
        Row(GlanceModifier.fillMaxSize()) {
            snap.week.forEachIndexed { i, d ->
                if (i > 0) Spacer(GlanceModifier.width(4.dp))
                val bg = if (d.today) st.accent else st.card
                val ink = if (d.today) st.onAccent else st.ink
                val sub = if (d.today) st.onAccent.copy(alpha = .85f) else st.muted
                // у колонки только вес и высота: если добавить fillMaxWidth, вес перестаёт делить ширину поровну
                Column(
                    GlanceModifier.defaultWeight().fillMaxHeight().background(cp(bg)).cornerRadius(14.dp).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    T(d.short, sub, 11f, st)
                    T("${d.dayNum}", ink, 18f, st, bold = true)
                    if (tall) Spacer(GlanceModifier.height(4.dp))
                    if (d.count > 0) {
                        T("${d.count}", if (d.today) st.onAccent else st.accent, 16f, st, bold = true)
                        if (!narrow && tall) T(d.first, sub, 10f, st)
                    } else {
                        T(d.label, if (d.kind == Kind.SCHOOL) sub else if (d.today) st.onAccent else st.accent, 10f, st, maxLines = 2)
                    }
                }
            }
        }
    }
}

class WeekReceiver : DiaryReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeekWidget()
}

/** Общая часть: при установке и плановом обновлении системы ставим точное обновление на ближайший урок. */
abstract class DiaryReceiver : GlanceAppWidgetReceiver() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetRefresh.scheduleAsync(context)
    }
}
