package com.xexqq.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xexqq.diary.core.Edit
import com.xexqq.diary.core.Period
import com.xexqq.diary.core.SHORT
import com.xexqq.diary.core.effective
import com.xexqq.diary.core.parseEkey
import java.time.LocalDate

// ---------- задания ----------

@androidx.compose.runtime.Immutable
class Task(val key: String, val date: LocalDate, val period: Period?, val number: Int, val e: Edit)

@Composable
fun TaskRow(k: Task, today: LocalDate, onToggle: (String) -> Unit, modifier: Modifier = Modifier) {
    val t = LocalT.current
    val name = if (k.period != null) effective(k.period.lesson, k.e).name else k.e.subject.ifEmpty { "Урок удалён" }
    val tag = when {
        k.e.done -> ""
        k.date.isBefore(today) -> "просрочено"
        k.date == today -> "сегодня"
        k.date == today.plusDays(1) -> "завтра"
        else -> ""
    }
    Row(
        modifier.fillMaxWidth().bounceClick { onToggle(k.key) }.panel(cardShape()).padding(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(checked = k.e.done, onCheckedChange = null, colors = checkColors(), modifier = Modifier.padding(8.dp))
        Column(Modifier.weight(1f).padding(top = 10.dp, end = 8.dp, bottom = 4.dp)) {
            Tx(k.e.hw, if (k.e.done) t.muted else t.ink)
            Tx("$name, ${SHORT[k.date.dayOfWeek.value - 1]} ${dm(k.date)}" + (if (k.number > 0) ", урок ${k.number}" else ""), t.muted, 13.sp)
            if (tag.isNotEmpty()) {
                Tag(tag, if (tag == "просрочено") OFF_COLOR else t.accent)
            }
        }
    }
}

@Composable
fun TasksScreen(
    clock: Clock, schedule: List<List<Period>>, edits: SnapshotStateMap<String, Edit>,
    onToggle: (String) -> Unit, onClear: () -> Unit
) {
    val t = LocalT.current
    val tasks = edits.entries.mapNotNull { en ->
        if (en.value.hw.isEmpty()) {
            null
        } else {
            val pk = parseEkey(en.key)
            val d = pk?.date
            if (pk == null || d == null || d.dayOfWeek.value > 5) {
                null
            } else {
                val day = schedule.getOrNull(d.dayOfWeek.value - 1).orEmpty()
                val idx = if (pk.periodId != null) day.indexOfFirst { it.id == pk.periodId } else -1
                Task(en.key, d, day.getOrNull(idx), idx + 1, en.value)
            }
        }
    }.sortedWith(compareBy<Task>({ it.date }, { if (it.number == 0) 99 else it.number }))
    val todo = tasks.filter { !it.e.done }
    val done = tasks.filter { it.e.done }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 640.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 8.dp + LocalBarInset.current),
            verticalArrangement = Arrangement.spacedBy(LocalGap.current)
        ) {
            if (tasks.isEmpty()) {
                item(key = "empty") {
                    Tx(
                        "Заданий пока нет. Нажми на карандаш вверху, выбери урок и впиши, что задали.",
                        t.muted, m = Modifier.padding(top = 12.dp)
                    )
                }
            }
            if (todo.isEmpty() && done.isNotEmpty()) {
                item(key = "alldone") { Tx("Всё сделано. Отдыхай.", t.muted) }
            }
            if (todo.isNotEmpty()) {
                item(key = "h1") { Tx("Нужно сделать", t.muted, 14.sp, FontWeight.SemiBold) }
                items(todo, key = { it.key }) { k -> TaskRow(k, clock.date, onToggle, Modifier.animateItem()) }
            }
            if (done.isNotEmpty()) {
                item(key = "h2") { Tx("Сделано", t.muted, 14.sp, FontWeight.SemiBold) }
                items(done, key = { it.key }) { k -> TaskRow(k, clock.date, onToggle, Modifier.animateItem()) }
                item(key = "clear") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Tx(
                            "Убрать сделанное", t.ink, 15.sp,
                            m = Modifier.bounceClick(onClick = onClear).panel(RoundedCornerShape(50))
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

