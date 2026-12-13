package com.xexqq.diary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xexqq.diary.core.AnimMode
import com.xexqq.diary.core.AppSettings
import com.xexqq.diary.core.CUSTOM_THEME_ID
import com.xexqq.diary.core.DEFAULT_BREAKS
import com.xexqq.diary.core.DEFAULT_START
import com.xexqq.diary.core.PaletteMode
import com.xexqq.diary.core.ThemeColors
import com.xexqq.diary.core.TimingConfig
import com.xexqq.diary.core.fmt
import kotlin.math.roundToInt

/** Всё, что нужно разделу «Палитра из картинки»: состояние предпросмотра и действия. */
class PaletteUi(
    val preview: ThemeColors?,
    val busy: Boolean,
    val failed: Boolean,
    val mode: PaletteMode,
    val hasWallpaper: Boolean,
    val onPickImage: () -> Unit,
    val onFromWallpaper: () -> Unit,
    val onMode: (PaletteMode) -> Unit,
    val onSave: () -> Unit,
    val onCancel: () -> Unit
)

/** Всё для резервной копии: действия вынесены в [BackupUi.kt], экран только вызывает их. */
class BackupActions(val onExport: () -> Unit, val onImport: () -> Unit, val onResetSchedule: () -> Unit)

private val ACCENTS = listOf(
    0xFF2F5BEA, 0xFFE5484D, 0xFF2FB872, 0xFFF59E0B, 0xFF8B5CF6, 0xFF0EA5E9, 0xFFEC4899, 0xFF14B8A6
).map { it.toInt() }

@Composable
private fun sliderColors(): androidx.compose.material3.SliderColors {
    val t = LocalT.current
    return SliderDefaults.colors(
        thumbColor = t.accent, activeTrackColor = t.accent, inactiveTrackColor = t.line,
        activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent
    )
}

@Composable
private fun SectionTitle(text: String) {
    Tx(text, LocalT.current.muted, 14.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().panel(cardShape()).padding(LocalPad.current + 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) { content() }
}

@Composable
private fun LabeledSlider(
    label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int,
    onChange: (Float) -> Unit
) {
    val t = LocalT.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Tx(label, t.ink, 15.sp, FontWeight.SemiBold, Modifier.weight(1f))
        Tx(valueText, t.muted, 14.sp)
    }
    Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps, colors = sliderColors())
}

@Composable
private fun Swatch(c: Int, selected: Boolean, onClick: () -> Unit) {
    val t = LocalT.current
    Box(
        Modifier.size(36.dp).bounceClick(onClick = onClick).clip(CircleShape).background(Color(c))
            .then(if (selected) Modifier.border(3.dp, t.ink, CircleShape) else Modifier.border(1.dp, t.line, CircleShape))
    )
}

@Composable
fun SettingsScreen(
    s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit,
    wallpaper: Boolean, onPickWallpaper: () -> Unit, onRemoveWallpaper: () -> Unit,
    palette: PaletteUi, backup: BackupActions,
    folderName: String?, count: Int, missing: List<String>, onPickFolder: () -> Unit
) {
    val t = LocalT.current
    val shape = cardShape()
    var confirmReset by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var iconId by remember { mutableStateOf(AppIcons.current(ctx)) }
    var iconFailed by remember { mutableStateOf(false) }
    // если анимации выбраны, но движок «Выкл», значит их отключили в самом Android
    val systemAnimOff = LocalMotion.current.off && s.anim != AnimMode.OFF

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 8.dp + LocalBarInset.current),
            verticalArrangement = Arrangement.spacedBy(LocalGap.current)
        ) {
            // ---------- тема ----------
            SectionTitle("Тема")
            val items = THEMES.map { it.id to it } + (if (s.custom != null) listOf(CUSTOM_THEME_ID to null) else emptyList())
            items.chunked(2).forEachIndexed { row, pair ->
                Row(Modifier.fillMaxWidth().appear(row), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (id, th) ->
                        val sel = if (id == CUSTOM_THEME_ID) s.theme == CUSTOM_THEME_ID else (s.theme == id)
                        val accent = if (th != null) th.accent else Color(s.custom!!.accent)
                        val name = th?.name ?: "Из картинки"
                        Row(
                            Modifier.weight(1f).bounceClick { onChange { it.copy(theme = id) } }.panel(shape)
                                .then(if (sel) Modifier.border(2.dp, t.accent, shape) else Modifier)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(16.dp).clip(CircleShape).background(accent))
                            Spacer(Modifier.width(10.dp))
                            Tx(name, t.ink, 16.sp, FontWeight.Medium)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            // ---------- акцент ----------
            SectionTitle("Цвет акцента")
            Card {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ACCENTS.forEach { c -> Swatch(c, s.accent == c) { onChange { it.copy(accent = c) } } }
                }
                Tx(
                    if (s.accent == 0) "Сейчас акцент берётся из темы" else "Цвет подстроен под тему так, чтобы текст на нём читался",
                    t.muted, 13.sp
                )
                if (s.accent != 0) DlgBtn("Вернуть цвет темы", t.ink, t.accent.copy(alpha = .12f)) { onChange { it.copy(accent = 0) } }
            }

            // ---------- обои ----------
            SectionTitle("Обои")
            Card {
                Tx(if (wallpaper) "Свои обои установлены" else "Картинка вместо фона темы", t.ink, 16.sp, FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DlgBtn(if (wallpaper) "Заменить" else "Выбрать картинку", t.onAccent, t.accent, onPickWallpaper)
                    if (wallpaper) DlgBtn("Убрать", t.ink, t.accent.copy(alpha = .12f), onRemoveWallpaper)
                }
                if (wallpaper) {
                    LabeledSlider("Приглушение", "${(s.wallDim * 100).roundToInt()}%", s.wallDim, 0f..0.8f, 0) { v ->
                        onChange { it.copy(wallDim = v) }
                    }
                    LabeledSlider("Размытие", "${s.wallBlur}", s.wallBlur.toFloat(), 0f..25f, 24) { v ->
                        onChange { it.copy(wallBlur = v.roundToInt()) }
                    }
                }
            }

            // ---------- палитра из картинки ----------
            SectionTitle("Палитра из картинки")
            Card {
                Tx(
                    "Приложение выберет главные цвета картинки и построит из них тему. Читаемость текста проверяется автоматически.",
                    t.muted, 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DlgBtn("Из картинки…", t.onAccent, t.accent, palette.onPickImage)
                    if (palette.hasWallpaper) DlgBtn("Из обоев", t.ink, t.accent.copy(alpha = .12f), palette.onFromWallpaper)
                }
                if (palette.busy) Tx("Считаю палитру…", t.muted, 14.sp)
                if (palette.failed) Tx("Не удалось прочитать картинку", OFF_COLOR, 14.sp)
                val pv = palette.preview
                if (pv != null) {
                    Tx("Предпросмотр уже применён ко всему приложению", t.ink, 14.sp, FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(pv.bg, pv.card, pv.ink, pv.muted, pv.accent, pv.blob1, pv.blob2).forEach { c ->
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(c)).border(1.dp, t.line, CircleShape))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Seg("Авто", palette.mode == PaletteMode.AUTO) { palette.onMode(PaletteMode.AUTO) }
                        Seg("Светлая", palette.mode == PaletteMode.LIGHT) { palette.onMode(PaletteMode.LIGHT) }
                        Seg("Тёмная", palette.mode == PaletteMode.DARK) { palette.onMode(PaletteMode.DARK) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DlgBtn("Сохранить тему", t.onAccent, t.accent, palette.onSave)
                        DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f), palette.onCancel)
                    }
                } else if (s.custom != null) {
                    DlgBtn("Удалить свою тему", t.ink, t.accent.copy(alpha = .12f)) {
                        onChange { it.copy(custom = null, theme = if (it.theme == CUSTOM_THEME_ID) "kletka" else it.theme) }
                    }
                }
            }

            // ---------- анимации ----------
            SectionTitle("Анимации")
            Card {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimMode.values().forEach { m -> Seg(m.label, s.anim == m) { onChange { it.copy(anim = m) } } }
                }
                Tx(s.anim.hint, t.muted, 13.sp)
                if (systemAnimOff) Tx("В настройках Android анимации отключены, поэтому приложение их не показывает.", t.muted, 12.sp)
            }

            // ---------- иконка ----------
            SectionTitle("Иконка приложения")
            Card {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    APP_ICONS.forEach { d ->
                        val sel = iconId == d.id
                        Column(
                            Modifier.bounceClick {
                                iconFailed = !AppIcons.set(ctx, d.id)
                                iconId = AppIcons.current(ctx)
                            },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                Modifier.size(58.dp).clip(RoundedCornerShape(18.dp)).background(d.bg)
                                    .then(if (sel) Modifier.border(3.dp, t.ink, RoundedCornerShape(18.dp)) else Modifier)
                            ) { Image(painterResource(d.fg), d.name, Modifier.fillMaxSize()) }
                            Tx(d.name, if (sel) t.ink else t.muted, 12.sp, if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                Tx("Значок на рабочем столе обновится сразу или через несколько секунд. На некоторых лаунчерах приложение при этом закроется: просто откройте его снова.", t.muted, 12.sp)
                if (iconFailed) Tx("Не удалось сменить иконку на этом устройстве", OFF_COLOR, 13.sp)
            }

            // ---------- оформление ----------
            SectionTitle("Оформление")
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Tx("Жидкое стекло", t.ink, 16.sp, FontWeight.SemiBold)
                        Tx(if (realGlassSupported()) "Стеклянные панели и цветной фон. Нижняя панель и кнопки сверху становятся настоящим жидким стеклом: края преломляют то, что под ними" else "Стеклянные панели, блики и цветной фон. Настоящее жидкое стекло работает на Android 13 и новее", t.muted, 13.sp)
                    }
                    Switch(checked = s.glass, onCheckedChange = { v -> onChange { it.copy(glass = v) } }, colors = switchColors())
                }
                LabeledSlider("Скругление карточек", "${s.corner} dp", s.corner.toFloat(), 6f..32f, 25) { v ->
                    onChange { it.copy(corner = v.roundToInt()) }
                }
                LabeledSlider("Размер шрифта", "${(s.fontScale * 100).roundToInt()}%", s.fontScale, 0.8f..1.5f, 13) { v ->
                    onChange { it.copy(fontScale = (v * 20).roundToInt() / 20f) }
                }
                Tx("Плотность", t.ink, 15.sp, FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Seg("Компактно", s.density == 0) { onChange { it.copy(density = 0) } }
                    Seg("Обычно", s.density == 1) { onChange { it.copy(density = 1) } }
                    Seg("Свободно", s.density == 2) { onChange { it.copy(density = 2) } }
                }
            }

            // ---------- время ----------
            SectionTitle("Время уроков")
            Card {
                LabeledSlider("Длительность урока", "${s.timing.len} мин", s.timing.len.toFloat(),
                    TimingConfig.MIN_LEN.toFloat()..TimingConfig.MAX_LEN.toFloat(), TimingConfig.MAX_LEN - TimingConfig.MIN_LEN - 1
                ) { v -> onChange { it.copy(timing = it.timing.copy(len = v.roundToInt())) } }
                Tx("Начало первого урока", t.ink, 15.sp, FontWeight.SemiBold)
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    TimeStepper(s.timing.start) { v -> onChange { it.copy(timing = it.timing.copy(start = v)) } }
                }
                Tx("Перемены между уроками", t.ink, 15.sp, FontWeight.SemiBold, Modifier.padding(top = 4.dp))
                val breaks = List(6) { s.timing.breakAfter(it) }
                breaks.forEachIndexed { i, v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tx("После ${i + 1}-го урока", t.muted, 14.sp, m = Modifier.weight(1f))
                        StepBtn("−") { onChange { it.copy(timing = it.timing.copy(breaks = setBreak(breaks, i, v - 5))) } }
                        Tx("$v мин", t.ink, 15.sp, FontWeight.SemiBold, Modifier.width(64.dp).padding(horizontal = 4.dp))
                        StepBtn("+") { onChange { it.copy(timing = it.timing.copy(breaks = setBreak(breaks, i, v + 5))) } }
                    }
                }
                Tx(
                    "Перемены считаются между уроками, которые действительно идут: отменённый урок не занимает время. " +
                        "Своё время начала для отдельного дня задаётся в режиме правок, вкладка «Расписание недели».",
                    t.muted, 13.sp
                )
                DlgBtn("Вернуть время по умолчанию", t.ink, t.accent.copy(alpha = .12f)) {
                    onChange { it.copy(timing = TimingConfig(len = 45, start = DEFAULT_START, breaks = DEFAULT_BREAKS)) }
                }
            }

            // ---------- расписание и данные ----------
            SectionTitle("Расписание и данные")
            Card {
                Tx("В файл входят только расписание, учителя, кабинеты и время уроков. Правки, задания, заметки и настройки не экспортируются и при импорте не меняются.", t.muted, 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DlgBtn("Экспорт", t.onAccent, t.accent, backup.onExport)
                    DlgBtn("Импорт", t.ink, t.accent.copy(alpha = .12f), backup.onImport)
                }
                DlgBtn("Вернуть исходное расписание", t.ink, t.accent.copy(alpha = .12f)) { confirmReset = true }
            }

            // ---------- учебники ----------
            SectionTitle("Учебники")
            Column(
                Modifier.fillMaxWidth().panel(shape).padding(LocalPad.current + 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Tx("Папка с PDF-учебниками", t.ink, 16.sp, FontWeight.SemiBold)
                        Tx(if (folderName == null) "не выбрана" else "$folderName, найдено PDF: $count", t.muted, 13.sp)
                    }
                    DlgBtn("Выбрать", t.onAccent, t.accent, onPickFolder)
                }
                if (folderName != null) {
                    if (missing.isEmpty()) {
                        Tx("Все учебники на месте", t.muted, 14.sp)
                    } else {
                        Tx("Не хватает учебников:", t.ink, 14.sp, FontWeight.SemiBold)
                        Tx(missing.joinToString(", "), t.muted, 14.sp)
                    }
                }
            }
            Spacer(Modifier.size(12.dp))
        }
    }

    if (confirmReset) {
        val ds = RoundedCornerShape(28.dp)
        Dialog(onDismissRequest = { confirmReset = false }) {
            Column(
                Modifier.fillMaxWidth().clip(ds).background(t.bg).panel(ds).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Tx("Вернуть исходное расписание?", t.ink, 20.sp, FontWeight.Bold)
                Tx("Порядок и состав уроков станут такими, как были при установке. Правки на даты, задания и заметки останутся.", t.muted, 14.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.weight(1f))
                    DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f)) { confirmReset = false }
                    DlgBtn("Вернуть", t.onAccent, t.accent) { confirmReset = false; backup.onResetSchedule() }
                }
            }
        }
    }
}

private fun setBreak(all: List<Int>, i: Int, v: Int): List<Int> =
    all.toMutableList().also { it[i] = v.coerceIn(0, TimingConfig.MAX_BREAK) }
