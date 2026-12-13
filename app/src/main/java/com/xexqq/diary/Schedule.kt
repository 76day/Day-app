package com.xexqq.diary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit as EditIcon
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xexqq.diary.core.*
import java.time.LocalDate

@Immutable
data class Hero(val kicker: String, val title: String, val sub: String, val cur: Int, val pos: Float?)

/** Состояние hero целиком считается по [DayPlan]: отменённые уроки в нём уже выпали, время сдвинуто. */
fun heroState(date: LocalDate, clock: Clock, info: DayInfo, plan: DayPlan, lessonOf: (Slot) -> Lesson, cancelled: Int): Hero {
    val dateText = dateLabel(date)
    if (info.kind != Kind.SCHOOL) return Hero(dateText, info.title, info.note, -1, null)
    if (plan.activeCount == 0) {
        val sub = if (plan.slots.isEmpty()) "В расписании на этот день нет уроков" else "Все уроки отменены"
        return Hero(dateText, "Уроков нет", sub, -1, null)
    }
    if (date != clock.date) {
        val n = plan.activeCount
        return Hero(
            dateText, "$n ${lessonsWord(n)}", "с ${fmt(plan.first)} до ${fmt(plan.last)}" +
                (if (cancelled > 0) ", отменено: $cancelled" else ""), -1, null
        )
    }
    val m = clock.minutes
    val pos = dayProgress(plan, m)
    return when (val ph = phaseAt(plan, m)) {
        is Phase.InLesson -> Hero(
            "Идёт урок", lessonOf(ph.cur).name,
            "Ещё ${ph.minutesLeft} мин" +
                (if (ph.next != null) ". Дальше: ${lessonOf(ph.next).name}" else ". Это последний урок"),
            ph.cur.index, pos
        )
        is Phase.Break -> {
            val l = lessonOf(ph.next)
            Hero("Перемена", l.name, "Через ${ph.minutesTo} мин" + (if (l.room.isNotEmpty()) ", ${room(l.room)}" else ""), -1, pos)
        }
        is Phase.NotStarted -> {
            val l = lessonOf(ph.first)
            Hero("Уроки ещё не начались", l.name, "Первый урок в ${fmt(ph.first.start)}" + (if (l.room.isNotEmpty()) ", ${room(l.room)}" else ""), -1, pos)
        }
        Phase.Finished -> Hero("Уроки закончились", "Можно отдыхать", "Загляни во вкладку «Задания»", -1, null)
        Phase.NoLessons -> Hero(dateText, "Уроков нет", "", -1, null)
    }
}

fun lessonsWord(n: Int): String {
    val m100 = n % 100
    val m10 = n % 10
    return when {
        m100 in 11..14 -> "уроков"
        m10 == 1 -> "урок"
        m10 in 2..4 -> "урока"
        else -> "уроков"
    }
}

@Composable
fun HeroCard(h: Hero, plan: DayPlan, modifier: Modifier = Modifier) {
    val t = LocalT.current
    val g = LocalG.current
    val shape = RoundedCornerShape(LocalCorner.current + 10.dp)
    val fill = remember(t.accent, t.blob2, g) {
        Brush.linearGradient(
            listOf(t.accent.copy(alpha = 1f - .08f * g), lerp(t.accent, t.blob2.copy(alpha = .78f), g))
        )
    }
    val edge = remember(g) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = .85f * g),
                Color.White.copy(alpha = .08f * g),
                Color.White.copy(alpha = .45f * g)
            )
        )
    }
    val pos by animateFloatAsState(h.pos ?: 0f, LocalMotion.current.spec(700), label = "pos")
    Column(modifier.fillMaxWidth().clip(shape).background(fill).border(1.dp, edge, shape).padding(22.dp)) {
        Tx(h.kicker, t.onAccent.copy(alpha = .85f), 14.sp)
        Tx(h.title, t.onAccent, 24.sp, FontWeight.Bold, Modifier.padding(top = 8.dp, bottom = 6.dp))
        if (h.sub.isNotEmpty()) Tx(h.sub, t.onAccent.copy(alpha = .92f))
        if (plan.activeCount > 0) {
            Canvas(Modifier.padding(top = 22.dp).fillMaxWidth().height(20.dp)) {
                val a = plan.first.toFloat()
                val tot = (plan.last - plan.first).toFloat().coerceAtLeast(1f)
                for (sl in plan.active) {
                    drawRoundRect(
                        color = t.onAccent.copy(alpha = if (sl.index == h.cur) 1f else .3f),
                        topLeft = Offset((sl.start - a) / tot * size.width, 5.dp.toPx()),
                        size = Size((sl.end - sl.start) / tot * size.width, 10.dp.toPx()),
                        cornerRadius = CornerRadius(5.dp.toPx())
                    )
                }
                if (h.pos != null) {
                    drawRoundRect(
                        t.onAccent,
                        Offset(pos * size.width - 2.dp.toPx(), 0f),
                        Size(4.dp.toPx(), size.height),
                        CornerRadius(2.dp.toPx())
                    )
                }
            }
        }
    }
}

@Composable
fun HeroSection(
    date: LocalDate, clock: Clock, schedule: List<List<Period>>, timing: TimingConfig,
    edits: SnapshotStateMap<String, Edit>
) {
    val motion = LocalMotion.current
    AnimatedContent(
        targetState = date,
        transitionSpec = { motion.crossfade() },
        label = "hero"
    ) { d ->
        val inf = dayInfo(d, LocalCal.current)
        val plan = if (inf.kind == Kind.SCHOOL) planFor(d, schedule, edits, timing) else DayPlan(emptyList())
        val cancelled = plan.slots.count { !it.active }
        val hero = heroState(d, clock, inf, plan, { sl -> effective(sl.period.lesson, edits[ekey(d, sl.period.id)]) }, cancelled)
        HeroCard(hero, plan)
    }
}

@Composable
fun WeekBar(monday: LocalDate, weekOffset: Int, onWeek: (Int) -> Unit) {
    val t = LocalT.current
    val prevOk = !monday.minusWeeks(1).plusDays(6).isBefore(YEAR_START)
    val nextOk = !monday.plusWeeks(1).isAfter(YEAR_END)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ArrowBtn("‹", prevOk) { onWeek(weekOffset - 1) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Tx(rng(monday, monday.plusDays(4)), t.ink, 17.sp, FontWeight.SemiBold)
                if (weekOffset == 0) Tx("эта неделя", t.muted, 12.sp)
            }
        }
        ArrowBtn("›", nextOk) { onWeek(weekOffset + 1) }
    }
}

@Composable
fun DayTabs(monday: LocalDate, day: Int, today: LocalDate, onDay: (Int) -> Unit) {
    val t = LocalT.current
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0 until 5) {
            val date = monday.plusDays(i.toLong())
            val cal = LocalCal.current
            val info = remember(date, cal) { dayInfo(date, cal) }
            val sel = i == day
            val a by animateFloatAsState(if (sel) 1f else 0f, LocalMotion.current.spec(260), label = "day")
            Column(
                Modifier.weight(1f).bounceClick { onDay(i) }.panel(shape)
                    .background(t.accent.copy(alpha = a))
                    .then(if (date == today && !sel) Modifier.border(1.5.dp, t.accent, shape) else Modifier)
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Tx(SHORT[i], lerp(t.muted, t.onAccent, a), 13.sp)
                Tx("${date.dayOfMonth}", lerp(t.ink, t.onAccent, a), 18.sp, FontWeight.Bold)
                val dot = when (info.kind) {
                    Kind.OFF -> OFF_COLOR
                    Kind.VACATION -> VAC_COLOR
                    else -> Color.Transparent
                }
                Box(Modifier.padding(top = 4.dp).size(6.dp).clip(CircleShape).background(dot))
            }
        }
    }
}

@Composable
fun EditBanner(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalT.current
    Row(
        modifier.fillMaxWidth().panel(cardShape()).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Tx("Режим правок", t.ink, 15.sp, FontWeight.SemiBold)
            Tx("Нажми на урок: отмена, замена, задание, заметка. Ручка слева переставляет уроки.", t.muted, 13.sp)
        }
        Tx(
            "Готово", t.onAccent, 14.sp, FontWeight.SemiBold,
            Modifier.bounceClick(onClick = onDone).clip(RoundedCornerShape(50)).background(t.accent)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun Seg(text: String, selected: Boolean, onClick: () -> Unit) {
    val t = LocalT.current
    Tx(
        text, if (selected) t.onAccent else t.ink, 13.sp, FontWeight.Medium,
        Modifier.bounceClick(onClick = onClick).clip(RoundedCornerShape(50))
            .background(if (selected) t.accent else t.accent.copy(alpha = .12f))
            .padding(horizontal = 14.dp, vertical = 7.dp)
    )
}

@Composable
fun NoLessons(info: DayInfo, modifier: Modifier = Modifier) {
    val t = LocalT.current
    Column(modifier.fillMaxWidth().panel(cardShape()).padding(20.dp)) {
        Tx("Уроков нет", t.muted, 14.sp)
        Tx(info.title, t.ink, 20.sp, FontWeight.Bold, Modifier.padding(top = 4.dp))
        if (info.note.isNotEmpty()) Tx(info.note, t.muted, 14.sp, m = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun Tag(text: String, c: Color) = Tx(
    text, c, 12.sp, FontWeight.Medium,
    Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 2.dp)
)

@Composable
fun LessonCard(
    number: Int, base: Lesson, eff: Lesson, e: Edit?, slot: Slot, isNow: Boolean,
    editMode: Boolean, expanded: Boolean, onClick: () -> Unit, onCheck: (Boolean) -> Unit,
    onBook: (() -> Unit)?, modifier: Modifier = Modifier
) {
    val t = LocalT.current
    val pad = LocalPad.current
    val shape = cardShape()
    val cancelled = !slot.active
    val replaced = eff.name != base.name
    val hw = e?.hw ?: ""
    val note = e?.note ?: ""
    val done = e?.done == true
    Column(
        modifier.fillMaxWidth()
            .alpha(if (cancelled) .6f else 1f)
            .bounceClick(onClick = onClick)
            .panel(shape)
            .then(if (isNow) Modifier.border(2.dp, t.accent, shape) else Modifier)
            .then(if (editMode) Modifier.border(1.5.dp, t.accent.copy(alpha = .55f), shape) else Modifier)
    ) {
        Row(Modifier.fillMaxWidth().padding(pad), verticalAlignment = Alignment.CenterVertically) {
            // Номер урока: просто цифра нейтрального цвета, без цветовой кодировки по предмету
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                Tx("$number", t.muted, 18.sp, FontWeight.SemiBold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Tx(
                    eff.name, t.ink, 16.sp, FontWeight.SemiBold,
                    td = if (cancelled) TextDecoration.LineThrough else null
                )
                if (replaced) Tx("вместо ${base.name}", t.muted, 12.sp)
                if (eff.teacher.isNotEmpty()) Tx(eff.teacher, t.muted, 13.sp)
                if (cancelled || replaced || hw.isNotEmpty() || note.isNotEmpty()) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (cancelled) Tag("Отменён", OFF_COLOR)
                        if (replaced) Tag("Замена", t.accent)
                        if (hw.isNotEmpty()) Tag(if (done) "ДЗ сделано" else "Есть ДЗ", if (done) VAC_COLOR else t.accent)
                        if (note.isNotEmpty()) Tag("Заметка", t.muted)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (slot.active) Tx("${fmt(slot.start)}–${fmt(slot.end)}", t.ink, 15.sp, FontWeight.SemiBold)
                else Tx("без времени", t.muted, 13.sp)
                Tx(room(eff.room), t.muted, 13.sp)
            }
            if (editMode) {
                Spacer(Modifier.width(10.dp))
                Icon(Icons.Default.EditIcon, "Изменить", tint = t.accent, modifier = Modifier.size(20.dp))
            }
        }
        AnimatedVisibility(
            visible = expanded && !editMode,
            enter = LocalMotion.current.expand(),
            exit = LocalMotion.current.shrink()
        ) {
            Column(
                Modifier.padding(start = pad, end = pad, bottom = pad),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (hw.isNotEmpty()) {
                    Tx("Задание", t.muted, 13.sp)
                    Tx(hw, t.ink)
                    Row(Modifier.bounceClick { onCheck(!done) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = done, onCheckedChange = null, colors = checkColors())
                        Tx("Сделано", t.muted)
                    }
                }
                if (note.isNotEmpty()) {
                    Tx("Заметка", t.muted, 13.sp)
                    Tx(note, t.ink)
                }
                if (hw.isEmpty() && note.isEmpty()) {
                    Tx("Заданий и заметок нет. Чтобы добавить, нажми на карандаш вверху.", t.muted, 14.sp)
                }
                if (onBook != null) {
                    Tx(
                        "Открыть учебник", t.onAccent, 15.sp, FontWeight.SemiBold,
                        Modifier.padding(top = 4.dp).bounceClick(onClick = onBook).clip(RoundedCornerShape(50))
                            .background(t.accent).padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

fun LazyListScope.lessonItems(
    date: LocalDate, info: DayInfo, plan: DayPlan, clock: Clock, edits: SnapshotStateMap<String, Edit>,
    editMode: Boolean, opened: String?, onOpen: (String?) -> Unit, onEdit: (String) -> Unit, onBook: (String) -> Unit,
    onCheck: (String, Edit) -> Unit
) {
    if (info.kind != Kind.SCHOOL) {
        item(key = "none") { NoLessons(info, Modifier.appear(0, date)) }
        return
    }
    if (plan.slots.isEmpty()) {
        item(key = "empty") { NoLessons(DayInfo(Kind.SCHOOL, "Уроков нет", "В расписании на этот день нет уроков. Добавь их в режиме правок."), Modifier.appear(0, date)) }
        return
    }
    items(plan.slots, key = { it.period.id }) { sl ->
        val key = ekey(date, sl.period.id)
        val e = edits[key]
        val eff = effective(sl.period.lesson, e)
        val isNow = sl.active && date == clock.date && clock.minutes >= sl.start && clock.minutes < sl.end
        LessonCard(
            sl.index + 1, sl.period.lesson, eff, e, sl, isNow, editMode, opened == sl.period.id,
            onClick = { if (editMode) onEdit(sl.period.id) else onOpen(if (opened == sl.period.id) null else sl.period.id) },
            onCheck = { if (e != null) onCheck(key, e.copy(done = it)) },
            onBook = if (noBook(eff.name)) null else ({ onBook(eff.name) }),
            modifier = Modifier.appear(sl.index, date).animateItem()
        )
    }
}

@Composable
fun DlgBtn(text: String, c: Color, bg: Color, onClick: () -> Unit) = Tx(
    text, c, 15.sp, FontWeight.SemiBold,
    Modifier.bounceClick(onClick = onClick).clip(RoundedCornerShape(50)).background(bg)
        .padding(horizontal = 16.dp, vertical = 10.dp)
)

@Composable
fun EditDialog(
    date: LocalDate, number: Int, base: Lesson, slot: Slot, cur: Edit?,
    onSave: (Edit?) -> Unit, onDismiss: () -> Unit,
    onTemplate: () -> Unit, onMoveDay: () -> Unit, onDelete: () -> Unit
) {
    val t = LocalT.current
    var cancel by remember { mutableStateOf(cur?.cancel == true) }
    var subject by remember { mutableStateOf(cur?.subject ?: "") }
    var teacher by remember { mutableStateOf(cur?.teacher ?: "") }
    var roomT by remember { mutableStateOf(cur?.room ?: "") }
    var hw by remember { mutableStateOf(cur?.hw ?: "") }
    var note by remember { mutableStateOf(cur?.note ?: "") }
    val shape = RoundedCornerShape(28.dp)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 620.dp).clip(shape).background(t.bg).panel(shape)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Tx("Урок $number: ${base.name}", t.ink, 20.sp, FontWeight.Bold)
            Tx(
                dateLabel(date) + if (slot.active && !cancel) ", ${fmt(slot.start)}–${fmt(slot.end)}" else "",
                t.muted, 14.sp
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Tx("Отменить урок", t.ink, 16.sp, FontWeight.SemiBold)
                    Tx("Урок не состоится, следующие сдвинутся", t.muted, 13.sp)
                }
                Switch(checked = cancel, onCheckedChange = { cancel = it }, colors = switchColors())
            }

            Tx("Замена", t.muted, 14.sp, FontWeight.SemiBold, Modifier.padding(top = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TEACHERS.keys.forEach { name ->
                    val sel = subject == name
                    Tx(
                        name, if (sel) t.onAccent else t.ink, 13.sp, FontWeight.Medium,
                        Modifier.bounceClick {
                            subject = if (sel) "" else name
                            teacher = if (sel) "" else (TEACHERS[name] ?: "")
                        }.clip(RoundedCornerShape(50))
                            .background(if (sel) t.accent else t.accent.copy(alpha = .12f))
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            OutlinedTextField(
                subject, { subject = it }, Modifier.fillMaxWidth(),
                label = { Tx("Предмет вместо «${base.name}»", t.muted, 13.sp) },
                singleLine = true, colors = fieldColors()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    teacher, { teacher = it }, Modifier.weight(1f),
                    label = { Tx("Учитель", t.muted, 13.sp) }, singleLine = true, colors = fieldColors()
                )
                OutlinedTextField(
                    roomT, { roomT = it }, Modifier.weight(1f),
                    label = { Tx("Кабинет", t.muted, 13.sp) }, singleLine = true, colors = fieldColors()
                )
            }

            Tx("Задание", t.muted, 14.sp, FontWeight.SemiBold, Modifier.padding(top = 4.dp))
            OutlinedTextField(hw, { hw = it }, Modifier.fillMaxWidth(), minLines = 2, colors = fieldColors())
            Tx("Заметка", t.muted, 14.sp, FontWeight.SemiBold, Modifier.padding(top = 4.dp))
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), colors = fieldColors())

            Tx("В расписании недели (для всех недель)", t.muted, 14.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DlgBtn("Изменить урок", t.ink, t.accent.copy(alpha = .12f), onTemplate)
                DlgBtn("В другой день", t.ink, t.accent.copy(alpha = .12f), onMoveDay)
                DlgBtn("Удалить", Color.White, OFF_COLOR, onDelete)
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DlgBtn("Сбросить", t.muted, Color.Transparent) { onSave(null) }
                Spacer(Modifier.weight(1f))
                DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f)) { onDismiss() }
                DlgBtn("Готово", t.onAccent, t.accent) {
                    val hwT = hw.trim()
                    val sT = subject.trim().let { if (it == base.name) "" else it }
                    val tT = teacher.trim().let { if (sT.isEmpty() && it == base.teacher) "" else it }
                    val rT = roomT.trim().let { if (it == base.room) "" else it }
                    val ed = Edit(
                        cancel, sT, tT, rT, hwT,
                        cur != null && cur.done && cur.hw == hwT && hwT.isNotEmpty(), note.trim()
                    )
                    onSave(if (ed.empty) null else ed)
                }
            }
        }
    }
}

@Composable
fun ScheduleScreen(
    clock: Clock, schedule: List<List<Period>>, timing: TimingConfig,
    onSchedule: (List<List<Period>>) -> Unit, onTiming: (TimingConfig) -> Unit,
    weekOffset: Int, onWeek: (Int) -> Unit, day: Int, onDay: (Int) -> Unit,
    edits: SnapshotStateMap<String, Edit>, editMode: Boolean, onExitEdit: () -> Unit,
    onBook: (String) -> Unit, commit: (String, Edit?) -> Unit
) {
    val wide = LocalWide.current
    val monday = remember(clock.date, weekOffset) {
        clock.date.minusDays((clock.date.dayOfWeek.value - 1).toLong()).plusWeeks(weekOffset.toLong())
    }
    val date = monday.plusDays(day.toLong())
    val cal = LocalCal.current
    val info = remember(date, cal) { dayInfo(date, cal) }
    // Расчёт дня делается в композиции: чтения edits отслеживаются, поэтому отмена и возврат урока пересчитывают время сразу
    val plan = planFor(date, schedule, edits, timing)
    var opened by remember(date) { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    val editor = rememberStructureEditor(day, schedule, timing, edits, onSchedule, onTiming)

    val body: LazyListScope.() -> Unit = {
        if (editMode) {
            editItems(editor, date, info, plan, edits) { editing = it }
        } else {
            lessonItems(
                date, info, plan, clock, edits, editMode, opened,
                { opened = it }, { editing = it }, onBook
            ) { k, e -> commit(k, e) }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (wide) {
            Row(
                Modifier.widthIn(max = 1100.dp).fillMaxSize().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(
                    Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 8.dp + LocalBarInset.current),
                    verticalArrangement = Arrangement.spacedBy(LocalGap.current + 2.dp)
                ) {
                    WeekBar(monday, weekOffset, onWeek)
                    DayTabs(monday, day, clock.date, onDay)
                    HeroSection(date, clock, schedule, timing, edits)
                    if (editMode) EditBanner(onExitEdit)
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp + LocalBarInset.current),
                    verticalArrangement = Arrangement.spacedBy(LocalGap.current)
                ) { body() }
            }
        } else {
            LazyColumn(
                Modifier.widthIn(max = 640.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 8.dp + LocalBarInset.current),
                verticalArrangement = Arrangement.spacedBy(LocalGap.current)
            ) {
                item(key = "week") { WeekBar(monday, weekOffset, onWeek) }
                item(key = "tabs") { DayTabs(monday, day, clock.date, onDay) }
                item(key = "hero") { HeroSection(date, clock, schedule, timing, edits) }
                if (editMode) item(key = "banner") { EditBanner(onExitEdit, Modifier.animateItem()) }
                body()
            }
        }
    }

    val ei = editing
    if (ei != null && info.kind == Kind.SCHOOL) {
        val sl = plan.slots.firstOrNull { it.period.id == ei }
        if (sl != null) {
            val key = ekey(date, ei)
            EditDialog(
                date, sl.index + 1, sl.period.lesson, sl, edits[key],
                onSave = { commit(key, it); editing = null },
                onDismiss = { editing = null },
                onTemplate = { editor.ui.editing = sl.period; editing = null },
                onMoveDay = { editor.ui.moving = sl.period; editing = null },
                onDelete = { editor.ui.deleting = sl.period; editing = null }
            )
        } else {
            editing = null
        }
    }
    StructureDialogs(editor)
}
