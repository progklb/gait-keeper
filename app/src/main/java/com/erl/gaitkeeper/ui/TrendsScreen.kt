package com.erl.gaitkeeper.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.erl.gaitkeeper.AppViewModel
import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.logic.ChartSpec
import com.erl.gaitkeeper.logic.Trends

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrendsScreen(vm: AppViewModel) {
    val all = vm.allVisits
    val mod = vm.trendModality
    NoteBanner(
        if (vm.saved.isEmpty()) "Only today's entries so far. Trends fill in as you save visits for this horse."
        else "${vm.saved.size} saved visit${if (vm.saved.size == 1) "" else "s"} plus the visit you have open. Change a score on another tab and come back.",
    )
    SectionCard("Treatment modality", "Pick a modality to mark the visits where it was used on every chart.") {
        ChipFlow(listOf("None") + Cfg.MODS, { (if (it == "None") "" else it) == mod }, {
            val m = if (it == "None") "" else it
            vm.trendModality = if (vm.trendModality == m) "" else m
        })
        if (mod.isNotEmpty()) {
            Muted("Average change by the next visit (negative = improved):", Modifier.padding(top = 12.dp, bottom = 4.dp))
            Trends.effects(all, mod).forEach { e ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text(e.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(170.dp))
                    Text("after $mod: ${Trends.fmt(e.with)} (n=${e.nWith}) · without: ${Trends.fmt(e.without)} (n=${e.nWithout})", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Muted("Indicative only; many things change between visits.")
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = LocalGk.current.line)
        Muted("Treatments each visit", Modifier.padding(bottom = 6.dp))
        all.forEach { v ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                Text(v.d.ifBlank { "Today" }, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(70.dp))
                if (v.m.isEmpty()) Muted("none recorded")
                else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    v.m.forEach { m -> Pill(m, m == mod, {}, onColor = LocalGk.current.accent2, small = true, minWidth = 0) }
                }
            }
        }
    }
    val charts = Trends.charts(all, mod)
    BoxWithConstraints {
        if (maxWidth >= 720.dp) {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) { ChartCard(charts[0], mod) }
                    Column(Modifier.weight(1f)) { ChartCard(charts[1], mod) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) { ChartCard(charts[2], mod) }
                    Spacer(Modifier.weight(1f))
                }
            }
        } else charts.forEach { ChartCard(it, mod) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartCard(spec: ChartSpec, modName: String) {
    val gk = LocalGk.current
    SectionCard(spec.title) {
        LineChart(spec, modName)
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            spec.series.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(gk.chart.getValue(s.color))
                    Spacer(Modifier.width(4.dp))
                    Text(s.name + if (s.dashed) " (dashed)" else "", fontSize = 12.sp, color = gk.muted)
                }
            }
        }
    }
}

/** Line chart that draws itself in from left to right whenever its data changes. */
@Composable
fun LineChart(spec: ChartSpec, modName: String) {
    val gk = LocalGk.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val progress = remember { Animatable(0f) }
    LaunchedEffect(spec.series.map { it.values }) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(320f / 160f)) {
        val sc = size.width / 320f
        val w = 320f
        val h = 160f
        val p = 28f
        val n = spec.labels.size
        fun x(i: Int) = (p + i * (w - 2 * p) / maxOf(n - 1, 1)) * sc
        fun y(v: Float) = (h - 24 - (v - spec.min) * (h - 44) / (spec.max - spec.min)) * sc
        val small = with(density) { (10f * sc).toSp() }
        for (v in spec.min..spec.max) {
            drawLine(gk.line, Offset(p * sc, y(v.toFloat())), Offset((w - p) * sc, y(v.toFloat())), 1.dp.toPx())
            val t = measurer.measure("$v", TextStyle(fontSize = small, color = gk.muted))
            drawText(t, topLeft = Offset((p - 6) * sc - t.size.width, y(v.toFloat()) - t.size.height / 2f))
        }
        spec.labels.forEachIndexed { i, l ->
            val t = measurer.measure(l, TextStyle(fontSize = small, color = gk.muted))
            drawText(t, topLeft = Offset(x(i) - t.size.width / 2f, (h - 18) * sc))
        }
        spec.marks.forEachIndexed { i, on ->
            if (on) {
                drawLine(gk.accent2, Offset(x(i), 14 * sc), Offset(x(i), y(spec.min.toFloat())), 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * sc, 3 * sc)))
                val t = measurer.measure(modName, TextStyle(fontSize = with(density) { (9f * sc).toSp() }, color = gk.accent2, fontWeight = FontWeight.Bold))
                drawText(t, topLeft = Offset(x(i) - t.size.width / 2f, 0f))
            }
        }
        clipRect(right = size.width * progress.value) {
            spec.series.forEach { s ->
                val col = gk.chart.getValue(s.color)
                val pts = s.values.mapIndexedNotNull { i, v -> v?.let { Offset(x(i), y(it)) } }
                if (pts.size > 1) {
                    val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                    drawPath(path, col, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(6 * sc, 4 * sc)) else null))
                }
                pts.forEach { drawCircle(col, 3.5f * sc, it) }
            }
        }
        if (n == 0) {
            val t = measurer.measure("No visits yet", TextStyle(fontSize = small, color = textColor))
            drawText(t, topLeft = Offset(size.width / 2 - t.size.width / 2, size.height / 2))
        }
    }
}
