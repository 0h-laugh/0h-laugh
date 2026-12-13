package dev.ohlaugh.watchdogs.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Czas animacji w sekundach, aktualizowany co klatkę ekranu.
 * withFrameNanos czeka na następną klatkę (60/120 Hz) – to serce każdej płynnej animacji.
 */
@Composable
fun animationTime(): Float {
    val t by produceState(0f) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { value = (it - start) / 1_000_000_000f }
    }
    return t
}

/**
 * Falująca siatka kropek. Każda kropka ma promień zależny od
 *   cos(odległość_od_środka - czas)
 * – to ta sama matematyka, co fale na wodzie: grzbiety rozchodzą się koncentrycznie.
 */
@Composable
fun DotWave(
    modifier: Modifier,
    color: Color = Accent,
    spacing: Dp = 16.dp,
    centerX: Float = 0.5f,
    centerY: Float = 0.35f,
    speed: Float = 1.6f,
) {
    val time = animationTime()
    Canvas(modifier) {
        val s = spacing.toPx()
        val cx = size.width * centerX
        val cy = size.height * centerY
        var x = s / 2
        while (x < size.width) {
            var y = s / 2
            while (y < size.height) {
                val d = hypot(x - cx, y - cy) / s
                val w = (cos(d * 0.55f - time * speed) + 1f) / 2f
                // kropki gasną z odległością od środka – fala "znika" na brzegach
                val fade = (1f - d / 60f).coerceIn(0.15f, 1f)
                drawCircle(color.copy(alpha = (0.06f + 0.5f * w) * fade), radius = s * (0.08f + 0.24f * w), center = Offset(x, y))
                y += s
            }
            x += s
        }
    }
}

/** Ziarno: tysiące drobnych kropek rozrzuconych losowo – daje "filmowe" tło jak na stronach z dots. */
fun Modifier.grain(density: Float = 0.0035f, color: Color = Color.White.copy(alpha = 0.07f)): Modifier = drawWithCache {
    val rnd = Random(7)
    val n = (size.width * size.height * density / 10f).toInt().coerceAtMost(12000)
    val pts = List(n) { Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height) }
    onDrawBehind { drawPoints(pts, PointMode.Points, color, strokeWidth = 1.4f, cap = StrokeCap.Round) }
}

private class Particle(var x: Float, var y: Float, var tx: Float, var ty: Float) {
    var vx = 0f
    var vy = 0f
}

/**
 * Tekst złożony z cząsteczek.
 *  1. Rysujemy tekst do niewidocznej bitmapy (zwykły android.graphics.Canvas).
 *  2. Co kilka pikseli sprawdzamy, czy piksel jest zamalowany – jeśli tak, to "cel" dla cząsteczki.
 *  3. Każda cząsteczka to sprężynka ciągnięta do swojego celu (siła ~ odległość, tłumienie).
 *  4. Palec odpycha cząsteczki – po puszczeniu wracają na miejsce.
 */
@Composable
fun ParticleText(
    text: String,
    modifier: Modifier,
    color: Color = Neon,
    monospace: Boolean = false,
    step: Dp = 4.dp,
    dotSize: Dp = 2.2.dp,
    maxTextPx: Float = 400f,
    agitation: Float = 0f,
) {
    val stepPx = with(LocalDensity.current) { step.toPx() }
    ParticleField(text, modifier, color, dotSize, agitation) { w, h -> sampleText(text, w, h, monospace, maxTextPx, stepPx) }
}

/**
 * Obrazek z assets/ złożony z cząsteczek (np. nasz kot z tatuażu: assets/cat.png).
 * Liczy się tylko kanał alfa: nieprzezroczyste piksele = miejsca na kropki.
 */
@Composable
fun ParticleImage(
    asset: String,
    modifier: Modifier,
    color: Color = Neon,
    step: Dp = 3.dp,
    dotSize: Dp = 2.dp,
    agitation: Float = 0f,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bitmap = remember(asset) { context.assets.open(asset).use { android.graphics.BitmapFactory.decodeStream(it) } }
    val stepPx = with(LocalDensity.current) { step.toPx() }
    ParticleField(asset, modifier, color, dotSize, agitation) { w, h -> sampleBitmap(bitmap, w, h, stepPx) }
}

/** Wspólny silnik: cele + fizyka + rysowanie. `agitation` > 0 = cząsteczki drżą (np. kot w stanie alarmu). */
@Composable
private fun ParticleField(
    key: Any,
    modifier: Modifier,
    color: Color,
    dotSize: Dp,
    agitation: Float,
    targetsFor: (Int, Int) -> List<Pair<Float, Float>>,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val particles = remember { mutableListOf<Particle>() }
    var touch by remember { mutableStateOf<Offset?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    val shake by androidx.compose.runtime.rememberUpdatedState(agitation)

    // Nowe cele, gdy zmienia się kształt albo rozmiar – cząsteczki same przelatują do nowego kształtu.
    LaunchedEffect(key, size) {
        if (size.width == 0 || size.height == 0) return@LaunchedEffect
        val rnd = Random(key.hashCode())
        val targets = targetsFor(size.width, size.height).shuffled(rnd)
        while (particles.size > targets.size) particles.removeAt(particles.size - 1)
        targets.forEachIndexed { i, (tx, ty) ->
            if (i < particles.size) { particles[i].tx = tx; particles[i].ty = ty }
            else particles += Particle(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height, tx, ty)
        }
    }

    // Pętla fizyki – co klatkę ekranu.
    LaunchedEffect(Unit) {
        val rnd = Random(1)
        while (true) {
            withFrameNanos { nanos ->
                val t = touch
                val radius = 90f
                val noise = 0.25f + shake * 3f
                for (p in particles) {
                    p.vx = (p.vx + (p.tx - p.x) * 0.06f) * 0.84f + (rnd.nextFloat() - 0.5f) * noise
                    p.vy = (p.vy + (p.ty - p.y) * 0.06f) * 0.84f + (rnd.nextFloat() - 0.5f) * noise
                    if (t != null) {
                        val dx = p.x - t.x
                        val dy = p.y - t.y
                        val d = sqrt(dx * dx + dy * dy)
                        if (d < radius && d > 0.1f) {
                            val f = (1f - d / radius) * 9f
                            p.vx += dx / d * f
                            p.vy += dy / d * f
                        }
                    }
                    p.x += p.vx
                    p.y += p.vy
                }
                frame = nanos
            }
        }
    }

    Canvas(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        touch = e.changes.firstOrNull()?.takeIf { it.pressed }?.position
                    }
                }
            }
    ) {
        // Odczyt `frame` sprawia, że Compose przerysowuje Canvas co klatkę.
        if (frame < 0 || particles.isEmpty()) return@Canvas
        val pts = ArrayList<Offset>(particles.size)
        particles.forEach { pts += Offset(it.x, it.y) }
        drawPoints(pts, PointMode.Points, color, strokeWidth = dotSize.toPx(), cap = StrokeCap.Round)
    }
}

/** Skaluje bitmapę do pola (zachowując proporcje) i zwraca punkty siatki tam, gdzie jest "tusz". */
private fun sampleBitmap(src: Bitmap, w: Int, h: Int, stepPx: Float): List<Pair<Float, Float>> {
    val scale = minOf(w / src.width.toFloat(), h / src.height.toFloat())
    val bw = (src.width * scale).toInt().coerceAtLeast(1)
    val bh = (src.height * scale).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(src, bw, bh, true)
    val px = IntArray(bw * bh)
    scaled.getPixels(px, 0, bw, 0, 0, bw, bh)
    if (scaled !== src) scaled.recycle()
    val ox = (w - bw) / 2f
    val oy = (h - bh) / 2f
    var step = max(2f, stepPx)
    var out: List<Pair<Float, Float>>
    do {
        val list = ArrayList<Pair<Float, Float>>()
        var y = step / 2
        while (y < bh) {
            var x = step / 2
            while (x < bw) {
                if ((px[y.toInt() * bw + x.toInt()] ushr 24) > 110) list += (ox + x) to (oy + y)
                x += step
            }
            y += step
        }
        out = list
        step *= 1.2f
    } while (out.size > 3000)
    return out
}

/** Rysuje tekst do bitmapy i zwraca środki zamalowanych "pikseli" siatki. */
private fun sampleText(text: String, w: Int, h: Int, monospace: Boolean, maxTextPx: Float, stepPx: Float): List<Pair<Float, Float>> {
    val lines = text.split('\n')
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = if (monospace) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) else Typeface.create("sans-serif-black", Typeface.NORMAL)
        textSize = 100f
    }
    // Dobieramy rozmiar czcionki, żeby tekst wypełnił pole.
    val widest = lines.maxOf { paint.measureText(it) }.coerceAtLeast(1f)
    val lineH = paint.fontSpacing
    val scale = minOf(w * 0.94f / widest, h * 0.94f / (lineH * lines.size))
    paint.textSize = (100f * scale).coerceAtMost(maxTextPx)

    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
    val canvas = android.graphics.Canvas(bmp)
    val fm = paint.fontMetrics
    val totalH = paint.fontSpacing * lines.size
    var baseline = (h - totalH) / 2f - fm.ascent
    val blockW = lines.maxOf { paint.measureText(it) }
    val left = (w - blockW) / 2f
    lines.forEach { line ->
        // monospace (kot ASCII) wyrównujemy do lewej krawędzi bloku, żeby rysunek się nie rozjechał
        val x = if (monospace) left else (w - paint.measureText(line)) / 2f
        canvas.drawText(line, x, baseline, paint)
        baseline += paint.fontSpacing
    }

    val px = IntArray(w * h)
    // ALPHA_8 nie wspiera getPixels w każdej wersji – kopiujemy do ARGB.
    val argb = bmp.copy(Bitmap.Config.ARGB_8888, false)
    argb.getPixels(px, 0, w, 0, 0, w, h)
    bmp.recycle(); argb.recycle()

    var step = max(2f, stepPx)
    var out: List<Pair<Float, Float>>
    do {
        val list = ArrayList<Pair<Float, Float>>()
        var y = step / 2
        while (y < h) {
            var x = step / 2
            while (x < w) {
                if ((px[y.toInt() * w + x.toInt()] ushr 24) > 110) list += x to y
                x += step
            }
            y += step
        }
        out = list
        step *= 1.25f
    } while (out.size > 2600)
    return out
}
