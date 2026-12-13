package com.xexqq.diary

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.glance.appwidget.updateAll
import com.xexqq.diary.core.NextModel
import com.xexqq.diary.core.TasksModel
import com.xexqq.diary.core.TodayModel
import com.xexqq.diary.core.WeekDay
import com.xexqq.diary.core.calendarFor
import com.xexqq.diary.core.dayInfo
import com.xexqq.diary.core.Kind
import com.xexqq.diary.core.nextBoundary
import com.xexqq.diary.core.nextModel
import com.xexqq.diary.core.planFor
import com.xexqq.diary.core.resolveColors
import com.xexqq.diary.core.tasksModel
import com.xexqq.diary.core.todayModel
import com.xexqq.diary.core.weekModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

/** Оформление виджета берётся из тех же настроек, что и у приложения: тема, акцент, скругление, размер шрифта. */
@Immutable
class WidgetStyle(
    val bg: Color, val bg2: Color, val card: Color, val ink: Color, val muted: Color, val accent: Color, val onAccent: Color,
    val line: Color, val blob1: Color, val blob2: Color,
    val corner: Int, val fontScale: Float, val grid: Boolean, val glass: Boolean,
    /** Свои обои, если выбраны: уменьшенная копия для фона виджета. */
    val wall: Bitmap?, val wallDim: Float
)

@Immutable
class WidgetSnapshot(
    val style: WidgetStyle, val today: TodayModel, val next: NextModel, val tasks: TasksModel, val week: List<WeekDay>
)

object WidgetData {
    /** Читает данные приложения и считает модели всех виджетов. Выполняется вне главного потока. */
    suspend fun load(ctx: Context): WidgetSnapshot = withContext(Dispatchers.IO) {
        val store = Store(ctx)
        val settings = store.loadSettings()
        val schedule = store.loadSchedule()
        val edits = store.loadEdits()
        val cal = calendarFor(store.region)
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val minutes = now.hour * 60 + now.minute
        val def = resolveColors(settings)
        val c = def.colors
        val wall = if (Wallpaper.exists(ctx)) Wallpaper.load(ctx, 640, settings.wallBlur) else null
        val style = WidgetStyle(
            Color(c.bg), Color(c.bg2), Color(c.card), Color(c.ink), Color(c.muted), Color(c.accent), Color(c.onAccent),
            Color(c.line), Color(c.blob1), Color(c.blob2),
            settings.corner, settings.fontScale, def.grid, settings.glass, wall, settings.wallDim
        )
        WidgetSnapshot(
            style,
            todayModel(today, minutes, schedule, edits, settings.timing, cal),
            nextModel(today, minutes, schedule, edits, settings.timing, cal),
            tasksModel(today, schedule, edits, 12),
            weekModel(today, schedule, edits, settings.timing, cal)
        )
    }

    /** Когда обновить виджеты в следующий раз: на ближайшем начале или конце урока, иначе после полуночи. */
    suspend fun nextRefreshAt(ctx: Context): Long = withContext(Dispatchers.IO) {
        val store = Store(ctx)
        val settings = store.loadSettings()
        val cal = calendarFor(store.region)
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val minutes = now.hour * 60 + now.minute
        val plan = if (dayInfo(today, cal).kind == Kind.SCHOOL) planFor(today, store.loadSchedule(), store.loadEdits(), settings.timing) else null
        val b = nextBoundary(plan, minutes)
        val at = if (b != null) today.atTime(b / 60, b % 60).plusSeconds(5) else today.plusDays(1).atTime(0, 5)
        val atMs = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        maxOf(atMs, System.currentTimeMillis() + 60_000L)
    }
}

/**
 * Обновление виджетов. Данные изменились в приложении: request() с небольшой задержкой, чтобы не обновлять на каждое нажатие.
 * Время идёт: точный будильник на границу урока (без специальных разрешений, поэтому может сработать с задержкой в пару минут),
 * плюс обычное обновление системы раз в полчаса.
 */
object WidgetRefresh {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pending: Job? = null

    fun request(ctx: Context) {
        val app = ctx.applicationContext
        pending?.cancel()
        pending = scope.launch {
            delay(500)
            refreshNow(app)
        }
    }

    suspend fun refreshNow(ctx: Context) {
        try {
            TodayWidget().updateAll(ctx)
            NextLessonWidget().updateAll(ctx)
            TasksWidget().updateAll(ctx)
            WeekWidget().updateAll(ctx)
        } catch (e: Exception) {
            // виджетов на экране может не быть: это не ошибка
        }
        schedule(ctx)
    }

    suspend fun schedule(ctx: Context) {
        try {
            val at = WidgetData.nextRefreshAt(ctx)
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                ctx, 77, Intent(ctx, WidgetTickReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.set(AlarmManager.RTC, at, pi)
        } catch (e: Exception) {
        }
    }

    fun scheduleAsync(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { schedule(app) }
    }
}

/** Срабатывает на границе урока: обновляет виджеты и ставит следующий будильник. */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                WidgetRefresh.refreshNow(context.applicationContext)
            } finally {
                result.finish()
            }
        }
    }
}
