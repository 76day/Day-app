package com.xexqq.diary

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Настоящее «жидкое стекло» (Android 13+). Работает в два слоя, как и стекло на iOS:
 * 1) всё, что лежит ПОД стеклом (фон и экран), записывается в графический слой [Backdrop.layer];
 * 2) элемент-стекло рисует этот слой заново внутри себя, прогнав через размытие и шейдер преломления
 *    (края «втягивают» картинку, лёгкая цветовая дисперсия, блик по кромке).
 * Стекло должно лежать ВНЕ записываемой области, иначе слой рисовал бы сам себя.
 * Ниже Android 13 и при выключенном «жидком стекле» остаётся прежняя матовая панель.
 */
@Stable
class Backdrop(val layer: GraphicsLayer) {
    /** Положение записываемой области в окне. Нужно, чтобы совместить картинку под стеклом с положением стекла. */
    var origin by mutableStateOf(Offset.Zero)
}

val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Высота плавающей нижней панели: экраны добавляют её снизу, чтобы последний элемент не оказался под стеклом. */
val LocalBarInset = staticCompositionLocalOf { 0.dp }

/** Записывает содержимое (включая фон ниже по цепочке) в слой и рисует его как обычно. */
fun Modifier.recordBackdrop(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        b.layer.record {
            this@drawWithContent.drawContent()
        }
        drawLayer(b.layer)
    }

private class GlassHolder {
    var w = -1
    var h = -1
    var r = -1f
}

/** Шейдер и размытие. Отдельный объект с @RequiresApi: на старых версиях его класс не загружается. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object GlassFx {
    private const val AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float bend;
uniform float bezel;
uniform float px;

float sdBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 hs = size * 0.5;
    float2 p = coord - hs;
    float inside = -sdBox(p, hs, radius);
    float t = clamp(1.0 - inside / bezel, 0.0, 1.0);
    float2 g = float2(
        sdBox(p + float2(1.0, 0.0), hs, radius) - sdBox(p - float2(1.0, 0.0), hs, radius),
        sdBox(p + float2(0.0, 1.0), hs, radius) - sdBox(p - float2(0.0, 1.0), hs, radius));
    float2 n = g / max(length(g), 0.0001);
    float2 off = n * (bend * t * t);
    float2 lo = float2(0.5);
    float2 hi = size - float2(0.5);
    float2 sr = clamp(coord - off * 1.00, lo, hi);
    float2 sg = clamp(coord - off * 1.06, lo, hi);
    float2 sb = clamp(coord - off * 1.12, lo, hi);
    half4 c = half4(content.eval(sr).r, content.eval(sg).g, content.eval(sb).b, content.eval(sg).a);
    float2 light = normalize(float2(-0.55, -0.83));
    float facing = max(dot(n, light), 0.0);
    float rim = pow(clamp(1.0 - inside / (3.0 * px), 0.0, 1.0), 2.0);
    float glow = rim * (0.12 + 0.55 * facing);
    float shade = rim * 0.10 * max(dot(n, -light), 0.0);
    c.rgb += half3(glow - shade);
    return c;
}
"""

    fun build(w: Float, h: Float, r: Float, density: Float): androidx.compose.ui.graphics.RenderEffect {
        val blur = RenderEffect.createBlurEffect(5f * density, 5f * density, Shader.TileMode.CLAMP)
        val rs = RuntimeShader(AGSL)
        rs.setFloatUniform("size", w, h)
        rs.setFloatUniform("radius", r)
        rs.setFloatUniform("bend", 14f * density)
        rs.setFloatUniform("bezel", 18f * density)
        rs.setFloatUniform("px", density)
        val lens = RenderEffect.createRuntimeShaderEffect(rs, "content")
        // сначала размытие, затем преломление по уже размытой картинке
        return RenderEffect.createChainEffect(lens, blur).asComposeRenderEffect()
    }
}

/** Стеклянная панель. [pill] = полностью скруглённая (кнопка-капля). Без поддержки возвращает обычную панель приложения. */
@Composable
fun Modifier.liquidGlass(corner: Dp, pill: Boolean = false): Modifier {
    val backdrop = LocalBackdrop.current
    val t = LocalT.current
    val shape = if (pill) CircleShape else RoundedCornerShape(corner)
    if (backdrop == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this.panel(shape)
    val layer = rememberGraphicsLayer()
    val holder = remember { GlassHolder() }
    var pos by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { pos = it.positionInRoot() }
        .drawWithContent {
            val w = size.width.roundToInt()
            val h = size.height.roundToInt()
            if (w <= 0 || h <= 0) {
                drawContent()
                return@drawWithContent
            }
            val r = if (pill) min(w, h) / 2f else corner.toPx()
            if (holder.w != w || holder.h != h || holder.r != r) {
                layer.renderEffect = GlassFx.build(w.toFloat(), h.toFloat(), r, density)
                holder.w = w
                holder.h = h
                holder.r = r
            }
            layer.record(this, layoutDirection, IntSize(w, h)) {
                translate(left = backdrop.origin.x - pos.x, top = backdrop.origin.y - pos.y) {
                    drawLayer(backdrop.layer)
                }
            }
            val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithContent)) }
            clipPath(path) {
                drawLayer(layer)
                // лёгкая подложка цветом темы: текст на стекле остаётся читаемым
                drawRect(t.bg.copy(alpha = if (t.dark) .28f else .20f))
            }
            drawPath(path, Color.White.copy(alpha = if (t.dark) .22f else .55f), style = Stroke(1.dp.toPx()))
            drawContent()
        }
}

/** Работает ли настоящее стекло на этом устройстве. */
fun realGlassSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
