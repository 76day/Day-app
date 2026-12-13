package com.xexqq.diary.core

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

/**
 * Файл расписания. С версии 5.0 (формат 3) в нём только то, что нужно, чтобы передать расписание другому человеку:
 * уроки по дням (предмет, учитель, кабинет) и время уроков (длительность, начало, перемены).
 * Правки на даты, задания, заметки, внешний вид и всё, что касается чата и ключей, в файл НЕ попадает.
 */
const val BACKUP_SCHEMA = 3
const val BACKUP_APP = "dnevnik"
const val MAX_BACKUP_CHARS = 2_000_000

class BackupException(message: String) : Exception(message)

/** Разобранный и проверенный файл. [timing] = null, если в файле времени нет. */
@Immutable
class ParsedBackup(
    val schemaVersion: Int,
    val schedule: List<List<Period>>,
    val timing: TimingConfig?
)

enum class ImportMode { REPLACE, MERGE }

@Immutable
class ImportPreview(
    val schemaVersion: Int,
    val migrated: Boolean,
    val lessons: Int,
    val newLessons: Int,
    val hasTiming: Boolean
)

private val ID_RE = Regex("^[A-Za-z0-9_-]{1,40}$")

fun backupFileName(d: LocalDate) = "dnevnik-raspisanie-$d.json"

fun scheduleToJson(schedule: List<List<Period>>): JSONObject {
    val days = JSONArray()
    for (day in schedule) {
        val a = JSONArray()
        for (p in day) {
            a.put(
                JSONObject().put("id", p.id).put("name", p.lesson.name)
                    .put("room", p.lesson.room).put("teacher", p.lesson.teacher)
            )
        }
        days.put(a)
    }
    return JSONObject().put("days", days)
}

fun editToJson(e: Edit): JSONObject =
    JSONObject().put("cancel", e.cancel).put("subject", e.subject).put("teacher", e.teacher)
        .put("room", e.room).put("hw", e.hw).put("done", e.done).put("note", e.note)

fun timingToJson(t: TimingConfig): JSONObject {
    val ds = JSONObject()
    for ((k, v) in t.dayStart) ds.put(k.toString(), v)
    return JSONObject().put("len", t.len).put("start", t.start).put("breaks", JSONArray(t.breaks)).put("dayStart", ds)
}

fun timingFromJson(o: JSONObject): TimingConfig {
    val d = TimingConfig()
    val breaks = o.optJSONArray("breaks")?.let { a -> (0 until a.length()).map { a.optInt(it, 10) } } ?: d.breaks
    val ds = HashMap<Int, Int>()
    o.optJSONObject("dayStart")?.let { j -> for (k in j.keys()) k.toIntOrNull()?.let { wd -> ds[wd] = j.optInt(k) } }
    return TimingConfig(o.optInt("len", d.len), o.optInt("start", d.start), breaks, ds).sanitized()
}

fun exportBackup(schedule: List<List<Period>>, timing: TimingConfig, exportedAt: String): String =
    JSONObject().put("app", BACKUP_APP).put("schemaVersion", BACKUP_SCHEMA).put("exportedAt", exportedAt)
        .put("schedule", scheduleToJson(schedule))
        .put("timing", timingToJson(timing))
        .toString(2)

private fun str(o: JSONObject, k: String, max: Int, what: String): String {
    val v = if (o.has(k) && !o.isNull(k)) o.optString(k, "") else ""
    if (v.length > max) throw BackupException("$what: слишком длинное значение поля «$k»")
    return v
}

fun parseScheduleJson(o: JSONObject): List<List<Period>> {
    val days = o.optJSONArray("days") ?: throw BackupException("В расписании нет списка дней")
    if (days.length() != 5) throw BackupException("В расписании должно быть 5 дней, а в файле ${days.length()}")
    val seen = HashSet<String>()
    val out = ArrayList<List<Period>>()
    for (d in 0 until 5) {
        val arr = days.optJSONArray(d) ?: throw BackupException("День ${d + 1} расписания повреждён")
        if (arr.length() > MAX_LESSONS_PER_DAY) throw BackupException("В дне ${d + 1} больше $MAX_LESSONS_PER_DAY уроков")
        val day = ArrayList<Period>()
        for (i in 0 until arr.length()) {
            val j = arr.optJSONObject(i) ?: throw BackupException("Урок ${i + 1} дня ${d + 1} повреждён")
            val id = j.optString("id", "")
            if (!ID_RE.matches(id)) throw BackupException("Неверный идентификатор урока в дне ${d + 1}")
            if (!seen.add(id)) throw BackupException("Повторяющийся идентификатор урока «$id»")
            val name = str(j, "name", 120, "Урок").trim()
            if (name.isEmpty()) throw BackupException("У урока ${i + 1} дня ${d + 1} нет названия")
            day.add(Period(id, Lesson(name, str(j, "room", 40, "Урок").trim(), str(j, "teacher", 120, "Урок").trim())))
        }
        out.add(day)
    }
    return out
}

/**
 * Читает файл расписания. Формат 3 — текущий. Формат 2 (пробный, с правками и настройками) тоже читается,
 * но из него берутся только расписание и время, остальное игнорируется.
 */
fun parseBackup(text: String): ParsedBackup {
    if (text.length > MAX_BACKUP_CHARS) throw BackupException("Файл слишком большой")
    val root = try {
        JSONObject(text)
    } catch (e: JSONException) {
        throw BackupException("Это не файл расписания: не удалось прочитать JSON")
    }
    val app = root.optString("app", BACKUP_APP)
    if (app != BACKUP_APP) throw BackupException("Файл создан другим приложением")
    if (!root.has("schemaVersion")) throw BackupException("В файле нет номера версии (schemaVersion)")
    val v = root.optInt("schemaVersion", -1)
    if (v < 2) throw BackupException("Этот формат файла не поддерживается")
    if (v > BACKUP_SCHEMA) throw BackupException("Файл создан в более новой версии приложения (формат $v). Обновите приложение")
    val sched = root.optJSONObject("schedule") ?: throw BackupException("В файле нет расписания")
    val schedule = parseScheduleJson(sched)
    val timing = when {
        v >= 3 -> root.optJSONObject("timing")?.let { timingFromJson(it) }
        else -> root.optJSONObject("settings")?.let { s ->
            if (s.has("len") || s.has("start") || s.has("breaks")) timingFromJson(s) else null
        }
    }
    return ParsedBackup(v, schedule, timing)
}

/** Расписание «слить»: к своему добавляются уроки из файла, которых ещё нет (по id), в конец того же дня. */
fun mergeSchedule(local: List<List<Period>>, imported: List<List<Period>>): List<List<Period>> {
    val have = local.flatten().map { it.id }.toHashSet()
    return local.mapIndexed { d, day ->
        val extra = imported.getOrNull(d).orEmpty().filter { it.id !in have }
        (day + extra).take(MAX_LESSONS_PER_DAY)
    }
}

fun previewImport(local: List<List<Period>>, b: ParsedBackup): ImportPreview {
    val have = local.flatten().map { it.id }.toHashSet()
    return ImportPreview(
        b.schemaVersion, b.schemaVersion < BACKUP_SCHEMA,
        b.schedule.sumOf { it.size }, b.schedule.flatten().count { it.id !in have }, b.timing != null
    )
}

/**
 * Применяет файл. REPLACE заменяет расписание (и время уроков, если оно есть в файле).
 * MERGE добавляет недостающие уроки, а время остаётся своим. Правки, задания, заметки и настройки не затрагиваются никогда.
 */
fun applyBackup(localSchedule: List<List<Period>>, localTiming: TimingConfig, b: ParsedBackup, mode: ImportMode): Pair<List<List<Period>>, TimingConfig> =
    when (mode) {
        ImportMode.REPLACE -> b.schedule to (b.timing ?: localTiming)
        ImportMode.MERGE -> mergeSchedule(localSchedule, b.schedule) to localTiming
    }
