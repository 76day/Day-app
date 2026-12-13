package com.xexqq.diary

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.xexqq.diary.core.AnimMode
import com.xexqq.diary.core.AppSettings
import com.xexqq.diary.core.BUILTIN_THEMES
import com.xexqq.diary.core.DEFAULT_BREAKS
import com.xexqq.diary.core.DEFAULT_REGION
import com.xexqq.diary.core.DEFAULT_SCHEDULE
import com.xexqq.diary.core.DEFAULT_START
import com.xexqq.diary.core.DEFAULT_THEME_ID
import com.xexqq.diary.core.Edit
import com.xexqq.diary.core.Period
import com.xexqq.diary.core.ThemeDef
import com.xexqq.diary.core.TimingConfig
import com.xexqq.diary.core.migrateEditKeys
import com.xexqq.diary.core.parseScheduleJson
import com.xexqq.diary.core.scheduleToJson
import com.xexqq.diary.core.themeColorsFromJson
import com.xexqq.diary.core.toJson
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

@Immutable
class AppTheme(
    val id: String,
    val name: String,
    val bg: Color,
    val bg2: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val line: Color,
    val dark: Boolean,
    val blob1: Color,
    val blob2: Color,
    val grid: Boolean = false
)

fun ThemeDef.toAppTheme() = AppTheme(
    id, name, Color(colors.bg), Color(colors.bg2), Color(colors.card), Color(colors.ink), Color(colors.muted),
    Color(colors.accent), Color(colors.onAccent), Color(colors.line), colors.dark,
    Color(colors.blob1), Color(colors.blob2), grid
)

val THEMES: List<AppTheme> = BUILTIN_THEMES.map { it.toAppTheme() }

@Immutable
data class Clock(val date: LocalDate, val minutes: Int)

fun nowClock(): Clock {
    val t = LocalTime.now()
    return Clock(LocalDate.now(), t.hour * 60 + t.minute)
}

/**
 * Всё хранение в SharedPreferences "diary". Ключи версии 4 (theme, len, glass, edits, books, bookmap, pg_*)
 * читаются как раньше. Новое в 5.0: schedule2, start, breaks, daystart, fscale, corner, density, accent,
 * wdim, wblur, custom и флаг edits_v (формат ключей правок).
 */
class Store(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("diary", Context.MODE_PRIVATE)

    // ---------- настройки ----------

    fun loadSettings(): AppSettings {
        val breaks = p.getString("breaks", null)?.let { s ->
            runCatching {
                val a = JSONArray(s)
                (0 until a.length()).map { a.getInt(it) }
            }.getOrNull()
        } ?: DEFAULT_BREAKS
        val dayStart = p.getString("daystart", null)?.let { s ->
            runCatching {
                val o = JSONObject(s)
                val m = HashMap<Int, Int>()
                for (k in o.keys()) k.toIntOrNull()?.let { wd -> m[wd] = o.getInt(k) }
                m.toMap()
            }.getOrNull()
        } ?: emptyMap()
        val custom = p.getString("custom", null)?.let { s ->
            runCatching { themeColorsFromJson(JSONObject(s)) }.getOrNull()
        }
        return AppSettings(
            theme = p.getString("theme", DEFAULT_THEME_ID) ?: DEFAULT_THEME_ID,
            glass = p.getBoolean("glass", false),
            timing = TimingConfig(p.getInt("len", 45), p.getInt("start", DEFAULT_START), breaks, dayStart),
            fontScale = p.getFloat("fscale", 1f),
            corner = p.getInt("corner", 18),
            density = p.getInt("density", 1),
            accent = p.getInt("accent", 0),
            wallDim = p.getFloat("wdim", 0.55f),
            wallBlur = p.getInt("wblur", 0),
            custom = custom,
            anim = runCatching { AnimMode.valueOf(p.getString("anim", AnimMode.SMOOTH.name) ?: "") }.getOrDefault(AnimMode.SMOOTH)
        ).sanitized()
    }

    fun saveSettings(s: AppSettings) {
        val ds = JSONObject()
        for ((k, v) in s.timing.dayStart) ds.put(k.toString(), v)
        val e = p.edit()
        e.putString("theme", s.theme)
        e.putBoolean("glass", s.glass)
        e.putInt("len", s.timing.len)
        e.putInt("start", s.timing.start)
        e.putString("breaks", JSONArray(s.timing.breaks).toString())
        e.putString("daystart", ds.toString())
        e.putFloat("fscale", s.fontScale)
        e.putInt("corner", s.corner)
        e.putInt("density", s.density)
        e.putInt("accent", s.accent)
        e.putFloat("wdim", s.wallDim)
        e.putInt("wblur", s.wallBlur)
        e.putString("anim", s.anim.name)
        val c = s.custom
        if (c != null) e.putString("custom", c.toJson().toString()) else e.remove("custom")
        e.apply()
    }

    // ---------- расписание ----------

    fun loadSchedule(): List<List<Period>> {
        val s = p.getString("schedule2", null) ?: return DEFAULT_SCHEDULE
        return try {
            parseScheduleJson(JSONObject(s))
        } catch (e: Exception) {
            DEFAULT_SCHEDULE
        }
    }

    fun saveSchedule(s: List<List<Period>>) {
        p.edit().putString("schedule2", scheduleToJson(s).toString()).apply()
    }

    // ---------- правки ----------

    fun loadEdits(): Map<String, Edit> {
        val raw = p.getString("edits", "{}") ?: "{}"
        val out = LinkedHashMap<String, Edit>()
        val o = try {
            JSONObject(raw)
        } catch (e: Exception) {
            JSONObject()
        }
        for (k in o.keys()) {
            val j = o.optJSONObject(k) ?: continue
            out[k] = Edit(
                j.optBoolean("c"), j.optString("s"), j.optString("t"), j.optString("r"),
                j.optString("h"), j.optBoolean("d"), j.optString("n")
            )
        }
        // Задания из очень старой версии: привязываем к ближайшей дате этого дня недели (ключ «дата:номер»)
        val old = p.getString("hw", null)
        if (old != null) {
            try {
                val oo = JSONObject(old)
                for (k in oo.keys()) {
                    val parts = k.split("-")
                    if (parts.size != 2) continue
                    val wd = parts[0].toIntOrNull() ?: continue
                    val idx = parts[1].toIntOrNull() ?: continue
                    if (wd !in 0..4 || idx !in 0..6) continue
                    val j = oo.getJSONObject(k)
                    var dt = LocalDate.now()
                    while (dt.dayOfWeek.value != wd + 1) dt = dt.plusDays(1)
                    out.putIfAbsent("$dt:$idx", Edit(hw = j.optString("t"), done = j.optBoolean("d")))
                }
            } catch (e: Exception) {
                // повреждённые старые данные пропускаем
            }
            p.edit().remove("hw").apply()
        }
        // Формат ключей 5.0: «дата#id урока». Старый JSON сохраняем рядом на случай отката.
        val migrated = migrateEditKeys(out)
        if (p.getInt("edits_v", 1) < 2 || migrated.keys != out.keys) {
            if (!p.contains("edits_v1_backup")) p.edit().putString("edits_v1_backup", raw).apply()
            saveEdits(migrated)
            p.edit().putInt("edits_v", 2).apply()
        }
        return migrated
    }

    fun saveEdits(m: Map<String, Edit>) {
        val o = JSONObject()
        for ((k, v) in m) {
            o.put(
                k,
                JSONObject().put("c", v.cancel).put("s", v.subject).put("t", v.teacher)
                    .put("r", v.room).put("h", v.hw).put("d", v.done).put("n", v.note)
            )
        }
        p.edit().putString("edits", o.toString()).apply()
    }

    // ---------- регион календаря ----------

    /** Регион, по которому показываются каникулы и выходные. По умолчанию Крым: так приложение работало раньше. */
    var region: String
        get() = p.getString("region", DEFAULT_REGION) ?: DEFAULT_REGION
        set(v) { p.edit().putString("region", v).apply() }

    // ---------- учебники ----------

    var booksFolder: String?
        get() = p.getString("books", null)
        set(v) { p.edit().putString("books", v).apply() }

    fun pdfPage(uri: String): Int = p.getInt("pg_" + uri.hashCode(), 0)

    fun setPdfPage(uri: String, pg: Int) {
        p.edit().putInt("pg_" + uri.hashCode(), pg).apply()
    }

    fun loadBookMap(): Map<String, String> {
        val out = HashMap<String, String>()
        val o = JSONObject(p.getString("bookmap", "{}") ?: "{}")
        for (k in o.keys()) out[k] = o.getString(k)
        return out
    }

    fun saveBookMap(m: Map<String, String>) {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        p.edit().putString("bookmap", o.toString()).apply()
    }
}
