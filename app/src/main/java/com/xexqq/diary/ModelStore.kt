package com.xexqq.diary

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.xexqq.diary.core.CatalogModel
import com.xexqq.diary.core.Fit
import com.xexqq.diary.core.UrlCheck
import com.xexqq.diary.core.formatSize
import com.xexqq.diary.core.recommendedModels
import com.xexqq.diary.core.validateModelUrl
import kotlin.math.roundToInt

private val AMBER = Color(0xFFF59E0B)

private const val HF_TOKENS = "https://huggingface.co/settings/tokens"

/**
 * «Скачать модели»: подходящие этому устройству модели с прямой загрузкой, ссылки на каталоги, своя ссылка и токен Hugging Face.
 * Если подключение платное или мобильное, перед скачиванием спрашиваем подтверждение с размером.
 */
@Composable
fun ModelStoreDialog(c: ChatController, onClose: () -> Unit) {
    val t = LocalT.current
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val dl = c.downloader
    val st = dl.state
    val ram = remember { totalRamBytes(ctx) }
    val free = remember(st?.phase, c.modelList) { c.freeBytes() }
    val rec = remember(free, st?.phase, c.modelList) { recommendedModels(ram, free) { m -> c.partialBytes(m.file) } }
    var token by remember { mutableStateOf(c.hfToken()) }
    var custom by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<DlRequest?>(null) }
    val shape = RoundedCornerShape(28.dp)

    fun begin(r: DlRequest) {
        c.saveHfToken(token)
        if (r.gated && token.isBlank()) {
            c.notice = "Для этой модели нужен токен Hugging Face. Инструкция в разделе «Токен Hugging Face» ниже."
            return
        }
        if (isMetered(ctx)) confirm = r else dl.start(r)
    }

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 640.dp).clip(shape).background(t.bg).panel(shape)
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Tx("Скачать модели", t.ink, 20.sp, FontWeight.Bold)
            Tx(
                "Ваше устройство: память ${formatSize(ram)}, свободно ${formatSize(free)}. " +
                    "Модели работают прямо на телефоне, без интернета и без ключей.",
                t.muted, 13.sp
            )

            // ---------- ход загрузки ----------
            if (st != null && st.phase == DlPhase.FAILED) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(OFF_COLOR.copy(alpha = .12f)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tx("Не получилось скачать «${st.name}»", t.ink, 14.sp, FontWeight.SemiBold)
                    Tx(st.error ?: "Ошибка", OFF_COLOR, 13.sp)
                    DlgBtn("Закрыть", t.ink, t.accent.copy(alpha = .12f)) { dl.dismiss() }
                }
            }

            Tx("Рекомендуемые для этого устройства", t.muted, 13.sp, FontWeight.SemiBold, Modifier.padding(top = 4.dp))
            rec.forEach { (m, fit) ->
                ModelCard(c, m, fit, dl.state, dl.active, onStart = {
                    begin(DlRequest(m.id, m.name, m.url, m.file, m.sizeBytes, m.gated))
                }, onCancel = { dl.cancel() })
            }

            // ---------- другие источники ----------
            Tx("Другие источники", t.muted, 13.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
            SourceCard(
                "Hugging Face: litert-community", "Каталог готовых моделей для Android (файлы .task). Скачайте файл и импортируйте его в настройках чата.",
                "https://huggingface.co/litert-community"
            ) { uri.openUri(it) }
            SourceCard(
                "Google AI Edge: список моделей", "Официальная страница MediaPipe LLM Inference со списком поддерживаемых моделей.",
                "https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference#models"
            ) { uri.openUri(it) }

            // ---------- своя ссылка ----------
            Tx("Своя ссылка на модель", t.muted, 13.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
            OutlinedTextField(
                custom, { custom = it; customError = null }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(),
                placeholder = { Tx("https://…/модель.task", t.muted, 13.sp) }
            )
            customError?.let { Tx(it, OFF_COLOR, 12.sp) }
            DlgBtn("Скачать по ссылке", t.ink, t.accent.copy(alpha = .12f)) {
                if (dl.active) return@DlgBtn
                when (val v = validateModelUrl(custom)) {
                    is UrlCheck.Ok -> begin(DlRequest("custom", v.fileName, custom.trim(), v.fileName, -1L, false))
                    is UrlCheck.Bad -> customError = v.reason
                }
            }

            // ---------- токен ----------
            Tx("Токен Hugging Face", t.muted, 13.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
            Tx(
                "Нужен только для моделей Gemma. 1) Войдите на huggingface.co. 2) На странице модели нажмите «Agree and access repository». " +
                    "3) Откройте страницу токенов, создайте токен (тип Read) и вставьте сюда. Токен хранится зашифрованно и отправляется только на huggingface.co.",
                t.muted, 12.sp
            )
            OutlinedTextField(
                token, { token = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(),
                placeholder = { Tx("hf_…", t.muted, 13.sp) }, visualTransformation = PasswordVisualTransformation()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DlgBtn("Страница токенов", t.ink, t.accent.copy(alpha = .12f)) { uri.openUri(HF_TOKENS) }
                DlgBtn("Сохранить", t.ink, t.accent.copy(alpha = .12f)) { c.saveHfToken(token); c.notice = "Токен сохранён" }
            }

            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Spacer(Modifier.weight(1f))
                DlgBtn("Закрыть", t.onAccent, t.accent) { c.saveHfToken(token); onClose() }
            }
        }
    }

    // подтверждение при мобильной (или платной) сети
    confirm?.let { r ->
        val left = if (r.sizeHint > 0) (r.sizeHint - c.partialBytes(r.fileName)).coerceAtLeast(0) else -1L
        val shapeC = RoundedCornerShape(28.dp)
        Dialog(onDismissRequest = { confirm = null }) {
            Column(
                Modifier.fillMaxWidth().clip(shapeC).background(t.bg).panel(shapeC).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Tx("Скачать по мобильной сети?", t.ink, 20.sp, FontWeight.Bold)
                Tx(
                    if (left >= 0) "Вы не подключены к Wi-Fi (или подключение платное). Будет скачано ${formatSize(left)}: «${r.name}»."
                    else "Вы не подключены к Wi-Fi (или подключение платное). Размер файла заранее неизвестен, модели бывают в несколько гигабайт.",
                    t.muted, 14.sp
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.weight(1f))
                    DlgBtn("Нет", t.ink, t.accent.copy(alpha = .12f)) { confirm = null }
                    DlgBtn("Да", t.onAccent, t.accent) { confirm = null; dl.start(r) }
                }
            }
        }
    }
}

@Composable
private fun ModelCard(
    c: ChatController, m: CatalogModel, fit: Fit, state: DlState?, anyActive: Boolean, onStart: () -> Unit, onCancel: () -> Unit
) {
    val t = LocalT.current
    val installed = c.modelList.any { it.name == m.file }
    val mine = state != null && state.id == m.id
    val running = mine && (state!!.phase == DlPhase.CONNECTING || state.phase == DlPhase.DOWNLOADING)
    val partial = c.partialBytes(m.file)
    val badge = when (fit) { Fit.GOOD -> VAC_COLOR; Fit.TIGHT -> AMBER; Fit.NO_RAM, Fit.NO_SPACE -> OFF_COLOR }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.accent.copy(alpha = .08f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Tx(m.name, t.ink, 16.sp, FontWeight.SemiBold, Modifier.weight(1f))
            Tx(formatSize(m.sizeBytes), t.muted, 13.sp)
        }
        Tx(m.about, t.muted, 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Tx(fit.label, badge, 12.sp, FontWeight.SemiBold)
            Tx(m.license, t.muted, 11.sp)
        }
        if (m.gated) Tx("Нужен токен Hugging Face", t.muted, 11.sp)
        when {
            installed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Tx("Установлена", VAC_COLOR, 13.sp, FontWeight.SemiBold)
                if (c.config.localModel != m.file) DlgBtn("Выбрать", t.ink, t.accent.copy(alpha = .12f)) { c.updateConfig { it.copy(localModel = m.file) } }
                else Tx("выбрана", t.muted, 12.sp)
            }
            running -> {
                val s = state!!
                val p = if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                Tx(
                    if (s.phase == DlPhase.CONNECTING) "Подключаюсь…" else "${formatSize(s.done)} из ${formatSize(s.total)} (${(p * 100).roundToInt()}%)",
                    t.ink, 13.sp
                )
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = t.accent)
                DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f), onCancel)
            }
            else -> {
                if (partial > 0) Tx("Уже скачано ${formatSize(partial)}: загрузка продолжится", t.muted, 12.sp)
                DlgBtn(
                    if (fit == Fit.NO_SPACE) "Не хватает места" else if (partial > 0) "Продолжить" else "Скачать",
                    if (anyActive || fit == Fit.NO_SPACE) t.muted else t.onAccent,
                    if (anyActive || fit == Fit.NO_SPACE) t.accent.copy(alpha = .1f) else t.accent
                ) { if (!anyActive && fit != Fit.NO_SPACE) onStart() }
            }
        }
    }
}

@Composable
private fun SourceCard(title: String, about: String, url: String, open: (String) -> Unit) {
    val t = LocalT.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.accent.copy(alpha = .08f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Tx(title, t.ink, 15.sp, FontWeight.SemiBold)
        Tx(about, t.muted, 12.sp)
        DlgBtn("Открыть сайт", t.ink, t.accent.copy(alpha = .12f)) { open(url) }
    }
}
