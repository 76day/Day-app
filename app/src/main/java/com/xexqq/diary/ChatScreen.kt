package com.xexqq.diary

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.xexqq.diary.core.AttKind
import com.xexqq.diary.core.Attachment
import com.xexqq.diary.core.ChatMessage
import com.xexqq.diary.core.Conversation
import com.xexqq.diary.core.Role
import com.xexqq.diary.core.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private val DOC_TYPES = arrayOf(
    "application/pdf", "text/plain", "text/markdown", "text/*",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
)

@Composable
private fun Thumb(store: ChatStore, a: Attachment, size: Int = 44) {
    val t = LocalT.current
    val bmp by produceState<android.graphics.Bitmap?>(null, a.image) {
        val name = a.image
        value = if (name == null) null else withContext(Dispatchers.IO) {
            val f = store.imageFile(name)
            if (!f.isFile) null else {
                val o = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(f.absolutePath, o)
            }
        }
    }
    val b = bmp
    if (b != null) {
        Image(b.asImageBitmap(), a.name, Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(t.accent.copy(alpha = .15f)), contentAlignment = Alignment.Center) {
            Tx(
                when (a.kind) { AttKind.PDF -> "PDF"; AttKind.DOCX -> "DOC"; AttKind.TEXT -> "TXT"; AttKind.IMAGE -> "IMG" },
                t.muted, 11.sp, FontWeight.SemiBold
            )
        }
    }
}

/**
 * Экран чата в привычной раскладке: история в боковой панели (на планшете постоянная колонка, на телефоне выезжает слева),
 * модель в шапке, ответы без рамок, поле ввода одной капсулой со скрепкой слева и круглой кнопкой отправки справа.
 */
@Composable
fun ChatScreen(c: ChatController, store: ChatStore) {
    val t = LocalT.current
    val ctx = LocalContext.current
    val wide = LocalWide.current
    val motion = LocalMotion.current
    var drawer by remember { mutableStateOf(false) }
    var showGdz by remember { mutableStateOf(false) }
    val gdzScope = androidx.compose.runtime.rememberCoroutineScope()
    val gdz = remember { GdzController(gdzScope) }
    var showSettings by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ConvMeta?>(null) }
    var deleting by remember { mutableStateOf<ConvMeta?>(null) }
    var exporting by remember { mutableStateOf<Conversation?>(null) }
    var pendingExportId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val conv = c.current
    val empty = (conv == null || conv.messages.isEmpty()) && !c.generating

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val cv = exporting
        exporting = null
        if (uri != null && cv != null) {
            try {
                ctx.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(c.exportText(cv)) }
                c.notice = "Диалог сохранён в файл"
            } catch (e: Exception) {
                c.notice = "Не удалось сохранить файл: ${e.message?.take(100) ?: ""}"
            }
        }
    }
    fun startExport(m: ConvMeta) {
        val cur = c.current
        if (cur != null && cur.id == m.id) {
            exporting = cur
            exportLauncher.launch(safeFileName(cur.title) + ".md")
        } else {
            pendingExportId = m.id
            c.open(m.id)
        }
    }
    // диалог из боковой панели сначала загружается, потом экспортируется
    LaunchedEffect(pendingExportId, c.current?.id) {
        val pid = pendingExportId
        val cv = c.current
        if (pid != null && cv != null && cv.id == pid) {
            pendingExportId = null
            exporting = cv
            exportLauncher.launch(safeFileName(cv.title) + ".md")
        }
    }

    // Автопрокрутка: к новому сообщению всегда, а во время стриминга только если пользователь сам не ушёл вверх
    val count = (conv?.messages?.size ?: 0) + (if (c.generating) 1 else 0)
    LaunchedEffect(conv?.id, count) {
        if (count > 0) {
            listState.animateScrollToItem(count - 1)
            listState.scrollBy(100_000f)
        }
    }
    LaunchedEffect(c.generating) {
        if (c.generating) {
            snapshotFlow { c.streaming.length }.collect {
                if (listState.nearBottom()) listState.scrollBy(100_000f)
            }
        }
    }

    val sidebar: @Composable (Modifier) -> Unit = { mod ->
        ChatSidebar(
            c, mod,
            onNew = { c.newChat(); drawer = false },
            onSettings = { drawer = false; showSettings = true },
            onOpen = { c.open(it.id); drawer = false },
            onRename = { renaming = it },
            onDelete = { deleting = it },
            onExport = { drawer = false; startExport(it) }
        )
    }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                sidebar(Modifier.width(300.dp).fillMaxHeight())
                Box(Modifier.width(1.dp).fillMaxHeight().background(t.line))
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = LocalBarInset.current).imePadding()) {
                ChatHeader(c.config, showMenu = !wide, onMenu = { drawer = true }, onModel = { showSettings = true }, onNew = { c.newChat() })
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    if (empty) {
                        EmptyChat(c)
                    } else {
                        LazyColumn(
                            Modifier.widthIn(max = 760.dp).fillMaxSize(), state = listState,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            if (conv != null) {
                                items(conv.messages, key = { it.id }) { m ->
                                    val last = m.id == conv.messages.lastOrNull()?.id
                                    MessageBubble(m, last && !c.generating, c, store)
                                }
                            }
                            if (c.generating) item(key = "stream") { StreamBubble(c) }
                        }
                    }
                }
                Composer(c, store) { showGdz = true }
            }
        }

        if (!wide) {
            AnimatedVisibility(drawer, enter = if (motion.off) EnterTransition.None else fadeIn(), exit = if (motion.off) ExitTransition.None else fadeOut()) {
                Box(Modifier.fillMaxSize().background(Color_Black.copy(alpha = .45f)).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { drawer = false })
            }
            AnimatedVisibility(
                drawer,
                enter = if (motion.off) EnterTransition.None else slideInHorizontally { -it },
                exit = if (motion.off) ExitTransition.None else slideOutHorizontally { -it }
            ) {
                sidebar(Modifier.width(310.dp).fillMaxHeight())
            }
        }
    }

    if (showSettings) ChatSettingsDialog(c) { showSettings = false }
    if (showGdz) GdzDialog(gdz, { showGdz = false }) { solution ->
        c.draft = "Объясни это решение простыми словами, по шагам:\n\n$solution"
        showGdz = false
    }
    renaming?.let { m -> RenameDialog(m.title, { renaming = null }) { c.rename(m.id, it); renaming = null } }
    deleting?.let { m ->
        ConfirmDialog("Удалить диалог?", "«${m.title}» и его вложения будут удалены без возможности восстановления.", "Удалить", { deleting = null }) {
            c.delete(m.id); deleting = null
        }
    }
    c.notice?.let { InfoDialog("Чат", it) { c.notice = null } }
}

private val Color_Black = androidx.compose.ui.graphics.Color.Black

private fun LazyListState.nearBottom(): Boolean {
    val info = layoutInfo
    val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return true
    return lastVisible >= info.totalItemsCount - 2
}

private fun modelName(cfg: ChatConfig) =
    if (cfg.engine == EngineKind.API) cfg.model.ifBlank { "Модель не указана" }
    else cfg.localModel.ifBlank { "Модель не выбрана" }

private fun safeFileName(s: String) = s.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").trim().take(50).ifEmpty { "chat" }

@Composable
private fun ChatHeader(cfg: ChatConfig, showMenu: Boolean, onMenu: () -> Unit, onModel: () -> Unit, onNew: () -> Unit) {
    val t = LocalT.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showMenu) IconBtn(Icons.Default.Menu, false, 0f, "История диалогов", onMenu)
        Row(
            Modifier.weight(1f).bounceClick(onClick = onModel).clip(RoundedCornerShape(50))
                .background(t.accent.copy(alpha = .10f)).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Tx(modelName(cfg), t.ink, 14.sp, FontWeight.SemiBold)
                Tx(if (cfg.engine == EngineKind.API) "Через интернет" else "На устройстве", t.muted, 11.sp)
            }
            Tx("▾", t.muted, 14.sp)
        }
        IconBtn(Icons.Default.Add, false, 0f, "Новый диалог", onNew)
    }
}

@Composable
private fun EmptyChat(c: ChatController) {
    val t = LocalT.current
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Tx("Чем помочь?", t.ink, 30.sp, FontWeight.Bold)
        Box(Modifier.widthIn(max = 420.dp).padding(top = 8.dp, bottom = 20.dp)) {
            Tx(
                if (c.config.engine == EngineKind.API && !c.apiKeySet) "Чтобы начать, открой настройки модели (кнопка вверху): там есть инструкция, как получить бесплатный ключ OpenRouter, либо выбери локальную модель."
                else "Можно прикрепить фото задачи, PDF, TXT, MD или DOCX. Включи «Контекст дня», и ассистент увидит расписание и задания.",
                t.muted, 14.sp
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            listOf("Объясни тему простыми словами: ", "Проверь моё решение: ", "Составь план подготовки к контрольной: ").forEach { s ->
                Tx(
                    s.trimEnd(' ', ':'), t.ink, 14.sp, FontWeight.Medium,
                    Modifier.bounceClick { c.draft = s }.clip(RoundedCornerShape(50))
                        .background(t.accent.copy(alpha = .10f)).padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun StreamBubble(c: ChatController) {
    val t = LocalT.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val text = c.streaming
        if (text.isNotEmpty()) MarkdownText(text, t.ink)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(14.dp), color = t.accent, strokeWidth = 2.dp)
            Tx(
                when (c.phase) {
                    ChatPhase.LOADING_MODEL -> "Загружаю модель в память, это может занять до минуты…"
                    ChatPhase.OCR -> "Распознаю текст на картинке…"
                    else -> if (text.isEmpty()) "Думаю…" else ""
                },
                t.muted, 13.sp
            )
        }
    }
}

@Composable
private fun MessageBubble(m: ChatMessage, last: Boolean, c: ChatController, store: ChatStore) {
    val t = LocalT.current
    val clip = LocalClipboardManager.current
    if (m.role == Role.USER) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (m.attachments.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.attachments.forEach { a ->
                        Row(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(t.accent.copy(alpha = .12f)).padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Thumb(store, a, 36)
                            Column(Modifier.widthIn(max = 150.dp)) {
                                Tx(a.name, t.ink, 12.sp, FontWeight.Medium)
                                if (a.note.isNotEmpty()) Tx(a.note, t.muted, 10.sp)
                            }
                        }
                    }
                }
            }
            if (m.text.isNotBlank()) {
                SelectionContainer {
                    Text(
                        m.text, color = t.ink, fontSize = 16.sp,
                        modifier = Modifier.widthIn(max = 560.dp).clip(RoundedCornerShape(22.dp))
                            .background(t.accent.copy(alpha = .16f)).padding(horizontal = 16.dp, vertical = 11.dp)
                    )
                }
            }
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SelectionContainer {
                if (m.error) Tx(m.text, OFF_COLOR, 15.sp) else MarkdownText(m.text, t.ink)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!m.error) Tx("Копировать", t.muted, 13.sp, FontWeight.Medium, Modifier.bounceClick {
                    clip.setText(AnnotatedString(m.text))
                    c.notice = "Ответ скопирован"
                }.padding(vertical = 4.dp))
                if (last) Tx("Повторить", t.muted, 13.sp, FontWeight.Medium, Modifier.bounceClick { c.regenerate() }.padding(vertical = 4.dp))
                if (last && c.offerApi) DlgBtn("Через API", t.onAccent, t.accent) { c.retryWithApi() }
            }
        }
    }
}

@Composable
private fun Composer(c: ChatController, store: ChatStore, onGdz: () -> Unit) {
    val t = LocalT.current
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var camUri by remember { mutableStateOf<Uri?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) c.attach(u)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) c.attach(uri) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) c.attach(uri) }

    val can = (c.draft.isNotBlank() || c.pending.isNotEmpty()) && !c.attaching
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 760.dp).fillMaxWidth().panel(shape).padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (c.pending.isNotEmpty() || c.attaching) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    c.pending.forEach { a ->
                        Row(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(t.accent.copy(alpha = .12f)).padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Thumb(store, a, 40)
                            Column(Modifier.widthIn(max = 140.dp)) {
                                Tx(a.name, t.ink, 12.sp, FontWeight.Medium)
                                Tx(a.note.ifEmpty { if (a.kind == AttKind.IMAGE) "фото" else "${a.text.length} симв." }, t.muted, 10.sp)
                            }
                            Tx("✕", t.muted, 18.sp, FontWeight.Bold, Modifier.bounceClick { c.removePending(a) }.padding(6.dp))
                        }
                    }
                    if (c.attaching) CircularProgressIndicator(Modifier.size(20.dp), color = t.accent, strokeWidth = 2.dp)
                }
            }
            BasicTextField(
                value = c.draft, onValueChange = { c.draft = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                textStyle = TextStyle(color = t.ink, fontSize = 16.sp),
                cursorBrush = SolidColor(t.accent), maxLines = 6,
                decorationBox = { inner ->
                    Box {
                        if (c.draft.isEmpty()) Tx("Сообщение", t.muted, 16.sp)
                        inner()
                    }
                }
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    Box(
                        Modifier.size(40.dp).bounceClick(enabled = !c.generating) { menu = true }.clip(CircleShape)
                            .background(t.accent.copy(alpha = .12f)),
                        contentAlignment = Alignment.Center
                    ) { Tx("+", t.ink, 24.sp, FontWeight.Bold) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Сфотографировать") }, onClick = {
                            menu = false
                            try {
                                val dir = File(ctx.cacheDir, "camera").also { it.mkdirs() }
                                val f = File(dir, "${newId()}.jpg")
                                val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                                camUri = u
                                camera.launch(u)
                            } catch (e: Exception) {
                                c.notice = "Не удалось открыть камеру: ${e.message?.take(80) ?: ""}"
                            }
                        })
                        DropdownMenuItem(text = { Text("Фото из галереи") }, onClick = {
                            menu = false
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        })
                        DropdownMenuItem(text = { Text("Файл: PDF, TXT, MD, DOCX") }, onClick = {
                            menu = false
                            files.launch(DOC_TYPES)
                        })
                    }
                }
                Seg(if (c.config.useContext) "Контекст дня: вкл" else "Контекст дня", c.config.useContext) {
                    c.updateConfig { it.copy(useContext = !it.useContext) }
                }
                Seg("ГДЗ", false, onGdz)
                Spacer(Modifier.weight(1f))
                if (c.generating) {
                    Box(
                        Modifier.size(40.dp).bounceClick { c.cancel() }.clip(CircleShape).background(t.ink),
                        contentAlignment = Alignment.Center
                    ) { Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(t.bg)) }
                } else {
                    Box(
                        Modifier.size(40.dp).bounceClick(enabled = can) { c.send() }.clip(CircleShape)
                            .background(if (can) t.accent else t.accent.copy(alpha = .18f)),
                        contentAlignment = Alignment.Center
                    ) { Tx("↑", if (can) t.onAccent else t.muted, 22.sp, FontWeight.Bold) }
                }
            }
        }
    }
}

private val Color_White = androidx.compose.ui.graphics.Color.White

/** Боковая панель: новый диалог, список диалогов с меню действий, настройки. */
@Composable
private fun ChatSidebar(
    c: ChatController, modifier: Modifier, onNew: () -> Unit, onSettings: () -> Unit, onOpen: (ConvMeta) -> Unit,
    onRename: (ConvMeta) -> Unit, onDelete: (ConvMeta) -> Unit, onExport: (ConvMeta) -> Unit
) {
    val t = LocalT.current
    val df = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    Column(modifier.background(t.bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().bounceClick(onClick = onNew).clip(RoundedCornerShape(16.dp))
                .background(t.accent).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tx("+", t.onAccent, 20.sp, FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Tx("Новый диалог", t.onAccent, 15.sp, FontWeight.SemiBold)
        }
        Tx("Диалоги", t.muted, 12.sp, FontWeight.SemiBold, Modifier.padding(start = 4.dp, top = 6.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (c.conversations.isEmpty()) item { Tx("Пока пусто", t.muted, 14.sp, m = Modifier.padding(8.dp)) }
            items(c.conversations, key = { it.id }) { m ->
                val sel = c.current?.id == m.id
                var menu by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (sel) t.accent.copy(alpha = .16f) else Color.Transparent),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).bounceClick { onOpen(m) }.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Tx(m.title, t.ink, 14.sp, if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        Tx(df.format(Date(m.updated)), t.muted, 11.sp)
                    }
                    Box {
                        Tx("⋯", t.muted, 20.sp, FontWeight.Bold, Modifier.bounceClick { menu = true }.padding(horizontal = 12.dp, vertical = 8.dp))
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Переименовать") }, onClick = { menu = false; onRename(m) })
                            DropdownMenuItem(text = { Text("Экспорт в файл") }, onClick = { menu = false; onExport(m) })
                            DropdownMenuItem(text = { Text("Удалить") }, onClick = { menu = false; onDelete(m) })
                        }
                    }
                }
            }
        }
        DlgBtn("Настройки модели", t.ink, t.accent.copy(alpha = .12f), onSettings)
    }
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val t = LocalT.current
    var v by remember { mutableStateOf(initial) }
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tx("Название диалога", t.ink, 20.sp, FontWeight.Bold)
            OutlinedTextField(v, { v = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.weight(1f))
                DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f), onDismiss)
                DlgBtn("Сохранить", t.onAccent, t.accent) { onSave(v) }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    val t = LocalT.current
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tx(title, t.ink, 20.sp, FontWeight.Bold)
            Tx(text, t.muted, 14.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.weight(1f))
                DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f), onDismiss)
                DlgBtn(ok, Color_White, OFF_COLOR, onOk)
            }
        }
    }
}

@Composable
private fun ChatSettingsDialog(c: ChatController, onClose: () -> Unit) {
    val t = LocalT.current
    val cfg = c.config
    val shape = RoundedCornerShape(28.dp)
    var key by remember { mutableStateOf(c.apiKey()) }
    var showKey by remember { mutableStateOf(false) }
    var showStore by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(cfg.baseUrl) }
    var model by remember { mutableStateOf(cfg.model) }
    var system by remember { mutableStateOf(cfg.systemPrompt) }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) c.importModel(uri) }
    val uriHandler = LocalUriHandler.current

    if (showStore) ModelStoreDialog(c) { showStore = false }

    fun commit() {
        c.saveApiKey(key)
        c.updateConfig { it.copy(baseUrl = url.trim(), model = model.trim(), systemPrompt = system) }
    }

    Dialog(onDismissRequest = { commit(); onClose() }) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Tx("Настройки чата", t.ink, 20.sp, FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Seg("API", cfg.engine == EngineKind.API) { c.updateConfig { it.copy(engine = EngineKind.API) } }
                Seg("На устройстве", cfg.engine == EngineKind.LOCAL) { c.updateConfig { it.copy(engine = EngineKind.LOCAL) } }
            }
            if (cfg.engine == EngineKind.API) {
                Tx("Сообщения и вложения уходят на указанный сервер только когда ты нажимаешь «Отправить».", t.muted, 13.sp)
                OpenRouterGuide(
                    onOpen = { uriHandler.openUri(OPENROUTER_KEYS_PAGE) },
                    onFill = { url = OPENROUTER_URL; model = OPENROUTER_MODEL }
                )
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(), label = { Tx("Базовый URL", t.muted, 13.sp) })
                if (url.trim().startsWith("http://")) {
                    Tx("Адрес без шифрования (http). Ключ и сообщения будут видны в сети. Допустимо только для своего сервера в домашней сети.", OFF_COLOR, 12.sp)
                }
                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(), label = { Tx("Модель", t.muted, 13.sp) })
                OutlinedTextField(
                    key, { key = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(),
                    label = { Tx("API-ключ", t.muted, 13.sp) },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tx(
                        if (c.keyEncrypted) "Ключ хранится зашифрованно (Android Keystore), не попадает в резервные копии и экспорт" else "Хранилище Keystore недоступно: ключ лежит в закрытых данных приложения, не попадает в резервные копии и экспорт",
                        t.muted, 12.sp, m = Modifier.weight(1f)
                    )
                    DlgBtn(if (showKey) "Скрыть" else "Показать", t.ink, t.accent.copy(alpha = .12f)) { showKey = !showKey }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Tx("Отправлять картинки модели", t.ink, 15.sp, FontWeight.SemiBold)
                        Tx("Нужна модель с поддержкой изображений. Если выключено, на сервер уходит только распознанный текст", t.muted, 12.sp)
                    }
                    Switch(checked = cfg.vision, onCheckedChange = { v -> c.updateConfig { it.copy(vision = v) } }, colors = switchColors())
                }
            } else {
                if (!c.localSupported) Tx("Это устройство не поддерживает локальные модели (нужен процессор arm64-v8a). Используй API.", OFF_COLOR, 13.sp)
                Tx(
                    "Нужен файл модели формата MediaPipe (.task), например Gemma. Файлы большие (от 500 МБ), положи его на устройство и импортируй. Картинки и сканы передаются модели как распознанный текст.",
                    t.muted, 13.sp
                )
                c.modelList.forEach { m ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (cfg.localModel == m.name) t.accent.copy(alpha = .16f) else t.accent.copy(alpha = .06f)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).bounceClick { c.updateConfig { it.copy(localModel = m.name) } }) {
                            Tx(m.name, t.ink, 14.sp, FontWeight.SemiBold)
                            Tx("${m.size / (1024 * 1024)} МБ" + if (cfg.localModel == m.name) " · выбрана" else "", t.muted, 12.sp)
                        }
                        DlgBtn("Удалить", Color_White, OFF_COLOR) { c.deleteModel(m.name) }
                    }
                }
                if (c.modelList.isEmpty()) Tx("Модели не импортированы", t.muted, 13.sp)
                DlgBtn("Скачать модели…", t.onAccent, t.accent) { showStore = true }
                if (c.importProgress >= 0f) {
                    Tx("Копирую модель: ${(c.importProgress * 100).roundToInt()}%", t.ink, 14.sp)
                    androidx.compose.material3.LinearProgressIndicator(progress = { c.importProgress }, modifier = Modifier.fillMaxWidth(), color = t.accent)
                    DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f)) { c.cancelImport() }
                } else {
                    DlgBtn("Импортировать модель…", t.onAccent, t.accent) { modelPicker.launch(arrayOf("*/*")) }
                }
            }

            Tx("Температура: ${"%.1f".format(cfg.temperature)}", t.ink, 15.sp, FontWeight.SemiBold)
            Slider(
                cfg.temperature, { v -> c.updateConfig { it.copy(temperature = (v * 10).roundToInt() / 10f) } }, valueRange = 0f..2f,
                colors = SliderDefaults.colors(thumbColor = t.accent, activeTrackColor = t.accent, inactiveTrackColor = t.line)
            )
            Tx("Максимум токенов в ответе: ${cfg.maxTokens}", t.ink, 15.sp, FontWeight.SemiBold)
            Slider(
                cfg.maxTokens.toFloat(), { v -> c.updateConfig { it.copy(maxTokens = (v / 64).roundToInt() * 64) } }, valueRange = 128f..4096f,
                colors = SliderDefaults.colors(thumbColor = t.accent, activeTrackColor = t.accent, inactiveTrackColor = t.line)
            )
            OutlinedTextField(system, { system = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5, colors = fieldColors(), label = { Tx("Системная инструкция", t.muted, 13.sp) })
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                DlgBtn("Готово", t.onAccent, t.accent) { commit(); onClose() }
            }
        }
    }
}

/** Короткая инструкция, как получить бесплатный ключ OpenRouter, и кнопки быстрого заполнения. */
@Composable
private fun OpenRouterGuide(onOpen: () -> Unit, onFill: () -> Unit) {
    val t = LocalT.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(t.accent.copy(alpha = .08f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Tx("Как получить бесплатный ключ OpenRouter", t.ink, 15.sp, FontWeight.SemiBold)
        listOf(
            "1. Откройте сайт openrouter.ai и войдите через Google или GitHub. Банковская карта не нужна.",
            "2. Перейдите в раздел Keys (openrouter.ai/keys) и нажмите «Create API Key».",
            "3. Введите любое имя, например «Дневник», и подтвердите.",
            "4. Сразу скопируйте ключ: он начинается с sk-or-v1-, и потом его больше не покажут.",
            "5. Вставьте ключ в поле «API-ключ» ниже и нажмите «Готово»."
        ).forEach { Tx(it, t.ink, 13.sp) }
        Tx(
            "Модель openrouter/free сама выбирает бесплатную модель, поэтому качество и скорость ответов могут меняться. " +
                "У бесплатных моделей есть лимиты (порядка 20 запросов в минуту и дневной предел), а запросы к ним могут сохраняться у провайдеров: " +
                "не отправляйте личные данные.",
            t.muted, 12.sp
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DlgBtn("Открыть сайт", t.onAccent, t.accent, onOpen)
            DlgBtn("Подставить настройки OpenRouter", t.ink, t.accent.copy(alpha = .12f), onFill)
        }
    }
}
