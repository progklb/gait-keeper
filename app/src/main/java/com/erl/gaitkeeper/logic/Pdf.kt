package com.erl.gaitkeeper.logic

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import com.erl.gaitkeeper.data.Brand
import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.data.Patient
import com.erl.gaitkeeper.data.Visit
import com.erl.gaitkeeper.ui.Erl
import com.erl.gaitkeeper.ui.PdfGk
import java.io.OutputStream
import java.time.LocalDate

/**
 * Native replacement for the prototype's print-to-PDF view: an A4 page with the practice
 * header, patient details, the (edited) report text and, for the clinical report, the trend
 * charts drawn in a fixed light palette.
 */
/** The lateral artwork plus today's palpation scores, for the left/right maps in both PDFs. */
class PalpMap(val art: Bitmap, val visit: Visit)

object PdfReport {
    private const val W = 595
    private const val H = 842
    private const val M = 48f

    enum class Kind { CLINICAL, OWNER }

    fun write(
        out: OutputStream, kind: Kind, text: String, patient: Patient, visitDate: String,
        brand: Brand, charts: List<ChartSpec>?, palp: PalpMap? = null,
    ) {
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        val cw = W - 2 * M

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            c = page!!.canvas
            y = M
        }
        fun ensure(h: Float) { if (y + h > H - M) newPage() }

        fun tp(size: Float, bold: Boolean = false, color: Int = 0xFF111111.toInt()) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        fun para(s: String, paint: TextPaint, after: Float = 2f) {
            val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, cw.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.15f).build()
            // split long paragraphs across pages line by line
            var line = 0
            while (line < layout.lineCount) {
                ensure((layout.getLineBottom(line) - layout.getLineTop(line)).toFloat())
                val top = layout.getLineTop(line)
                var last = line
                while (last + 1 < layout.lineCount && y + (layout.getLineBottom(last + 1) - top) <= H - M) last++
                c!!.save()
                c!!.translate(M, y)
                c!!.clipRect(0f, 0f, cw, (layout.getLineBottom(last) - top).toFloat())
                c!!.translate(0f, -top.toFloat())
                layout.draw(c)
                c!!.restore()
                y += layout.getLineBottom(last) - top
                line = last + 1
            }
            y += after
        }
        val grey = 0xFF555555.toInt()
        val teal = Erl.Teal.toArgb()

        newPage()
        // header
        if (brand.name.isNotBlank()) para(brand.name, tp(18f, true, teal), 0f)
        if (brand.contact.isNotBlank()) para(brand.contact, tp(10f, color = grey), 0f)
        y += 6f
        c!!.drawRect(M, y, W - M, y + 2f, Paint().apply { color = teal })
        y += 14f
        para(if (kind == Kind.OWNER) "Treatment summary" else "Physiotherapy report", tp(20f, true), 4f)
        val details = patient.details
        para(
            "Patient: ${patient.name}" + (if (details.isNotEmpty()) " · $details" else "") +
                (if (patient.owner.isNotBlank()) " · Owner: ${patient.owner}" else ""),
            tp(10.5f, color = grey), 0f,
        )
        para("Date: $visitDate ${LocalDate.now().year}", tp(10.5f, color = grey), 8f)

        var lines = text.split("\n")
        if (kind == Kind.CLINICAL && lines.firstOrNull()?.startsWith("PHYSIOTHERAPY REPORT") == true) lines = lines.drop(1)
        val heading = Regex("^[A-Z][A-Z /&-]{2,}$")
        val body = tp(11f)
        var mapDrawn = palp == null
        fun maps(withHeading: Boolean) {
            val p = palp ?: return
            val gap = 16f
            val mw = (cw - gap) / 2
            val mh = mw * 230f / 400f
            ensure(mh + 40f + if (withHeading) 40f else 0f)
            if (withHeading) sectionHeading(if (kind == Kind.OWNER) "TODAY’S MUSCLE MAP" else "PALPATION MAP", ::ensure, { c!! }, { y }, { y = it })
            listOf("L", "R").forEachIndexed { i, side -> drawLateral(c!!, p, side, M + i * (mw + gap), y, mw) }
            y += mh + 16f
            drawScoreKey(c!!, M, y)
            y += 14f
            mapDrawn = true
        }

        val small = tp(9f, color = grey)
        var section = ""
        lines.forEach { l ->
            val s = l.trim()
            when {
                s.isEmpty() -> y += 6f
                heading.matches(s) -> {
                    section = s
                    sectionHeading(s, ::ensure, { c!! }, { y }, { y = it })
                    if (!mapDrawn && kind == Kind.CLINICAL && s == "PALPATION") maps(false)
                }
                s.endsWith(":") && s.length < 60 -> para(l, tp(11f, true), 1f)
                section == "GRADING SCALES" -> para(l, small, 1f)
                else -> para(l, body)
            }
        }
        if (!mapDrawn) maps(true)

        if (kind == Kind.CLINICAL && charts != null) {
            sectionHeading("TRENDS", ::ensure, { c!! }, { y }, { y = it })
            charts.forEach { spec ->
                val chartW = minOf(cw, 380f)
                val ch = chartW * 160f / 320f + 46f
                ensure(ch)
                drawChart(c!!, spec, M, y, chartW)
                y += ch
            }
        }
        page?.let { doc.finishPage(it) }
        doc.writeTo(out)
        doc.close()
    }

    /** One side of the lateral map: the Left view mirrors the art, as in the app. */
    private fun drawLateral(c: Canvas, p: PalpMap, side: String, x0: Float, y0: Float, w: Float) {
        val sc = w / 400f
        val h = 230f * sc
        val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f; color = 0xFF111111.toInt(); typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        c.drawText("${Cfg.sideName(side)} side", x0, y0 + 8f, label)
        val top = y0 + 12f
        val ar = p.art.width.toFloat() / p.art.height
        val (dw, dh) = if (w / h > ar) h * ar to h else w to w / ar
        val dst = RectF(x0 + (w - dw) / 2, top + (h - dh) / 2, x0 + (w + dw) / 2, top + (h + dh) / 2)
        c.save()
        if (side == "L") c.scale(-1f, 1f, x0 + w / 2, top + h / 2)
        c.drawBitmap(p.art, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        c.restore()

        val fills = PdfGk.score.map { it.toArgb() }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.7f; color = 0xCC15262B.toInt() }
        val num = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; color = 0xFF15262B.toInt(); typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val r = maxOf(11f * sc, 5.5f)
        num.textSize = r * 1.1f
        Cfg.REG.forEach { reg ->
            val v = (p.visit.s["p_${reg.key}_$side"] ?: 0).coerceIn(0, 3)
            val cx = x0 + (if (side == "L") 400 - reg.x else reg.x) * sc
            val cy = top + reg.y * sc
            c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fills[v]; alpha = 210 })
            c.drawCircle(cx, cy, r, ring)
            c.drawText("$v", cx, cy + num.textSize * 0.36f, num)
        }
    }

    private fun drawScoreKey(c: Canvas, x0: Float, y: Float) {
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = 0xFF555555.toInt() }
        var x = x0
        Cfg.SCALE_NAMES.forEachIndexed { i, n ->
            c.drawCircle(x + 4f, y - 3f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PdfGk.score[i].toArgb() })
            c.drawCircle(x + 4f, y - 3f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.6f; color = 0xCC15262B.toInt() })
            val t = "$i $n"
            c.drawText(t, x + 11f, y, small)
            x += 11f + small.measureText(t) + 14f
        }
        c.drawText("Muscle tenderness score", x, y, small)
    }

    private fun sectionHeading(s: String, ensure: (Float) -> Unit, canvas: () -> Canvas, getY: () -> Float, setY: (Float) -> Unit) {
        ensure(40f)
        var y = getY() + 10f
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.5f; color = 0xFF111111.toInt(); letterSpacing = 0.06f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas().drawText(s, M, y + 10f, p)
        y += 14f
        canvas().drawLine(M, y, W - M, y, Paint().apply { color = 0xFFCCCCCC.toInt(); strokeWidth = 0.8f })
        setY(y + 6f)
    }

    private fun drawChart(c: Canvas, spec: ChartSpec, x0: Float, y0: Float, width: Float) {
        val sc = width / 320f
        val gk = PdfGk
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; typeface = Typeface.DEFAULT_BOLD; color = 0xFF111111.toInt() }
        c.drawText(spec.title, x0, y0 + 12f, title)
        val top = y0 + 18f
        val w = 320f; val h = 160f; val p = 28f
        val n = spec.labels.size
        fun x(i: Int) = x0 + (p + i * (w - 2 * p) / maxOf(n - 1, 1)) * sc
        fun y(v: Float) = top + (h - 24 - (v - spec.min) * (h - 44) / (spec.max - spec.min)) * sc
        val grid = Paint().apply { color = gk.line.toArgb(); strokeWidth = 0.8f }
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = 0xFF555555.toInt() }
        for (v in spec.min..spec.max) {
            c.drawLine(x0 + p * sc, y(v.toFloat()), x0 + (w - p) * sc, y(v.toFloat()), grid)
            small.textAlign = Paint.Align.RIGHT
            c.drawText("$v", x0 + (p - 6) * sc, y(v.toFloat()) + 3f, small)
        }
        small.textAlign = Paint.Align.CENTER
        spec.labels.forEachIndexed { i, l -> c.drawText(l, x(i), top + (h - 8) * sc, small) }
        spec.series.forEach { s ->
            val col = gk.chart.getValue(s.color).toArgb()
            val pts = s.values.mapIndexedNotNull { i, v -> v?.let { x(i) to y(it) } }
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = col; style = Paint.Style.STROKE; strokeWidth = 2f
                if (s.dashed) pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
            }
            if (pts.size > 1) c.drawPath(Path().apply { moveTo(pts[0].first, pts[0].second); pts.drop(1).forEach { lineTo(it.first, it.second) } }, stroke)
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col }
            pts.forEach { c.drawCircle(it.first, it.second, 3f, dot) }
        }
        // legend
        var lx = x0
        val ly = top + h * sc + 10f
        small.textAlign = Paint.Align.LEFT
        spec.series.forEach { s ->
            c.drawRect(lx, ly - 7f, lx + 8f, ly + 1f, Paint().apply { color = gk.chart.getValue(s.color).toArgb() })
            val label = s.name + if (s.dashed) " (dashed)" else ""
            c.drawText(label, lx + 11f, ly, small)
            lx += 11f + small.measureText(label) + 12f
        }
    }

    fun chartsFor(saved: List<Visit>, cur: Visit): List<ChartSpec>? =
        if (saved.isEmpty()) null else Trends.charts(saved + cur, "")
}
