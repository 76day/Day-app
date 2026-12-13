package com.xexqq.diary

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit as EditIcon
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.documentfile.provider.DocumentFile
import com.xexqq.diary.core.AnimMode
import com.xexqq.diary.core.AppSettings
import com.xexqq.diary.core.BackupException
import com.xexqq.diary.core.CUSTOM_THEME_ID
import com.xexqq.diary.core.DEFAULT_SCHEDULE
import com.xexqq.diary.core.Edit
import com.xexqq.diary.core.ImportMode
import com.xexqq.diary.core.PaletteBuilder
import com.xexqq.diary.core.PaletteMode
import com.xexqq.diary.core.Period
import com.xexqq.diary.core.ThemeColors
import com.xexqq.diary.core.TimingConfig
import com.xexqq.diary.core.applyBackup
import com.xexqq.diary.core.calendarFor
import com.xexqq.diary.core.buildDayContext
import com.xexqq.diary.core.backupFileName
import com.xexqq.diary.core.exportBackup
import com.xexqq.diary.core.parseBackup
import com.xexqq.diary.core.previewImport
import com.xexqq.diary.core.resolveColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val resumes = mutableStateOf(0)
    /** Вкладка, которую просит открыть виджет (-1, если не просит). */
    private val requestedTab = mutableStateOf(-1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedTab.value = intent?.getIntExtra("tab", -1) ?: -1
        val store = Store(this)
        setContent { App(store, resumes.value, requestedTab.value) { requestedTab.value = -1 } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedTab.value = intent.getIntExtra("tab", -1)
    }

    override fun onResume() {
        super.onResume()
        resumes.value = resumes.value + 1
    }
}

/** Диалог с текстом результата: ошибка импорта, успешный экспорт и т. п. */
private class Notice(val title: String, val text: String)

@Composable
fun App(store: Store, resumeKey: Int, requestedTab: Int, onTabHandled: () -> Unit) {
    val start = remember { LocalDate.now() }
    val weekend = start.dayOfWeek.value >= 6
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // Источник правды — Store; в памяти держим копии, чтобы интерфейс обновлялся мгновенно
    var settings by remember { mutableStateOf(store.loadSettings()) }
    var schedule by remember { mutableStateOf(store.loadSchedule()) }
    val edits = remember { mutableStateMapOf<String, Edit>().apply { putAll(store.loadEdits()) } }

    var tab by rememberSaveable { mutableStateOf(0) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var editMode by rememberSaveable { mutableStateOf(false) }
    var weekOffset by rememberSaveable { mutableStateOf(if (weekend) 1 else 0) }
    var day by rememberSaveable { mutableStateOf(if (weekend) 0 else start.dayOfWeek.value - 1) }

    var regionId by remember { mutableStateOf(store.region) }
    val calendar = remember(regionId) { calendarFor(regionId) }
    val pickRegion: (String) -> Unit = { id ->
        regionId = id
        store.region = id
        WidgetRefresh.request(ctx)
    }

    // Открытие вкладки по нажатию на виджет
    LaunchedEffect(requestedTab) {
        if (requestedTab in 0..3) {
            tab = requestedTab
            showSettings = false
            editMode = false
            onTabHandled()
        }
    }

    val updateSettings: ((AppSettings) -> AppSettings) -> Unit = { f ->
        settings = f(settings).sanitized()
        store.saveSettings(settings)
        WidgetRefresh.request(ctx)
    }
    val updateSchedule: (List<List<Period>>) -> Unit = { s ->
        schedule = s
        store.saveSchedule(s)
        WidgetRefresh.request(ctx)
    }
    val updateTiming: (TimingConfig) -> Unit = { tm -> updateSettings { it.copy(timing = tm) } }

    // ---------- учебники ----------
    val books = remember { mutableStateListOf<Book>() }
    var folder by remember { mutableStateOf(store.booksFolder) }
    var folderName by remember { mutableStateOf<String?>(null) }
    val overrides = remember { mutableStateMapOf<String, String>().apply { putAll(store.loadBookMap()) } }
    var reader by remember { mutableStateOf<Book?>(null) }
    var bookAsk by remember { mutableStateOf<BookAsk?>(null) }
    var pendingSubject by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(folder) {
        books.clear()
        val f = folder
        if (f == null) {
            folderName = null
        } else {
            val res = withContext(Dispatchers.IO) {
                try {
                    val u = Uri.parse(f)
                    Pair(DocumentFile.fromTreeUri(ctx, u)?.name ?: "", scanPdfs(ctx, u))
                } catch (e: Exception) {
                    Pair("", emptyList<Book>())
                }
            }
            folderName = res.first
            books.addAll(res.second)
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
            }
            store.booksFolder = uri.toString()
            folder = uri.toString()
            bookAsk = null
        }
    }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val subj = pendingSubject
        if (uri != null && subj != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
            }
            overrides[subj] = uri.toString()
            store.saveBookMap(overrides.toMap())
            bookAsk = null
            reader = Book(Uri.decode(uri.lastPathSegment ?: "PDF").substringAfterLast('/'), uri, "")
        }
    }

    val openBook: (String) -> Unit = { subject ->
        pendingSubject = subject
        val list = booksFor(subject, books, overrides)
        if (list.size == 1) {
            reader = list[0]
        } else if (list.size > 1) {
            bookAsk = BookAsk(subject, list, 2)
        } else if (folder == null) {
            bookAsk = BookAsk(subject, emptyList(), 0)
        } else {
            bookAsk = BookAsk(subject, emptyList(), 1)
        }
    }

    BackHandler(enabled = reader != null) { reader = null }

    // ---------- обои ----------
    var hasWall by remember { mutableStateOf(Wallpaper.exists(ctx)) }
    var wallVersion by remember { mutableIntStateOf(0) }
    val wallBmp by produceState<Bitmap?>(null, hasWall, wallVersion, settings.wallBlur) {
        if (!hasWall) {
            value = null
        } else {
            delay(120) // ползунок размытия двигается плавно, пересчёт идёт после паузы
            value = Wallpaper.load(ctx, 1600, settings.wallBlur)
        }
    }
    val wall = remember(wallBmp, settings.wallDim) { wallBmp?.let { Wall(it.asImageBitmap(), settings.wallDim) } }

    var notice by remember { mutableStateOf<Notice?>(null) }

    // Чат и OCR создаются лениво, при первом открытии: Keystore и нативные библиотеки не должны замедлять запуск
    val chatStore = remember { ChatStore(ctx.filesDir) }
    val ocrHolder = remember { lazy { OcrService(ctx) } }
    val dayContext by rememberUpdatedState { buildDayContext(LocalDate.now(), schedule, edits.toMap(), settings.timing) }
    val chatHolder = remember {
        lazy {
            val prefs = ChatPrefs(ctx)
            val models = LocalModels(ctx)
            ChatController(
                scope, chatStore, prefs, ApiEngine(prefs, chatStore), LocalEngine(ctx, models), models,
                AttachmentProcessor(ctx, chatStore, ocrHolder.value), { dayContext() }
            )
        }
    }

    val wallLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            if (Wallpaper.import(ctx, uri)) {
                hasWall = true
                wallVersion++
            } else {
                notice = Notice("Обои не установлены", "Не удалось прочитать выбранный файл как изображение.")
            }
        }
    }

    // ---------- палитра из картинки ----------
    var palettePixels by remember { mutableStateOf<IntArray?>(null) }
    var paletteMode by remember { mutableStateOf(PaletteMode.AUTO) }
    var previewColors by remember { mutableStateOf<ThemeColors?>(null) }
    var paletteBusy by remember { mutableStateOf(false) }
    var paletteFailed by remember { mutableStateOf(false) }

    val buildPalette: (IntArray?, PaletteMode) -> Unit = { px, mode ->
        if (px == null || px.isEmpty()) {
            paletteFailed = true
        } else {
            paletteFailed = false
            palettePixels = px
            scope.launch {
                paletteBusy = true
                previewColors = withContext(Dispatchers.Default) { PaletteBuilder.build(px, mode) }
                paletteBusy = false
            }
        }
    }
    val paletteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            paletteBusy = true
            val px = Wallpaper.sample(ctx, uri)
            paletteBusy = false
            buildPalette(px, paletteMode)
        }
    }

    // ---------- импорт и экспорт ----------
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = exportBackup(schedule, settings.timing, Instant.now().toString())
                writeBackupText(ctx, uri, text)
                notice = Notice("Файл сохранён", "В файл записаны расписание, учителя, кабинеты и время уроков. Правки, задания, заметки и настройки в него не входят.")
            } catch (e: Exception) {
                notice = Notice("Не удалось сохранить", e.message ?: "Ошибка записи файла")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val parsed = withContext(Dispatchers.Default) { parseBackup(readBackupText(ctx, uri)) }
                pendingImport = PendingImport(parsed, previewImport(schedule, parsed))
            } catch (e: BackupException) {
                notice = Notice("Файл не подходит", e.message ?: "Неизвестная ошибка")
            } catch (e: Exception) {
                notice = Notice("Не удалось прочитать файл", e.message ?: "Ошибка чтения")
            }
        }
    }

    // Импорт трогает только расписание и время уроков: правки, задания, заметки и настройки остаются как были
    val applyImport: (PendingImport, ImportMode) -> Unit = { p, mode ->
        val (s, tm) = applyBackup(schedule, settings.timing, p.parsed, mode)
        updateSchedule(s)
        updateTiming(tm)
    }

    // Часы обновляются раз в минуту и при возврате в приложение
    val clock by produceState(nowClock(), resumeKey) {
        while (true) {
            value = nowClock()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 100L)
        }
    }

    // Предпросмотр палитры подменяет тему на лету, но не сохраняется, пока пользователь не нажмёт «Сохранить»
    val shown = remember(settings, previewColors) {
        val pv = previewColors
        if (pv != null) settings.copy(theme = CUSTOM_THEME_ID, custom = pv, accent = 0) else settings
    }
    // Анимации отключены в системе (Настройки Android, «Удаление анимации»): уважаем это и не включаем свои
    val systemAnimOff = remember {
        android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val motion = remember(settings.anim, systemAnimOff) { Motion(if (systemAnimOff) AnimMode.OFF else settings.anim) }
    val t = animateTheme(resolveColors(shown).toAppTheme(), motion)
    val g by animateFloatAsState(if (settings.glass) 1f else 0f, motion.spec(500), label = "glass")
    val wide = LocalConfiguration.current.screenWidthDp >= 840

    val baseDensity = LocalDensity.current
    val density = remember(baseDensity, settings.fontScale) {
        Density(baseDensity.density, baseDensity.fontScale * settings.fontScale)
    }
    val pad = when (settings.density) { 0 -> 10.dp; 2 -> 18.dp; else -> 14.dp }
    val gap = when (settings.density) { 0 -> 6.dp; 2 -> 14.dp; else -> 10.dp }

    val view = LocalView.current
    SideEffect {
        val w = (view.context as Activity).window
        WindowCompat.getInsetsController(w, view).apply {
            isAppearanceLightStatusBars = !t.dark
            isAppearanceLightNavigationBars = !t.dark
        }
    }

    val commit: (String, Edit?) -> Unit = { k, e ->
        if (e == null || e.empty) edits.remove(k) else edits[k] = e
        store.saveEdits(edits.toMap())
        WidgetRefresh.request(ctx)
    }

    val screen = if (showSettings) 4 else tab
    // Настоящее жидкое стекло: только при включённом «жидком стекле» и на Android 13+
    val realGlass = settings.glass && realGlassSupported()
    val backdropLayer = rememberGraphicsLayer()
    val backdropState = remember(backdropLayer) { Backdrop(backdropLayer) }
    var topH by remember { mutableStateOf(72.dp) }
    var barH by remember { mutableStateOf(0.dp) }
    val imeInsets = WindowInsets.ime
    val imeDensity = LocalDensity.current
    // derivedStateOf: перерисовка только когда клавиатура открылась или закрылась, а не на каждом кадре её анимации
    val imeOpen by remember { derivedStateOf { imeInsets.getBottom(imeDensity) > 0 } }

    // нижний отступ экранов: высота плавающей панели (только в режиме настоящего стекла и пока панель видна)
    val barInset = if (realGlass && !(screen == 3 && imeOpen)) barH else 0.dp

    CompositionLocalProvider(
        LocalT provides t, LocalMotion provides motion, LocalCal provides calendar,
        LocalBarInset provides barInset, LocalG provides g, LocalWide provides wide, LocalWall provides wall,
        LocalCorner provides settings.corner.dp, LocalPad provides pad, LocalGap provides gap,
        LocalDensity provides density
    ) {
        // Части экрана вынесены в лямбды: их три раскладки делят (обычная и «настоящее стекло»)
        val topBarUi: @Composable () -> Unit = {
        TopBar(
            screen, clock.date, editMode,
            onEdit = {
                if (editMode && tab == 0 && !showSettings) {
                    editMode = false
                } else {
                    showSettings = false
                    tab = 0
                    editMode = true
                }
            },
            onSettings = { showSettings = !showSettings }
        )
        }
        val contentUi: @Composable (Modifier) -> Unit = { mod ->
        Box(mod) {
            AnimatedContent(
                targetState = screen,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { motion.screen(if (targetState > initialState) 1 else -1) },
                label = "screen"
            ) { s ->
                when (s) {
                    0 -> ScheduleScreen(
                        clock, schedule, settings.timing, updateSchedule, updateTiming,
                        weekOffset, { weekOffset = it }, day, { day = it },
                        edits, editMode, { editMode = false }, openBook, commit
                    )
                    1 -> CalendarScreen(settings.timing, schedule, edits, clock, regionId, pickRegion)
                    2 -> TasksScreen(
                        clock, schedule, edits,
                        onToggle = { k -> edits[k]?.let { commit(k, it.copy(done = !it.done)) } },
                        onClear = {
                            edits.entries.filter { it.value.done }.map { it.key }.forEach { k ->
                                edits[k]?.let { commit(k, it.copy(hw = "", done = false)) }
                            }
                        }
                    )
                    3 -> ChatScreen(chatHolder.value, chatStore)
                    else -> SettingsScreen(
                        settings, updateSettings,
                        wallpaper = hasWall,
                        onPickWallpaper = { wallLauncher.launch(arrayOf("image/*")) },
                        onRemoveWallpaper = { Wallpaper.remove(ctx); hasWall = false; wallVersion++ },
                        palette = PaletteUi(
                            preview = previewColors, busy = paletteBusy, failed = paletteFailed,
                            mode = paletteMode, hasWallpaper = hasWall,
                            onPickImage = { paletteLauncher.launch(arrayOf("image/*")) },
                            onFromWallpaper = {
                                scope.launch {
                                    paletteBusy = true
                                    val px = Wallpaper.sampleStored(ctx)
                                    paletteBusy = false
                                    buildPalette(px, paletteMode)
                                }
                            },
                            onMode = { m -> paletteMode = m; buildPalette(palettePixels, m) },
                            onSave = {
                                previewColors?.let { c ->
                                    updateSettings { it.copy(theme = CUSTOM_THEME_ID, custom = c, accent = 0) }
                                }
                                previewColors = null
                            },
                            onCancel = { previewColors = null }
                        ),
                        backup = BackupActions(
                            onExport = { exportLauncher.launch(backupFileName(LocalDate.now())) },
                            onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                            onResetSchedule = { updateSchedule(DEFAULT_SCHEDULE) }
                        ),
                        folderName = folderName, count = books.size,
                        missing = missingSubjects(books, overrides, schedule.flatten().map { it.lesson.name }),
                        onPickFolder = { folderLauncher.launch(null) }
                    )
                }
            }
        }
        }
        val barVisible = !(screen == 3 && imeOpen)
        val bottomBarUi: @Composable () -> Unit = {
            // при вводе текста в чате нижняя панель мешает клавиатуре, прячем её
            if (barVisible) BottomBar(if (showSettings) -1 else tab) { tab = it; showSettings = false }
        }
        val readerUi: @Composable () -> Unit = {
    AnimatedContent(
        targetState = reader,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = { motion.sheet() },
        label = "reader"
    ) { b ->
        if (b != null) {
            val key = b.uri.toString()
            ReaderScreen(b, store.pdfPage(key), { store.setPdfPage(key, it) }, { reader = null }, ocrHolder.value)
        }
    }
        }
        val glassDp = LocalDensity.current
        if (realGlass) {
            Box(Modifier.fillMaxSize()) {
                // под стеклом: фон и экран записываются в слой; шапка и нижняя панель лежат поверх и рисуют этот слой с преломлением
                Box(Modifier.fillMaxSize().recordBackdrop(backdropState).backdrop()) {
                    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = topH)) { contentUi(Modifier.fillMaxSize()) }
                }
                // Слой доступен только шапке и нижней панели: они лежат НАД записываемой областью.
                // Всё остальное (в том числе кнопки внутри экранов и читалка) о слое не знает и рисуется обычной панелью.
                CompositionLocalProvider(LocalBackdrop provides backdropState) {
                    Box(
                        Modifier.align(Alignment.TopCenter).statusBarsPadding()
                            .onSizeChanged { topH = with(glassDp) { it.height.toDp() } }
                    ) { topBarUi() }
                    Box(
                        Modifier.align(Alignment.BottomCenter)
                            .onSizeChanged { barH = with(glassDp) { it.height.toDp() } }
                    ) { bottomBarUi() }
                }
                readerUi()
            }
        } else {
            Box(Modifier.fillMaxSize().backdrop()) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    topBarUi()
                    contentUi(Modifier.weight(1f))
                    bottomBarUi()
                }
                readerUi()
            }
        }

        val ask = bookAsk
        if (ask != null) {
            BookDialog(
                ask,
                onPickFolder = { folderLauncher.launch(null) },
                onPickFile = { fileLauncher.launch(arrayOf("application/pdf")) },
                onOpen = { b -> bookAsk = null; reader = b },
                onDismiss = { bookAsk = null }
            )
        }

        pendingImport?.let { p ->
            ImportDialog(
                p,
                onReplace = {
                    applyImport(p, ImportMode.REPLACE)
                    pendingImport = null
                    notice = Notice("Готово", "Расписание заменено содержимым файла. Ваши правки, задания, заметки и настройки не изменились.")
                },
                onMerge = {
                    applyImport(p, ImportMode.MERGE)
                    pendingImport = null
                    notice = Notice("Готово", "Недостающие уроки добавлены. Всё остальное осталось как было.")
                },
                onDismiss = { pendingImport = null }
            )
        }
        notice?.let { n -> InfoDialog(n.title, n.text) { notice = null } }
    }
}

@Composable
fun IconBtn(icon: ImageVector, active: Boolean, rot: Float, desc: String, onClick: () -> Unit) {
    val t = LocalT.current
    val motion = LocalMotion.current
    val a by animateFloatAsState(if (active) 1f else 0f, motion.spec(300), label = "ib")
    val r by animateFloatAsState(rot, if (motion.off) motion.spec() else spring(dampingRatio = .6f), label = "rot")
    Box(
        Modifier.size(46.dp).bounceClick(onClick = onClick).liquidGlass(23.dp, pill = true).background(t.accent.copy(alpha = a)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, desc, tint = lerp(t.ink, t.onAccent, a), modifier = Modifier.rotate(r))
    }
}

@Composable
fun TopBar(screen: Int, today: LocalDate, editMode: Boolean, onEdit: () -> Unit, onSettings: () -> Unit) {
    val t = LocalT.current
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // У каждой вкладки есть подзаголовок, поэтому высота шапки одинакова и при переключении ничего не сдвигается
        Crossfade(screen, Modifier.weight(1f), animationSpec = LocalMotion.current.spec(220), label = "title") { s ->
            Column {
                Tx(
                    when (s) {
                        0 -> dateLabel(today)
                        1 -> "Каникулы и праздники"
                        2 -> "Домашние задания"
                        3 -> "Помощник"
                        else -> "Оформление и данные"
                    },
                    t.muted, 14.sp
                )
                Tx(
                    when (s) {
                        0 -> "Дневник"
                        1 -> "Календарь"
                        2 -> "Задания"
                        3 -> "Чат"
                        else -> "Настройки"
                    },
                    t.ink, 28.sp, FontWeight.Bold
                )
            }
        }
        IconBtn(Icons.Default.EditIcon, editMode && screen == 0, if (editMode && screen == 0) -12f else 0f, "Режим правок", onEdit)
        Spacer(Modifier.width(8.dp))
        IconBtn(Icons.Default.Settings, screen == 4, if (screen == 4) 90f else 0f, "Настройки", onSettings)
    }
}

@Composable
fun BottomBar(tab: Int, onTab: (Int) -> Unit) {
    val t = LocalT.current
    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().liquidGlass(30.dp).padding(6.dp)) {
            val items = listOf(
                "Уроки" to Icons.Default.Home,
                "Календарь" to Icons.Default.DateRange,
                "Задания" to Icons.Default.CheckCircle,
                "Чат" to Icons.Default.Send
            )
            items.forEachIndexed { i, (label, icon) ->
                val a by animateFloatAsState(if (tab == i) 1f else 0f, LocalMotion.current.spec(280), label = "tab")
                val c = lerp(t.muted, t.onAccent, a)
                Column(
                    Modifier.weight(1f).bounceClick { onTab(i) }.clip(RoundedCornerShape(50))
                        .background(t.accent.copy(alpha = a)).padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(icon, label, tint = c)
                    Tx(label, c, 12.sp)
                }
            }
        }
    }
}
