package com.erl.gaitkeeper.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** A tappable score marker, in viewBox units. */
/** [changed] = score differs from the last visit; drawn with a small copper dot. */
data class MapMarker(
    val id: String, val x: Float, val y: Float, val level: Int, val label: String, val selected: Boolean,
    val trend: com.erl.gaitkeeper.Trend = com.erl.gaitkeeper.Trend.NONE, val fill: Color? = null,  // fill overrides the score colour (used for tone)
    val key: Boolean = false,  // starred as a key finding: gold star badge
)

data class MapLabel(
    val x: Float, val y: Float, val text: String, val size: Float = 10f,
    val bold: Boolean = false, val center: Boolean = false, val muted: Boolean = false,
)

data class MapLine(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

/**
 * The prototype's SVG maps as a Compose canvas: the owner's artwork, optionally mirrored
 * (the art shows the horse's right side; the Left view flips it), with coloured score
 * markers on top. Taps snap to the nearest marker so small markers are still easy to hit.
 */
@Composable
fun BodyMap(
    @DrawableRes image: Int,
    viewW: Float,
    viewH: Float,
    imgX: Float, imgY: Float, imgW: Float, imgH: Float,
    mirror: Boolean,
    markers: List<MapMarker>,
    onTap: (String) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    maxHeight: Dp = Dp.Unspecified,
    labels: List<MapLabel> = emptyList(),
    lines: List<MapLine> = emptyList(),
) {
    if (maxHeight != Dp.Unspecified) {
        BodyMapCanvas(image, viewW, viewH, imgX, imgY, imgW, imgH, mirror, markers, onTap, description,
            modifier.heightIn(max = maxHeight).aspectRatio(viewW / viewH, matchHeightConstraintsFirst = true), labels, lines)
        return
    }
    // Wide (lateral) maps get a zoom on phones, where markers crowd together on the head and neck.
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val phone = maxWidth < 600.dp
        var zoom by rememberSaveable { mutableStateOf(false) }
        val w = if (phone && zoom) maxWidth * 1.9f else maxWidth
        Column {
            if (phone) {
                Pill(if (zoom) "Zoom out" else "Zoom in to tap small areas", zoom, { zoom = !zoom },
                    Modifier.padding(bottom = 6.dp), small = true, onColor = LocalGk.current.accent2)
            }
            val scroll = rememberScrollState()
            // the head is where the small markers are: start there (right-hand end on the Right view)
            LaunchedEffect(zoom, mirror) {
                withFrameNanos { }
                scroll.scrollTo(if (zoom && !mirror) scroll.maxValue else 0)
            }
            Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                BodyMapCanvas(image, viewW, viewH, imgX, imgY, imgW, imgH, mirror, markers, onTap, description,
                    Modifier.width(w).aspectRatio(viewW / viewH), labels, lines)
            }
        }
    }
}

@Composable
private fun BodyMapCanvas(
    @DrawableRes image: Int,
    viewW: Float,
    viewH: Float,
    imgX: Float, imgY: Float, imgW: Float, imgH: Float,
    mirror: Boolean,
    markers: List<MapMarker>,
    onTap: (String) -> Unit,
    description: String,
    sized: Modifier,
    labels: List<MapLabel>,
    lines: List<MapLine>,
) {
    val bmp: ImageBitmap = ImageBitmap.imageResource(image)
    val gk = LocalGk.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val selColor = gk.accent2
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val currentMarkers by rememberUpdatedState(markers)
    val currentTap by rememberUpdatedState(onTap)

    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "pulseF",
    )

    Canvas(
        sized
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    val sc = size.width / viewW
                    val vx = o.x / sc
                    val vy = o.y / sc
                    // generous hit radius: at least 24dp on screen, or 2.2 marker radii
                    val reach = max(24.dp.toPx() / sc, 24f)
                    currentMarkers.minByOrNull { hypot(it.x - vx, it.y - vy) }
                        ?.takeIf { hypot(it.x - vx, it.y - vy) <= reach }
                        ?.let { currentTap(it.id) }
                }
            },
    ) {
        val sc = size.width / viewW
        // artwork, fitted inside its box like SVG's xMidYMid meet
        val boxW = imgW * sc
        val boxH = imgH * sc
        val ar = bmp.width.toFloat() / bmp.height
        val (dw, dh) = if (boxW / boxH > ar) boxH * ar to boxH else boxW to boxW / ar
        val left = imgX * sc + (boxW - dw) / 2
        val top = imgY * sc + (boxH - dh) / 2
        val cx = (imgX + imgW / 2) * sc
        withTransform({ if (mirror) scale(-1f, 1f, pivot = Offset(cx, size.height / 2)) }) {
            drawImage(bmp, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize(dw.roundToInt(), dh.roundToInt()))
        }

        fun sp(units: Float) = with(density) { (units * sc).toSp() }

        lines.forEach { l ->
            drawLine(gk.muted, Offset(l.x1 * sc, l.y1 * sc), Offset(l.x2 * sc, l.y2 * sc), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * sc, 3 * sc)))
        }
        labels.forEach { l ->
            val layout = measurer.measure(
                l.text,
                TextStyle(fontSize = sp(l.size), fontWeight = if (l.bold) FontWeight.Bold else FontWeight.Normal, color = if (l.muted) gk.muted else textColor),
            )
            val tx = l.x * sc - if (l.center) layout.size.width / 2f else 0f
            drawText(layout, topLeft = Offset(tx, l.y * sc - layout.size.height * 0.75f))
        }

        val minR = 12.dp.toPx()
        markers.forEach { m ->
            val c = Offset(m.x * sc, m.y * sc)
            val r = max(11f * sc, minR)
            if (m.selected) {
                drawCircle(selColor.copy(alpha = (1f - pulse) * 0.6f), radius = r * (1f + pulse * 0.9f), center = c)
            }
            val fill = m.fill ?: gk.score[m.level.coerceIn(0, 3)]
            drawCircle(fill.copy(alpha = 0.78f), radius = r, center = c)
            // very dark fills (tone +4) get a white number so it stays readable
            val numColor = if (fill.luminance() < 0.12f) Color.White else textColor
            drawCircle(
                if (m.selected) selColor else textColor.copy(alpha = 0.8f), radius = r, center = c,
                style = Stroke(width = if (m.selected) 3.dp.toPx() else 1.2.dp.toPx()),
            )
            val layout = measurer.measure(m.label, TextStyle(fontSize = with(density) { (r * 0.95f).toSp() }, fontWeight = FontWeight.Bold, color = numColor))
            drawText(layout, topLeft = Offset(c.x - layout.size.width / 2f, c.y - layout.size.height / 2f))
            if (m.key) {
                // key finding: gold star badge at the lower left
                val d = Offset(c.x - r * 0.85f, c.y + r * 0.85f)
                drawCircle(Color.White, radius = r * 0.62f, center = d)
                drawCircle(KEY_GOLD, radius = r * 0.5f, center = d)
                val sl = measurer.measure("★", TextStyle(fontSize = with(density) { (r * 0.75f).toSp() }, fontWeight = FontWeight.Bold, color = Color.White))
                drawText(sl, topLeft = Offset(d.x - sl.size.width / 2f, d.y - sl.size.height / 2f))
            }
            if (m.trend != com.erl.gaitkeeper.Trend.NONE) {
                // better = green up arrow, worse = red down arrow, mixed = copper dot
                val d = Offset(c.x + r * 0.85f, c.y - r * 0.85f)
                val col = trendColor(m.trend, gk.accent2)
                drawCircle(Color.White, radius = r * 0.62f, center = d)
                drawCircle(col, radius = r * 0.5f, center = d)
                val glyph = trendGlyph(m.trend)
                if (glyph.isNotEmpty()) {
                    val tl = measurer.measure(glyph, TextStyle(fontSize = with(density) { (r * 0.8f).toSp() }, fontWeight = FontWeight.Bold, color = Color.White))
                    drawText(tl, topLeft = Offset(d.x - tl.size.width / 2f, d.y - tl.size.height / 2f))
                }
            }
        }
    }
}

val TREND_BETTER = Color(0xFF2F8F55)
val TREND_WORSE = Color(0xFFC23B30)
fun trendColor(t: com.erl.gaitkeeper.Trend, mixed: Color) = when (t) {
    com.erl.gaitkeeper.Trend.BETTER -> TREND_BETTER
    com.erl.gaitkeeper.Trend.WORSE -> TREND_WORSE
    else -> mixed
}
fun trendGlyph(t: com.erl.gaitkeeper.Trend) = when (t) {
    com.erl.gaitkeeper.Trend.BETTER -> "↑"
    com.erl.gaitkeeper.Trend.WORSE -> "↓"
    else -> ""
}
