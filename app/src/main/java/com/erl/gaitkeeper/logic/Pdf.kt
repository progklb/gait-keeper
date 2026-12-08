package com.erl.gaitkeeper.logic

import android.graphics.Canvas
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
object PdfReport {
    private const val W = 595
    private const val H = 842
    private const val M = 48f

    enum class Kind { CLINICAL, OWNER }

    fun write(
        out: OutputStream, kind: Kind, text: String, patient: Patient, visitDate: String,
        brand: Brand, charts: List<ChartSpec>?,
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
        lines.forEach { l ->
            val s = l.trim()
            when {
                s.isEmpty() -> y += 6f
                heading.matches(s) -> sectionHeading(s, ::ensure, { c!! }, { y }, { y = it })
                else -> para(l, body)
            }
        }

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
