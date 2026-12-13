package com.xexqq.diary

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.xexqq.diary.core.OcrHit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

const val MIN_ZOOM = 1f
const val MAX_ZOOM = 5f
private const val ZOOMED = 1.01f

/**
 * Состояние зума одной читалки. Значения лежат в State и читаются только внутри graphicsLayer/Canvas,
 * поэтому пинч и пан не вызывают рекомпозицию. Размеры в пикселях: [vw]x[vh] — область просмотра,
 * [cw]x[ch] — страница, вписанная в неё при масштабе 1.
 */
@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var ox by mutableFloatStateOf(0f)
        private set
    var oy by mutableFloatStateOf(0f)
        private set
    var vw = 0f
    var vh = 0f
    var cw = 0f
    var ch = 0f

    val zoomed: Boolean get() = scale > ZOOMED

    fun reset() {
        scale = 1f
        ox = 0f
        oy = 0f
    }

    /** Пан ограничен размером масштабированной СТРАНИЦЫ относительно области просмотра, а не размером контейнера. */
    private fun clampX(v: Float, s: Float): Float {
        val m = max(0f, (cw * s - vw) / 2f)
        return v.coerceIn(-m, m)
    }

    private fun clampY(v: Float, s: Float): Float {
        val m = max(0f, (ch * s - vh) / 2f)
        return v.coerceIn(-m, m)
    }

    fun clamp() {
        ox = clampX(ox, scale)
        oy = clampY(oy, scale)
    }

    /**
     * Меняет масштаб до [newScale] так, чтобы точка под пальцами (центроид [c] относительно центра области)
     * осталась на месте, и добавляет сдвиг [pan].
     */
    fun zoomAt(newScale: Float, c: Offset, pan: Offset) {
        val s = scale
        val ns = newScale.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val k = ns / s
        val nx = c.x + pan.x - (c.x - ox) * k
        val ny = c.y + pan.y - (c.y - oy) * k
        scale = ns
        ox = clampX(nx, ns)
        oy = clampY(ny, ns)
    }

    suspend fun animateTo(target: Float, c: Offset) {
        val from = scale
        animate(0f, 1f, animationSpec = tween(220)) { f, _ -> zoomAt(from + (target - from) * f, c, Offset.Zero) }
    }
}

private class Detail(val bmp: Bitmap, val scale: Float, val ox: Float, val oy: Float)

@Composable
fun PdfPageView(doc: PdfDoc, index: Int, widthPx: Int, hits: List<RectF>, currentHit: List<RectF>) {
    val r by produceState<Rendered?>(null, doc, index, widthPx) { value = doc.render(index, widthPx) }
    val a by animateFloatAsState(if (r != null) 1f else 0f, LocalMotion.current.spec(250), label = "pg")
    val img = remember(r) { r?.bmp?.asImageBitmap() }
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = a }) {
        val rr = r
        if (rr != null && img != null) {
            val bw = rr.bmp.width.toFloat()
            val bh = rr.bmp.height.toFloat()
            val s = minOf(size.width / bw, size.height / bh)
            val dw = bw * s
            val dh = bh * s
            val left = (size.width - dw) / 2f
            val top = (size.height - dh) / 2f
            drawImage(
                img,
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                filterQuality = FilterQuality.Medium
            )
            fun box(rf: RectF) = Pair(
                Offset(left + rf.left / rr.wPts * dw, top + rf.top / rr.hPts * dh),
                Size(rf.width() / rr.wPts * dw, rf.height() / rr.hPts * dh)
            )
            for (rf in hits) {
                val (o, sz) = box(rf)
                drawRect(Color(0x66FFD400), topLeft = o, size = sz)
            }
            for (rf in currentHit) {
                val (o, sz) = box(rf)
                drawRect(Color(0x99FF8A00), topLeft = o, size = sz)
            }
        }
    }
}

@Composable
fun CtrlBtn(text: String, onClick: () -> Unit) {
    val t = LocalT.current
    Tx(
        text, t.ink, 22.sp, FontWeight.Bold,
        Modifier.bounceClick(onClick = onClick).clip(CircleShape).padding(horizontal = 14.dp, vertical = 4.dp)
    )
}

@OptIn(FlowPreview::class)
@Composable
private fun ZoomablePage(
    doc: PdfDoc, index: Int, isCur: Boolean, zoom: ZoomState, viewer: IntSize, widthPx: Int,
    hits: List<RectF>, curHit: List<RectF>
) {
    val scope = rememberCoroutineScope()
    val aspect by produceState(0f, doc, index) { value = doc.aspect(index) }
    if (aspect <= 0f || viewer.width <= 0 || viewer.height <= 0) {
        Box(Modifier.fillMaxSize())
        return
    }
    val vw = viewer.width.toFloat()
    val vh = viewer.height.toFloat()
    // Страница вписывается в область просмотра: её реальный размер при масштабе 1
    val fitW = if (vw / vh < aspect) vw else vh * aspect
    val fitH = fitW / aspect
    if (isCur) {
        zoom.vw = vw; zoom.vh = vh; zoom.cw = fitW; zoom.ch = fitH
    }
    val dens = LocalDensity.current
    val fitWdp = with(dens) { fitW.toDp() }
    val fitHdp = with(dens) { fitH.toDp() }

    var detail by remember(doc, index) { mutableStateOf<Detail?>(null) }
    if (isCur) {
        // Чёткий фрагмент: когда жесты затихли на 140 мс, дорисовываем страницу в разрешении экрана
        LaunchedEffect(doc, index, viewer, fitW) {
            zoom.clamp()
            snapshotFlow { Triple(zoom.scale, zoom.ox, zoom.oy) }
                .debounce(140)
                .collectLatest { (s, x, y) ->
                    if (s <= 1.15f) {
                        detail = null
                    } else {
                        val pw = fitW * s
                        val bmp = doc.renderRegion(index, viewer.width, viewer.height, pw, vw / 2f + x - pw / 2f, vh / 2f + y - fitH * s / 2f)
                        detail = if (bmp != null) Detail(bmp, s, x, y) else null
                    }
                }
        }
    }

    Box(
        Modifier.fillMaxSize()
            .then(
                if (isCur) {
                    Modifier
                        .pointerInput(zoom) {
                            detectTapGestures(onDoubleTap = { pos ->
                                val c = pos - Offset(size.width / 2f, size.height / 2f)
                                scope.launch { zoom.animateTo(if (zoom.zoomed) 1f else 2.5f, c) }
                            })
                        }
                        .pointerInput(zoom) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val ev = awaitPointerEvent()
                                    if (ev.changes.size > 1 || zoom.zoomed) {
                                        val z = ev.calculateZoom()
                                        val pan = ev.calculatePan()
                                        if (z != 1f || pan != Offset.Zero) {
                                            val c = ev.calculateCentroid(useCurrent = false) - Offset(size.width / 2f, size.height / 2f)
                                            zoom.zoomAt(zoom.scale * z, c, pan)
                                            for (i in ev.changes.indices) {
                                                val ch = ev.changes[i]
                                                if (ch.positionChanged()) ch.consume()
                                            }
                                        }
                                    }
                                } while (ev.changes.any { it.pressed })
                            }
                        }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(fitWdp, fitHdp).then(
                if (isCur) {
                    Modifier.graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.ox
                        translationY = zoom.oy
                    }
                } else {
                    Modifier
                }
            )
        ) { PdfPageView(doc, index, widthPx, hits, curHit) }

        if (isCur) {
            Canvas(Modifier.fillMaxSize()) {
                val d = detail
                if (d != null && d.scale == zoom.scale && d.ox == zoom.ox && d.oy == zoom.oy) {
                    drawImage(d.bmp.asImageBitmap(), filterQuality = FilterQuality.None)
                }
            }
        }
    }
}

@Composable
private fun ZoomLabel(zoom: ZoomState, onClick: () -> Unit) {
    val t = LocalT.current
    // Отдельный маленький composable: только он перерисовывается при пинче
    Tx("${(zoom.scale * 100).roundToInt()}%", t.muted, 14.sp, FontWeight.Medium, Modifier.bounceClick(onClick = onClick).padding(horizontal = 6.dp))
}

@Composable
fun ReaderScreen(book: Book, startPage: Int, onPage: (Int) -> Unit, onClose: () -> Unit, ocr: OcrService) {
    val t = LocalT.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember(book.uri) { mutableStateOf(false) }
    val doc by produceState<PdfDoc?>(null, book.uri) {
        val d = PdfDoc.open(ctx, book.uri)
        value = d
        if (d == null) failed = true
        awaitDispose { d?.close() }
    }
    val count = doc?.pages ?: 0
    val pager = rememberPagerState { doc?.pages ?: 0 }

    val zoom = remember { ZoomState() }
    var viewer by remember { mutableStateOf(IntSize.Zero) }
    val pagerLocked by remember { derivedStateOf { zoom.zoomed } }

    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<Match>>(emptyList()) }
    var cur by remember { mutableStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var searched by remember { mutableStateOf(false) }
    var gotoOpen by remember { mutableStateOf(false) }

    // ---------- OCR ----------
    val uriKey = book.uri.toString()
    val clipboard = LocalClipboardManager.current
    var ocrOpen by remember { mutableStateOf(false) }
    var ocrText by remember { mutableStateOf<String?>(null) }
    var ocrBusy by remember { mutableStateOf(false) }
    var ocrError by remember { mutableStateOf<String?>(null) }
    var ocrAll by remember { mutableStateOf(false) }
    var ocrDone by remember { mutableStateOf(0) }
    var ocrHits by remember { mutableStateOf<List<OcrHit>>(emptyList()) }
    val ocrJob = remember { arrayOfNulls<Job>(1) }
    LaunchedEffect(uriKey) { ocrDone = withContext(Dispatchers.IO) { ocr.cache.count(ocr.key(uriKey)) } }
    // текст текущей страницы подтягивается из кэша при листании, пока панель открыта
    LaunchedEffect(pager.currentPage, ocrOpen) {
        ocrError = null
        ocrText = if (ocrOpen) withContext(Dispatchers.IO) { ocr.cached(uriKey, pager.currentPage) } else null
    }
    val job = remember { arrayOfNulls<Job>(1) }
    val tok = remember { IntArray(1) }

    val cfg = LocalConfiguration.current
    val dens = LocalDensity.current.density
    val widthPx = (cfg.screenWidthDp * dens * 2f).toInt().coerceIn(900, 2000)

    LaunchedEffect(doc) {
        if (count > 0) pager.scrollToPage(startPage.coerceIn(0, count - 1))
    }
    // При смене страницы масштаб сбрасывается
    LaunchedEffect(pager.currentPage, count) {
        zoom.reset()
        if (count > 0) onPage(pager.currentPage)
    }

    fun recognizeCurrent() {
        val d = doc ?: return
        if (ocrBusy || ocrAll) return
        val p = pager.currentPage
        ocrBusy = true
        ocrError = null
        scope.launch {
            try {
                val text = ocr.page(d, uriKey, p)
                if (pager.currentPage == p) ocrText = text
                ocrDone = ocr.cache.count(ocr.key(uriKey))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: OcrException) {
                ocrError = e.message
            } catch (e: Throwable) {
                ocrError = "Не удалось распознать страницу: ${e.message?.take(100) ?: e.javaClass.simpleName}"
            } finally {
                ocrBusy = false
            }
        }
    }

    fun recognizeAll() {
        val d = doc ?: return
        if (ocrAll) return
        ocrAll = true
        ocrError = null
        ocrJob[0] = scope.launch {
            try {
                for (p in 0 until d.pages) {
                    if (ocr.cached(uriKey, p) == null) ocr.page(d, uriKey, p)
                    ocrDone = ocr.cache.count(ocr.key(uriKey))
                    if (p == pager.currentPage) ocrText = ocr.cached(uriKey, p)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // остановлено пользователем: уже распознанные страницы остаются в кэше
            } catch (e: OcrException) {
                ocrError = e.message
            } catch (e: Throwable) {
                ocrError = "Распознавание остановлено: ${e.message?.take(100) ?: e.javaClass.simpleName}"
            } finally {
                ocrAll = false
            }
        }
    }

    fun runSearch() {
        val d = doc
        val q = query.trim()
        if (d == null || q.isEmpty() || (!SEARCH_OK && ocrDone == 0)) return
        job[0]?.cancel()
        tok[0] = tok[0] + 1
        val my = tok[0]
        searching = true
        searched = false
        matches = emptyList()
        progress = 0
        job[0] = scope.launch {
            // 1) текстовый слой PDF (Android 15+); 2) кэш распознанного текста: для сканов и для более старых Android
            val res = if (SEARCH_OK) d.search(q) { if (tok[0] == my) progress = it } else emptyList()
            val fromOcr = withContext(Dispatchers.IO) { ocr.cache.search(ocr.key(uriKey), q) }
            if (tok[0] == my) {
                ocrHits = fromOcr
                val have = res.map { it.page }.toSet()
                val merged = (res + fromOcr.filter { it.page !in have }.map { Match(it.page, emptyList()) }).sortedBy { it.page }
                matches = merged
                cur = 0
                searching = false
                searched = true
                if (merged.isNotEmpty()) pager.scrollToPage(merged[0].page)
            }
        }
    }

    fun goMatch(delta: Int) {
        if (matches.isEmpty()) return
        cur = (cur + delta + matches.size) % matches.size
        scope.launch { pager.scrollToPage(matches[cur].page) }
    }

    Column(
        Modifier.fillMaxSize().backdrop()
            .pointerInput(Unit) { detectTapGestures(onTap = { }) }
            .statusBarsPadding().navigationBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArrowBtn("‹", true, onClose)
            Column(Modifier.weight(1f)) {
                Tx(book.name.removeSuffix(".pdf").removeSuffix(".PDF"), t.ink, 16.sp, FontWeight.SemiBold)
                if (count > 0) Tx("$count стр.", t.muted, 12.sp)
            }
            IconBtn(Icons.Default.Search, searchOpen, 0f, "Поиск") { searchOpen = !searchOpen }
        }

        if (count > 0) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Seg("Распознать текст", ocrOpen) {
                    ocrOpen = !ocrOpen
                    if (ocrOpen && ocr.cached(uriKey, pager.currentPage) == null) recognizeCurrent()
                }
                if (ocrDone > 0) Tx("Распознано: $ocrDone из $count стр.", t.muted, 12.sp)
            }
        }

        AnimatedVisibility(
            visible = searchOpen,
            enter = LocalMotion.current.expand(),
            exit = LocalMotion.current.shrink()
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Tx("Слово или предложение", t.muted, 14.sp) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    colors = fieldColors()
                )
                val msg = when {
                    !SEARCH_OK && ocrDone == 0 -> "Поиск по тексту PDF работает на Android 15 и новее. Распознай страницы кнопкой выше, и поиск заработает по ним"
                    searching -> "Поиск… $progress из $count"
                    searched && matches.isEmpty() -> "Ничего не найдено" + (if (ocrDone < count) ". Для сканов сначала распознай страницы: кнопка «Распознать текст»" else "")
                    matches.isNotEmpty() -> "${cur + 1} из ${matches.size}"
                    else -> ""
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tx(msg, t.muted, 13.sp, m = Modifier.weight(1f))
                    if (matches.isNotEmpty()) {
                        ArrowBtn("‹", true) { goMatch(-1) }
                        ArrowBtn("›", true) { goMatch(1) }
                    }
                    DlgBtn("Найти", t.onAccent, t.accent) { runSearch() }
                }
            }
        }

        // Область просмотра обрезается по границам: масштабированная страница не может заехать на шапку и нижнюю панель
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { viewer = it }) {
            val d = doc
            if (d != null && count > 0) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = !pagerLocked,
                    beyondViewportPageCount = 1,
                    pageSpacing = 8.dp,
                    key = { it }
                ) { p ->
                    val isCur = p == pager.currentPage
                    val hits = remember(matches, p) { matches.filter { it.page == p }.flatMap { it.rects } }
                    val safeCur = if (matches.isEmpty()) 0 else cur.coerceIn(0, matches.size - 1)
                    val curHit = if (matches.isNotEmpty() && matches[safeCur].page == p) matches[safeCur].rects else emptyList()
                    ZoomablePage(d, p, isCur, zoom, viewer, widthPx, hits, curHit)
                }
            } else {
                Tx(
                    if (failed) "Не удалось открыть PDF" else "Загрузка…", t.muted,
                    m = Modifier.align(Alignment.Center).padding(20.dp)
                )
            }

            if (ocrOpen && count > 0) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)
                        .panel(RoundedCornerShape(20.dp)).background(t.bg.copy(alpha = .94f), RoundedCornerShape(20.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tx("Текст страницы ${pager.currentPage + 1}", t.ink, 15.sp, FontWeight.SemiBold, Modifier.weight(1f))
                        val txt = ocrText
                        if (!txt.isNullOrBlank()) DlgBtn("Копировать", t.ink, t.accent.copy(alpha = .12f)) { clipboard.setText(AnnotatedString(txt)) }
                        DlgBtn("Закрыть", t.ink, t.accent.copy(alpha = .12f)) { ocrOpen = false }
                    }
                    Column(Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState())) {
                        val txt = ocrText
                        when {
                            ocrBusy -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(Modifier.size(16.dp), color = t.accent, strokeWidth = 2.dp)
                                Tx("Распознаю страницу…", t.muted, 14.sp)
                            }
                            ocrError != null -> Tx(ocrError ?: "", OFF_COLOR, 14.sp)
                            txt == null -> Tx("Страница ещё не распознана", t.muted, 14.sp)
                            txt.isBlank() -> Tx("На странице не найдено текста", t.muted, 14.sp)
                            else -> SelectionContainer { Tx(txt, t.ink, 14.sp) }
                        }
                        if (ocrHits.isNotEmpty() && query.isNotBlank()) {
                            Tx("Найдено в распознанном тексте:", t.muted, 13.sp, FontWeight.SemiBold, Modifier.padding(top = 8.dp))
                            ocrHits.take(30).forEach { h ->
                                Tx(
                                    "стр. ${h.page + 1}: ${h.snippet}", t.ink, 13.sp, m = Modifier
                                        .fillMaxWidth().bounceClick { scope.launch { pager.scrollToPage(h.page) } }.padding(vertical = 5.dp)
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (ocrText == null && !ocrBusy && !ocrAll) DlgBtn("Распознать страницу", t.onAccent, t.accent) { recognizeCurrent() }
                        if (!ocrAll) {
                            DlgBtn("Все страницы", t.ink, t.accent.copy(alpha = .12f)) { recognizeAll() }
                        } else {
                            DlgBtn("Остановить", Color.White, OFF_COLOR) { ocrJob[0]?.cancel() }
                            Tx("$ocrDone из $count", t.muted, 13.sp)
                        }
                    }
                    if (ocrAll) LinearProgressIndicator(progress = { ocrDone.toFloat() / count.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth(), color = t.accent)
                }
            }
        }

        if (count > 0) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                    .panel(RoundedCornerShape(24.dp)).padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Tx(
                        "${pager.currentPage + 1} / $count", t.ink, 15.sp, FontWeight.SemiBold,
                        Modifier.bounceClick { gotoOpen = true }.padding(end = 12.dp)
                    )
                    Slider(
                        value = pager.currentPage.toFloat(),
                        onValueChange = { v -> scope.launch { pager.scrollToPage(v.roundToInt()) } },
                        valueRange = 0f..maxOf(1f, (count - 1).toFloat()),
                        enabled = count > 1,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = t.accent,
                            activeTrackColor = t.accent,
                            inactiveTrackColor = t.line
                        )
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CtrlBtn("«") { scope.launch { pager.scrollToPage(maxOf(0, pager.currentPage - 10)) } }
                    CtrlBtn("‹") { scope.launch { pager.scrollToPage(maxOf(0, pager.currentPage - 1)) } }
                    CtrlBtn("›") { scope.launch { pager.scrollToPage(minOf(count - 1, pager.currentPage + 1)) } }
                    CtrlBtn("»") { scope.launch { pager.scrollToPage(minOf(count - 1, pager.currentPage + 10)) } }
                    Spacer(Modifier.weight(1f))
                    CtrlBtn("−") { scope.launch { zoom.animateTo(zoom.scale / 1.4f, Offset.Zero) } }
                    ZoomLabel(zoom) { scope.launch { zoom.animateTo(1f, Offset.Zero) } }
                    CtrlBtn("+") { scope.launch { zoom.animateTo(zoom.scale * 1.4f, Offset.Zero) } }
                }
            }
        }
    }

    if (gotoOpen) {
        var txt by remember { mutableStateOf("") }
        val shape = RoundedCornerShape(28.dp)
        val go = {
            val n = txt.toIntOrNull()
            if (n != null && count > 0) {
                scope.launch { pager.scrollToPage((n - 1).coerceIn(0, count - 1)) }
                gotoOpen = false
            }
        }
        Dialog(onDismissRequest = { gotoOpen = false }) {
            Column(
                Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Tx("Перейти на страницу", t.ink, 20.sp, FontWeight.Bold)
                OutlinedTextField(
                    value = txt,
                    onValueChange = { v -> txt = v.filter { it.isDigit() }.take(5) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Tx("от 1 до $count", t.muted, 14.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() }),
                    colors = fieldColors()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.weight(1f))
                    DlgBtn("Отмена", t.ink, t.accent.copy(alpha = .12f)) { gotoOpen = false }
                    DlgBtn("Перейти", t.onAccent, t.accent) { go() }
                }
            }
        }
    }
}

/** kind: 0 папка не выбрана, 1 учебник не найден, 2 несколько подходящих файлов. */
class BookAsk(val subject: String, val options: List<Book>, val kind: Int)

@Composable
fun BookDialog(
    ask: BookAsk, onPickFolder: () -> Unit, onPickFile: () -> Unit,
    onOpen: (Book) -> Unit, onDismiss: () -> Unit
) {
    val t = LocalT.current
    val shape = RoundedCornerShape(28.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(t.bg).panel(shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (ask.kind) {
                0 -> {
                    Tx("Нужна папка с учебниками", t.ink, 20.sp, FontWeight.Bold)
                    Tx(
                        "Распакуй Учебники.zip на телефон и выбери папку с PDF. Приложение само подберёт учебник к каждому предмету.",
                        t.muted, 14.sp
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DlgBtn("Выбрать папку", t.onAccent, t.accent) { onPickFolder() }
                        DlgBtn("Выбрать файл", t.ink, t.accent.copy(alpha = .12f)) { onPickFile() }
                    }
                }
                1 -> {
                    Tx("Учебник не найден", t.ink, 20.sp, FontWeight.Bold)
                    Tx(
                        "Для предмета «${ask.subject}» в выбранной папке нет подходящего PDF. Можно указать файл вручную.",
                        t.muted, 14.sp
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DlgBtn("Выбрать файл", t.onAccent, t.accent) { onPickFile() }
                        DlgBtn("Закрыть", t.ink, t.accent.copy(alpha = .12f)) { onDismiss() }
                    }
                }
                else -> {
                    Tx("Какой учебник открыть?", t.ink, 20.sp, FontWeight.Bold)
                    Tx(ask.subject, t.muted, 14.sp)
                    ask.options.forEach { b ->
                        Tx(
                            b.name.removeSuffix(".pdf").removeSuffix(".PDF"), t.ink, 15.sp, FontWeight.Medium,
                            Modifier.fillMaxWidth().bounceClick { onOpen(b) }.panel(RoundedCornerShape(14.dp)).padding(14.dp)
                        )
                    }
                }
            }
        }
    }
}
