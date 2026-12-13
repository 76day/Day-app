package com.xexqq.diary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xexqq.diary.core.CountryDef
import com.xexqq.diary.core.Edit
import com.xexqq.diary.core.Kind
import com.xexqq.diary.core.RegionDef
import com.xexqq.diary.core.YEAR_END
import com.xexqq.diary.core.YEAR_START
import com.xexqq.diary.core.dayInfo
import com.xexqq.diary.core.searchRegions
import com.xexqq.diary.core.upcomingBreaks
import com.xexqq.diary.core.Period
import com.xexqq.diary.core.TimingConfig
import com.xexqq.diary.core.fmt
import com.xexqq.diary.core.planFor
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlin.math.min

/** Сетка всегда из 6 строк: высота календаря не зависит от месяца, поэтому ничего не «ездит» при переключении. */
private const val GRID_ROWS = 6

@Composable
fun CalendarScreen(
    timing: TimingConfig, schedule: List<List<Period>>, edits: Map<String, Edit>, clock: Clock,
    regionId: String, onRegion: (String) -> Unit
) {
    val today = clock.date
    val first = YEAR_START.withDayOfMonth(1)
    val last = YEAR_END.withDayOfMonth(1)
    val start = today.withDayOfMonth(1).let { if (it.isBefore(first)) first else if (it.isAfter(last)) last else it }
    var month by remember { mutableStateOf(start) }
    var sel by remember { mutableStateOf(today) }
    var picker by remember { mutableStateOf(false) }
    val onChip = { picker = true }

    val imeInsets = WindowInsets.ime
    val imeDensity = LocalDensity.current
    val imeOpen by remember { derivedStateOf { imeInsets.getBottom(imeDensity) > 0 } }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Пока открыта клавиатура, держим высоту, которая была до неё: календарь не должен сжиматься и прыгать
        var frozen by remember { mutableStateOf<Dp?>(null) }
        val h: Dp = (if (imeOpen) (frozen ?: maxHeight) else maxHeight) - LocalBarInset.current
        SideEffect { if (!imeOpen) frozen = maxHeight }

        if (maxWidth >= 600.dp) {
            // Планшет, ландшафт, складной экран: сетка делит высоту на себя и целиком помещается без прокрутки
            Row(
                Modifier.widthIn(max = 1100.dp).fillMaxWidth().height(h).padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                CalendarGrid(
                    month, { month = it }, sel, { sel = it }, today, fit = true, onChip = onChip,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) { CalendarDetails(sel, today, timing, schedule, edits) }
            }
        } else {
            // Телефон: квадратные ячейки, прокрутка появляется только если содержимое реально не влезает
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().height(h).verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CalendarGrid(month, { month = it }, sel, { sel = it }, today, fit = false, onChip = onChip, modifier = Modifier.fillMaxWidth())
                CalendarDetails(sel, today, timing, schedule, edits)
            }
        }
    }

    if (picker) RegionDialog(regionId, { onRegion(it); picker = false }, { picker = false })
}

@Composable
fun CalendarGrid(
    month: LocalDate, onMonth: (LocalDate) -> Unit, sel: LocalDate, onSel: (LocalDate) -> Unit, today: LocalDate,
    fit: Boolean, onChip: () -> Unit, modifier: Modifier = Modifier
) {
    val t = LocalT.current
    val cal = LocalCal.current
    val motion = LocalMotion.current
    val prevOk = month.isAfter(YEAR_START.withDayOfMonth(1))
    val nextOk = month.isBefore(YEAR_END.withDayOfMonth(1))
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Регион: от него зависят каникулы и выходные во всём календаре
        Row(
            Modifier.fillMaxWidth().bounceClick(onClick = onChip).clip(RoundedCornerShape(50))
                .background(t.accent.copy(alpha = .12f)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tx("Регион", t.muted, 13.sp)
            Spacer(Modifier.width(8.dp))
            Tx(cal.title, t.ink, 14.sp, FontWeight.SemiBold, Modifier.weight(1f))
            Tx("▾", t.muted, 14.sp)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ArrowBtn("‹", prevOk) { onMonth(month.minusMonths(1)) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val name = month.month.getDisplayName(TextStyle.FULL_STANDALONE, RU).replaceFirstChar { it.uppercase() }
                Tx("$name ${month.year}", t.ink, 18.sp, FontWeight.SemiBold)
            }
            ArrowBtn("›", nextOk) { onMonth(month.plusMonths(1)) }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEach { w ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Tx(w, t.muted, 13.sp, FontWeight.Medium) }
            }
        }
        AnimatedContent(
            targetState = month,
            modifier = if (fit) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth(),
            transitionSpec = { motion.slide(if (targetState.isAfter(initialState)) 1 else -1) },
            label = "month"
        ) { m ->
            MonthCells(m, sel, onSel, today, fit, if (fit) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(
                t.accent.copy(alpha = .35f) to "Уроки",
                VAC_COLOR.copy(alpha = .6f) to "Каникулы",
                OFF_COLOR.copy(alpha = .6f) to "Праздник"
            ).forEach { (c, s) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(c))
                    Spacer(Modifier.width(6.dp))
                    Tx(s, t.muted, 13.sp)
                }
            }
        }
    }
}

@Composable
fun MonthCells(
    m: LocalDate, sel: LocalDate, onSel: (LocalDate) -> Unit, today: LocalDate, fit: Boolean, modifier: Modifier
) {
    val lead = m.dayOfWeek.value - 1
    val dim = m.lengthOfMonth()
    BoxWithConstraints(modifier.panel(cardShape()).padding(6.dp)) {
        val cellW = maxWidth / 7
        val cellH = if (fit) maxHeight / GRID_ROWS else cellW
        // Размер цифры берём от меньшей стороны ячейки, чтобы текст не обрезался ни на планшете, ни в split-screen
        val textSp: TextUnit = (min(cellW.value, cellH.value) * 0.36f).coerceIn(11f, 26f).sp
        Column(if (fit) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            for (r in 0 until GRID_ROWS) {
                Row(if (fit) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth()) {
                    for (c in 0 until 7) {
                        val n = r * 7 + c - lead + 1
                        val cellMod = if (fit) Modifier.weight(1f).fillMaxHeight() else Modifier.weight(1f).aspectRatio(1f)
                        if (n < 1 || n > dim) {
                            Spacer(cellMod)
                        } else {
                            DayCell(m.withDayOfMonth(n), n, sel, today, onSel, cellMod, textSp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DayCell(
    date: LocalDate, n: Int, sel: LocalDate, today: LocalDate, onSel: (LocalDate) -> Unit,
    modifier: Modifier, textSp: TextUnit
) {
    val t = LocalT.current
    val cal = LocalCal.current
    val info = remember(date, cal) { dayInfo(date, cal) }
    val bg = when (info.kind) {
        Kind.SCHOOL -> t.accent.copy(alpha = .14f)
        Kind.VACATION -> VAC_COLOR.copy(alpha = .30f)
        Kind.OFF -> OFF_COLOR.copy(alpha = .30f)
        else -> Color.Transparent
    }
    val ring = when {
        date == today -> t.accent
        date == sel -> t.ink
        else -> Color.Transparent
    }
    val cell = RoundedCornerShape(12.dp)
    Box(
        modifier.padding(2.dp).clip(cell).background(bg).border(2.dp, ring, cell).clickable { onSel(date) },
        contentAlignment = Alignment.Center
    ) {
        val faded = info.kind == Kind.WEEKEND || info.kind == Kind.OUT
        Tx(
            "$n", if (faded) t.muted else t.ink, textSp,
            if (date == today) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
fun CalendarDetails(
    sel: LocalDate, today: LocalDate, timing: TimingConfig, schedule: List<List<Period>>, edits: Map<String, Edit>
) {
    val t = LocalT.current
    val shape = cardShape()
    val cal = LocalCal.current
    val info = dayInfo(sel, cal)
    Column(Modifier.fillMaxWidth().panel(shape).padding(16.dp)) {
        Tx(dateLabel(sel) + " " + sel.year, t.muted, 14.sp)
        Tx(info.title, t.ink, 20.sp, FontWeight.Bold, Modifier.padding(top = 4.dp))
        if (info.kind == Kind.SCHOOL) {
            val plan = planFor(sel, schedule, edits, timing)
            val cancelled = plan.slots.count { !it.active }
            val text = when {
                plan.slots.isEmpty() -> "В расписании на этот день нет уроков"
                plan.activeCount == 0 -> "Все уроки отменены"
                else -> "${plan.activeCount} ${lessonsWord(plan.activeCount)}, с ${fmt(plan.first)} до ${fmt(plan.last)}" +
                    (if (cancelled > 0) ", отменено: $cancelled" else "")
            }
            Tx(text, t.ink, m = Modifier.padding(top = 4.dp))
        }
        if (info.note.isNotEmpty()) Tx(info.note, t.muted, 14.sp, m = Modifier.padding(top = 4.dp))
    }
    Tx("Ближайшие каникулы и выходные", t.muted, 14.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
    upcomingBreaks(cal, today, 6).forEach { e ->
        val lbl = if (e.has(today)) "идёт сейчас" else "через ${ChronoUnit.DAYS.between(today, e.from)} дн."
        Column(Modifier.fillMaxWidth().panel(shape).padding(14.dp)) {
            Tx(e.title, t.ink, 16.sp, FontWeight.SemiBold)
            Tx("${rng(e.from, e.to)}, $lbl", t.muted, 14.sp)
            if (e.note.isNotEmpty()) Tx(e.note, t.muted, 12.sp)
        }
    }
    // Откуда данные: честно говорим, что внесено, а что нет
    Tx(cal.schoolNote, t.muted, 12.sp, m = Modifier.padding(top = 4.dp))
    if (cal.holidayNote.isNotEmpty()) Tx(cal.holidayNote, t.muted, 12.sp)
}

/** Выбор страны и региона. Если в регионе нет своих праздников, действует календарь страны. */
@Composable
fun RegionDialog(currentId: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val t = LocalT.current
    var query by remember { mutableStateOf("") }
    val groups = remember(query) { searchRegions(query) }
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(shape).background(t.bg).panel(shape).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Tx("Регион", t.ink, 20.sp, FontWeight.Bold)
            Tx("От региона зависят каникулы и выходные. Где нет региональных праздников, действует календарь страны.", t.muted, 13.sp)
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(),
                placeholder = { Tx("Страна или город", t.muted, 14.sp) }
            )
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (groups.isEmpty()) item { Tx("Ничего не найдено", t.muted, 14.sp, m = Modifier.padding(8.dp)) }
                groups.forEach { (country, regions) ->
                    item(key = "c-" + country.id) {
                        Tx(country.name, t.muted, 13.sp, FontWeight.SemiBold, Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp))
                    }
                    items(regions, key = { it.id }) { r ->
                        val sel = r.id == currentId
                        Row(
                            Modifier.fillMaxWidth().bounceClick { onPick(r.id) }.clip(RoundedCornerShape(12.dp))
                                .background(if (sel) t.accent.copy(alpha = .16f) else Color.Transparent)
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Tx(r.name, t.ink, 15.sp, if (sel) FontWeight.SemiBold else FontWeight.Normal, Modifier.weight(1f))
                            if (r.extraOff.isNotEmpty()) Tx("свои выходные", t.muted, 11.sp)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                DlgBtn("Закрыть", t.ink, t.accent.copy(alpha = .12f), onDismiss)
            }
        }
    }
}
