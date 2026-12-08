package com.erl.gaitkeeper.logic

import com.erl.gaitkeeper.data.Visit

/** Which palette slot a series uses: primary, secondary (warm) or the third (violet). */
enum class SeriesColor { PRIMARY, SECONDARY, TERTIARY }

data class ChartSeries(val name: String, val color: SeriesColor, val dashed: Boolean, val values: List<Float?>)

data class ChartSpec(
    val title: String,
    val min: Int,
    val max: Int,
    val labels: List<String>,
    val series: List<ChartSeries>,
    /** Per visit: was the selected modality used? Drawn as a dashed marker. */
    val marks: List<Boolean>,
)

data class ModalityEffect(val name: String, val with: Double?, val nWith: Int, val without: Double?, val nWithout: Int)

object Trends {
    private fun a(o: Visit, k: String) = (o.s[k] ?: 0).toFloat()

    /** Pace-split circle line: only visits where that rein was scored at the given pace. */
    private fun paced(k: String, pace: String): (Visit) -> Float? =
        { o -> if (o.pc[k] == pace && o.s[k] != null) o.s[k]!!.toFloat() else null }

    fun charts(all: List<Visit>, modality: String): List<ChartSpec> {
        val labels = all.map { it.d }
        val marks = all.map { modality.isNotEmpty() && modality in it.m }
        fun series(name: String, c: SeriesColor, dashed: Boolean = false, f: (Visit) -> Float?) =
            ChartSeries(name, c, dashed, all.map(f))
        return listOf(
            ChartSpec(
                "Lameness (AAEP 0–5)", 0, 5, labels, listOf(
                    series("Trot straight", SeriesColor.PRIMARY) { a(it, "trotS") },
                    series("Circle L (trot)", SeriesColor.SECONDARY, f = paced("lungeL", "trot")),
                    series("Circle L (walk)", SeriesColor.SECONDARY, true, paced("lungeL", "walk")),
                    series("Circle R (trot)", SeriesColor.TERTIARY, f = paced("lungeR", "trot")),
                    series("Circle R (walk)", SeriesColor.TERTIARY, true, paced("lungeR", "walk")),
                ), marks,
            ),
            ChartSpec(
                "Back muscle tension (thoracic + lumbar, 0–3)", 0, 3, labels, listOf(
                    series("Left", SeriesColor.PRIMARY) { (a(it, "p_thoracic_L") + a(it, "p_lumbar_L")) / 2 },
                    series("Right", SeriesColor.SECONDARY) { (a(it, "p_thoracic_R") + a(it, "p_lumbar_R")) / 2 },
                ), marks,
            ),
            ChartSpec(
                "Cervical flexion (1 shoulder · 2 girth · 3 flank)", 1, 3, labels, listOf(
                    // 0 means "not scored" on this 1-3 scale, so leave a gap instead of a dip below the axis
                    series("Left", SeriesColor.PRIMARY) { it.s["cervL"]?.takeIf { v -> v > 0 }?.toFloat() },
                    series("Right", SeriesColor.SECONDARY) { it.s["cervR"]?.takeIf { v -> v > 0 }?.toFloat() },
                ), marks,
            ),
        )
    }

    /** "Did it help": average change by the next visit after visits with vs without the modality. */
    fun effects(all: List<Visit>, modality: String): List<ModalityEffect> {
        fun calc(name: String, f: (Visit) -> Double): ModalityEffect {
            val with = mutableListOf<Double>()
            val without = mutableListOf<Double>()
            for (i in 0 until all.size - 1) {
                val d = f(all[i + 1]) - f(all[i])
                if (modality in all[i].m) with += d else without += d
            }
            return ModalityEffect(name, with.average().takeIf { with.isNotEmpty() }, with.size, without.average().takeIf { without.isNotEmpty() }, without.size)
        }
        fun s(o: Visit, k: String) = (o.s[k] ?: 0).toDouble()
        return listOf(
            calc("Trot lameness") { s(it, "trotS") },
            calc("Back muscle tension") { (s(it, "p_thoracic_L") + s(it, "p_thoracic_R") + s(it, "p_lumbar_L") + s(it, "p_lumbar_R")) / 4 },
        )
    }

    fun fmt(x: Double?) = when {
        x == null -> "n/a"
        x > 0 -> "+" + String.format(java.util.Locale.UK, "%.1f", x)
        else -> String.format(java.util.Locale.UK, "%.1f", x)
    }
}
