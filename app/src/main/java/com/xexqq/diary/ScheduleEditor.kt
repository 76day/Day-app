package com.xexqq.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import com.xexqq.diary.core.Edit
import com.xexqq.diary.core.DayInfo
import com.xexqq.diary.core.DayPlan
import com.xexqq.diary.core.Kind
import com.xexqq.diary.core.Slot
import com.xexqq.diary.core.effective
import com.xexqq.diary.core.ekey
import com.xexqq.diary.core.Lesson
import com.xexqq.diary.core.MAX_LESSONS_PER_DAY
import com.xexqq.diary.core.Period
import com.xexqq.diary.core.TEACHERS
import com.xexqq.diary.core.TimingConfig
import com.xexqq.diary.core.DAYS
import com.xexqq.diary.core.SHORT
import com.xexqq.diary.core.fmt
import com.xexqq.diary.core.moved
import com.xexqq.diary.core.movedAcross
import com.xexqq.diary.core.newPeriodId
import com.xexqq.diary.core.parseEkey
import com.xexqq.diary.core.planDay
import com.xexqq.diary.core.room
import com.xexqq.diary.core.withDay
import java.time.LocalDate

private val ROW_H = 64.dp

/** Состояние интерфейса редактора: переживает перерисовки, пока открыт экран. */
@Stable
class StructureUi {
    var dragId by mutableStateOf<String?>(null)
    var dragY by mutableFloatStateOf(0f)
    var editing by mutableStateOf<Period?>(null)
    var adding by mutableStateOf(false)
    var deleting by mutableStateOf<Period?>(null)
    var moving by mutableStateOf<Period?>(null)
}

/** Данные редактора за текущую перерисовку + функции изменения расписания. Пересоздаётся дёшево. */
class StructureEditor(
    val ui: StructureUi,
    val day: Int,
    val schedule: List<List<Period>>,
    val timing: TimingConfig,
    val edits: Map<String, Edit>,
    private val onSchedule: (List<List<Period>>) -> Unit,
    val onTiming: (TimingConfig) -> Unit
) {
    val periods: List<Period> get() = schedule.getOrNull(day).orEmpty()

    fun move(from: Int, to: Int) = onSchedule(schedule.withDay(day, periods.moved(from, to)))

    fun upsert(p: Period) {
        val cur = periods
        val i = cur.indexOfFirst { it.id == p.id }
        val next = if (i >= 0) cur.toMutableList().also { it[i] = p } else if (cur.size < MAX_LESSONS_PER_DAY) cur + p else cur
        onSchedule(schedule.withDay(day, next))
    }

    fun delete(p: Period) = onSchedule(schedule.withDay(day, periods.filter { it.id != p.id }))

    fun moveToDay(p: Period, target: Int): Boolean {
        val i = periods.indexOfFirst { it.id == p.id }
        if (i < 0) return false
        val res = schedule.movedAcross(day, i, target, schedule[target].size) ?: return false
        onSchedule(res)
        return true
    }

    /** Сколько заданий и заметок привязано к уроку: при удалении они перестанут показываться у урока. */
    fun linkedCount(p: Period): Int = edits.count { (k, e) ->
        parseEkey(k)?.periodId == p.id && (e.hw.isNotEmpty() || e.note.isNotEmpty())
    }
}

@Composable
fun rememberStructureEditor(
    day: Int, schedule: List<List<Period>>, timing: TimingConfig, edits: Map<String, Edit>,
    onSchedule: (List<List<Period>>) -> Unit, onTiming: (TimingConfig) -> Unit
): StructureEditor {
    val ui = remember { StructureUi() }
    return StructureEditor(ui, day, schedule, timing, edits, onSchedule, onTiming)
}

@Composable
fun StepBtn(text: String, onClick: () -> Unit) {
    val t = LocalT.current
    Tx(
        text, t.ink, 14.sp, FontWeight.SemiBold,
        Modifier.bounceClick(onClick = onClick).clip(RoundedCornerShape(50))
            .background(t.accent.copy(alpha = .14f)).padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/** Время суток кнопками: ±1 час и ±5 минут. Без системного пикера, чтобы одинаково работало везде. */
@Composable
fun TimeStepper(minutes: Int, onChange: (Int) -> Unit) {
    val t = LocalT.current
    fun set(v: Int) = onChange(v.coerceIn(0, 23 * 60 + 59))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StepBtn("−1ч") { set(minutes - 60) }
        StepBtn("−5") { set(minutes - 5) }
        Tx(fmt(minutes), t.ink, 22.sp, FontWeight.Bold, Modifier.padding(horizontal = 6.dp))
        StepBtn("+5") { set(minutes + 5) }
        StepBtn("+1ч") { set(minutes + 60) }
    }
}

/**
 * Содержимое режима правок: время начала дня, строки уроков с ручкой перетаскивания, добавление.
 * Нажатие на строку открывает диалог урока на эту дату; перестановка меняет расписание недели.
 */
fun LazyListScope.editItems(
    ed: StructureEditor, date: LocalDate, info: DayInfo, plan: DayPlan,
    edits: Map<String, Edit>, onOpen: (String) -> Unit
) {
    val ps = ed.periods
    item(key = "dstart") { DayStartCard(ed) }
    if (info.kind != Kind.SCHOOL) {
        item(key = "offday") {
            Tx(
                "Эта дата: ${info.title.lowercase()}. Расписание недели всё равно можно менять: оно действует на обычные учебные дни.",
                LocalT.current.muted, 13.sp
            )
        }
    }
    items(plan.slots, key = { it.period.id }) { sl ->
        EditRow(ed, sl, edits[ekey(date, sl.period.id)], onOpen)
    }
    item(key = "add") {
        val t = LocalT.current
        val full = ps.size >= MAX_LESSONS_PER_DAY
        Row(
            Modifier.fillMaxWidth().bounceClick(enabled = !full) { ed.ui.adding = true }.panel(cardShape())
                .padding(LocalPad.current),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Add, "Добавить", tint = if (full) t.muted else t.accent)
            Spacer(Modifier.width(10.dp))
            Tx(if (full) "Максимум $MAX_LESSONS_PER_DAY уроков в день" else "Добавить урок", if (full) t.muted else t.ink, 16.sp, FontWeight.SemiBold)
        }
    }
    item(key = "hint") {
        Tx(
            "Перестановка, добавление и удаление меняют расписание недели для всех недель. " +
                "Отмены, замены, задания и заметки привязаны к своим урокам и не теряются при перестановке.",
            LocalT.current.muted, 12.sp
        )
    }
}

@Composable
private fun DayStartCard(ed: StructureEditor) {
    val t = LocalT.current
    val own = ed.timing.dayStart.containsKey(ed.day)
    Column(Modifier.fillMaxWidth().panel(cardShape()).padding(LocalPad.current), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Tx("Начало занятий: ${DAYS[ed.day].lowercase()}", t.ink, 16.sp, FontWeight.SemiBold)
        Tx(if (own) "Своё время для этого дня" else "Как во все дни (настраивается в настройках)", t.muted, 13.sp)
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            TimeStepper(ed.timing.startFor(ed.day)) { v ->
                ed.onTiming(ed.timing.copy(dayStart = ed.timing.dayStart + (ed.day to v)))
            }
        }
        if (own) {
            DlgBtn("Как у всех", t.ink, t.accent.copy(alpha = .12f)) {
                ed.onTiming(ed.timing.copy(dayStart = ed.timing.dayStart - ed.day))
            }
        }
    }
}

@Composable
private fun LazyItemScope.EditRow(ed: StructureEditor, sl: Slot, e: Edit?, onOpen: (String) -> Unit) {
    val t = LocalT.current
    val p = sl.period
    val eff = effective(p.lesson, e)
    val edRef by rememberUpdatedState(ed)
    val stepPx = with(LocalDensity.current) { (ROW_H + LocalGap.current).toPx() }
    val dragging = ed.ui.dragId == p.id
    val handle = Modifier.pointerInput(p.id) {
        detectDragGestures(
            onDragStart = { edRef.ui.dragId = p.id; edRef.ui.dragY = 0f },
            onDragEnd = { edRef.ui.dragId = null; edRef.ui.dragY = 0f },
            onDragCancel = { edRef.ui.dragId = null; edRef.ui.dragY = 0f },
            onDrag = { change, amount ->
                change.consume()
                val cur = edRef
                cur.ui.dragY += amount.y
                val idx = cur.periods.indexOfFirst { it.id == p.id }
                if (idx >= 0) {
                    if (cur.ui.dragY > stepPx / 2f && idx < cur.periods.lastIndex) {
                        cur.move(idx, idx + 1)
                        cur.ui.dragY -= stepPx
                    } else if (cur.ui.dragY < -stepPx / 2f && idx > 0) {
                        cur.move(idx, idx - 1)
                        cur.ui.dragY += stepPx
                    }
                }
            }
        )
    }
    val itemMod = if (dragging) {
        Modifier.zIndex(1f).graphicsLayer {
            translationY = ed.ui.dragY
            scaleX = 1.02f
            scaleY = 1.02f
        }
    } else {
        Modifier.animateItem()
    }
    val cancelled = !sl.active
    Row(
        Modifier.fillMaxWidth().height(ROW_H).then(itemMod).alpha(if (cancelled) .6f else 1f)
            .bounceClick { onOpen(p.id) }.panel(cardShape()).padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(handle.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Menu, "Перетащить", tint = t.muted)
        }
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) { Tx("${sl.index + 1}", t.muted, 16.sp, FontWeight.SemiBold) }
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Tx(eff.name, t.ink, 15.sp, FontWeight.SemiBold, td = if (cancelled) TextDecoration.LineThrough else null)
            val marks = buildList {
                if (cancelled) add("отменён")
                if (eff.name != p.lesson.name) add("замена")
                if (e != null && e.hw.isNotEmpty()) add("ДЗ")
                if (e != null && e.note.isNotEmpty()) add("заметка")
            }
            val sub = (listOf(room(eff.room), eff.teacher).filter { it.isNotEmpty() } + marks).joinToString(" · ")
            if (sub.isNotEmpty()) Tx(sub, t.muted, 12.sp)
        }
        Tx(if (sl.active) fmt(sl.start) else "—", t.muted, 14.sp, FontWeight.Medium)
    }
}

@Composable
fun StructureDialogs(ed: StructureEditor) {
    val ui = ed.ui
    val t = LocalT.current
    ui.editing?.let { p ->
        LessonDialog(p, onSave = { ed.upsert(it); ui.editing = null }, onDismiss = { ui.editing = null })
    }
    if (ui.adding) {
        LessonDialog(null, onSave = { ed.upsert(it); ui.adding = false }, onDismiss = { ui.adding = false })
    }
    ui.deleting?.let { p ->
        val n = ed.linkedCount(p)
        val shape = RoundedCornerShape(28.dp)
        Dialog(onDismissRequest = { ui.deleting = null }) {
            Column(
                Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Tx("Удалить «${p.lesson.name}»?", t.ink, 20.sp, FontWeight.Bold)
                Tx(
                    "Урок исчезнет из расписания дня «${DAYS[ed.day]}» во всех неделях." +
                        (if (n > 0) " Заданий и заметок, привязанных к нему: $n. Они сохранятся, но в списке заданий будут помечены как «урок удалён»." else ""),
                    t.muted, 14.sp
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.weight(1f))
                    DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f)) { ui.deleting = null }
                    DlgBtn("Удалить", Color.White, OFF_COLOR) { ed.delete(p); ui.deleting = null }
                }
            }
        }
    }
    ui.moving?.let { p ->
        val shape = RoundedCornerShape(28.dp)
        Dialog(onDismissRequest = { ui.moving = null }) {
            Column(
                Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Tx("Перенести в другой день", t.ink, 20.sp, FontWeight.Bold)
                Tx("«${p.lesson.name}» добавится в конец выбранного дня", t.muted, 14.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in 0 until 5) {
                        if (d == ed.day) continue
                        val full = ed.schedule[d].size >= MAX_LESSONS_PER_DAY
                        Tx(
                            SHORT[d], if (full) t.muted else t.ink, 16.sp, FontWeight.SemiBold,
                            Modifier.bounceClick(enabled = !full) {
                                ed.moveToDay(p, d)
                                ui.moving = null
                            }.clip(RoundedCornerShape(50)).background(t.accent.copy(alpha = if (full) .05f else .14f))
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    DlgBtn("Закрыть", t.ink, t.accent.copy(alpha = .12f)) { ui.moving = null }
                }
            }
        }
    }
}

/** Создание и изменение урока недельного шаблона. [initial] = null — новый урок. */
@Composable
fun LessonDialog(initial: Period?, onSave: (Period) -> Unit, onDismiss: () -> Unit) {
    val t = LocalT.current
    var name by remember { mutableStateOf(initial?.lesson?.name ?: "") }
    var teacher by remember { mutableStateOf(initial?.lesson?.teacher ?: "") }
    var roomT by remember { mutableStateOf(initial?.lesson?.room ?: "") }
    val shape = RoundedCornerShape(28.dp)
    val valid = name.trim().isNotEmpty() && name.trim().length <= 120
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 620.dp).clip(shape).background(t.bg).panel(shape)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Tx(if (initial == null) "Новый урок" else "Урок в расписании", t.ink, 20.sp, FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TEACHERS.keys.forEach { n ->
                    val sel = name == n
                    Tx(
                        n, if (sel) t.onAccent else t.ink, 13.sp, FontWeight.Medium,
                        Modifier.bounceClick { name = n; teacher = TEACHERS[n] ?: "" }.clip(RoundedCornerShape(50))
                            .background(if (sel) t.accent else t.accent.copy(alpha = .12f))
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            OutlinedTextField(
                name, { name = it.take(120) }, Modifier.fillMaxWidth(),
                label = { Tx("Предмет", t.muted, 13.sp) }, singleLine = true, colors = fieldColors()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    teacher, { teacher = it.take(120) }, Modifier.weight(1f),
                    label = { Tx("Учитель", t.muted, 13.sp) }, singleLine = true, colors = fieldColors()
                )
                OutlinedTextField(
                    roomT, { roomT = it.take(40) }, Modifier.weight(1f),
                    label = { Tx("Кабинет", t.muted, 13.sp) }, singleLine = true, colors = fieldColors()
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.weight(1f))
                DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f)) { onDismiss() }
                DlgBtn("Готово", if (valid) t.onAccent else t.muted, if (valid) t.accent else t.accent.copy(alpha = .1f)) {
                    if (valid) onSave(Period(initial?.id ?: newPeriodId(), Lesson(name.trim(), roomT.trim(), teacher.trim())))
                }
            }
        }
    }
}
