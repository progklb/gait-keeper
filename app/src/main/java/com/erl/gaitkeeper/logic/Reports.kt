package com.erl.gaitkeeper.logic

import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.data.Patient
import com.erl.gaitkeeper.data.Visit
import com.erl.gaitkeeper.data.recheckLabel
import kotlin.math.abs
import kotlin.math.max

/** Everything report generation needs: the patient, saved visits, the previous visit and today's. */
data class VisitContext(
    val patient: Patient?,
    val saved: List<Visit>,
    val prev: Visit,
    val cur: Visit,
    /** The visit was on an earlier day, so reports give its date instead of saying "today". */
    val late: Boolean = false,
) {
    val today get() = if (late) "" else " today"
    val isFirst get() = saved.isEmpty()
}

/** Pronouns for the owner summary (the prototype always said "she"). */
data class Pronouns(val subj: String, val poss: String, val plural: Boolean) {
    val subjCap get() = subj.replaceFirstChar { it.uppercase() }
    val possCap get() = poss.replaceFirstChar { it.uppercase() }
    val obj get() = when (subj) { "she" -> "her"; "he" -> "him"; else -> "them" }
    fun v(singular: String, pluralForm: String) = if (plural) pluralForm else singular

    companion object {
        val SHE = Pronouns("she", "her", false)
        val HE = Pronouns("he", "his", false)
        val THEY = Pronouns("they", "their", true)

        fun of(p: Patient?): Pronouns {
            val sex = p?.sex?.lowercase().orEmpty()
            when (sex) {
                "mare", "filly" -> return SHE
                "gelding", "stallion", "colt" -> return HE
            }
            val words = p?.breed?.lowercase()?.split(Regex("[^a-z]+")).orEmpty()
            return when {
                words.any { it in setOf("mare", "filly") } -> SHE
                words.any { it in setOf("gelding", "stallion", "colt") } -> HE
                else -> THEY
            }
        }
    }
}

/** Bilateral / concomitant / multilimb classification of a gait row. */
data class Pattern(val g: Int, val cls: String, val term: String, val where: String)

fun pattern(cur: Visit, k: String): Pattern? {
    val set = linkedSetOf<String>()
    var g = cur.s[k] ?: 0
    if (g > 0) Cfg.LIMB_KEYS.forEach { l -> if (cur.on("$k|$l")) set += l }
    cur.x[k].orEmpty().forEach { e ->
        val es = e.s ?: 0
        if (e.l.isNotEmpty() && es > 0) { set += e.l; g = max(g, es) }
    }
    val n = set.size
    if (n < 2) return null
    val f = set.count { it[1] == 'F' }
    val h = n - f
    return Pattern(
        g = g,
        cls = if (n >= 3) "multilimb" else if (f == 2 || h == 2) "bilateral" else "concomitant",
        term = if (g >= 3) "unevenness" else "stiffness",
        where = when {
            n >= 3 -> "affecting $n limbs"
            f == 2 -> "in both front legs"
            h == 2 -> "in both hind legs"
            else -> "in a front and a hind leg"
        },
    )
}

/** Which way the hindquarter drifts on a gait row: "left", "right" or "" when not given. */
fun driftSide(cur: Visit, row: String): String = cur.pc["$row|drift"].orEmpty()

/** Leg findings shown for a gait row: dishing only for forelimbs, hock wobble only for hindlimbs. Rein back has its own list. */
fun gaitFindings(cur: Visit, k: String): List<String> {
    val row = Cfg.GR.first { it.key == k }
    val base = row.obs ?: Cfg.LIMB_OBS
    if (k == "rein") return base
    val f = listOf("LF", "RF").any { cur.on("$k|$it") }
    val h = listOf("LH", "RH").any { cur.on("$k|$it") }
    return base + (if (f || !h) listOf("dishing") else emptyList()) + (if (h || !f) listOf("hock wobble") else emptyList())
}

fun extraFindings(k: String, limb: String): List<String> {
    val row = Cfg.GR.first { it.key == k }
    val base = row.obs ?: Cfg.LIMB_OBS
    if (k == "rein") return base
    val fore = limb.length == 2 && limb[1] == 'F'
    val hind = limb.length == 2 && limb[1] == 'H'
    return base + (if (fore || limb.isEmpty()) listOf("dishing") else emptyList()) + (if (hind || limb.isEmpty()) listOf("hock wobble") else emptyList())
}

private fun oxford(a: List<String>): String {
    val l = a.take(5)
    return if (l.size > 1) l.dropLast(1).joinToString(", ") + " and " + l.last() else l.firstOrNull().orEmpty()
}

object Reports {

    // ------------------------------------------------------------------ clinical report

    /**
     * Condensed clinical report for vets: key findings first, then one line per gait row
     * that showed something, and palpation / ROM grouped onto a few lines.
     */
    /**
     * A quick physio summary of [p]'s most recent visit, for the patients list: its date, then the
     * recent updates, key findings, treatment and plan sections of the physio report. Empty with no visits.
     */
    fun lastVisitSummary(p: Patient): List<Pair<String, List<String>>> {
        val last = p.visits.lastOrNull() ?: return emptyList()
        val earlier = p.visits.dropLast(1)
        val text = clinical(VisitContext(p, earlier, earlier.lastOrNull() ?: Visit(), last, late = true))
        val want = mapOf("RECENT UPDATES" to "Recent updates", "KEY FINDINGS" to "Key findings", "TREATMENT" to "Treatment", "PLAN" to "Plan")
        val out = mutableListOf<Pair<String, List<String>>>()
        var cur: MutableList<String>? = null
        for (line in text.lines()) {
            val t = line.trim()
            if (t.isEmpty()) { cur = null; continue }
            val title = want[t]
            if (title != null) { cur = mutableListOf<String>().also { out += title to it }; continue }
            if (t == t.uppercase() && t.any { it.isLetter() } && !t.startsWith("-")) { cur = null; continue }
            cur?.let { if (!t.startsWith("[")) it += t.removePrefix("- ") }
        }
        return out.filter { it.second.isNotEmpty() }
    }

    fun clinical(ctx: VisitContext): String {
        val cur = ctx.cur
        val c = cur.s
        val p = ctx.prev.s
        val first = ctx.isFirst
        val out = mutableListOf<String>()
        fun was(k: String, v: Int): String { val pv = p[k] ?: 0; return if (!first && v != pv) " (was $pv)" else "" }
        fun tagged(list: List<String>, k: String) = list.filter { cur.on("$k|$it") }.let { if (it.isEmpty()) "" else " [${it.joinToString(", ")}]" }

        out += "PHYSIOTHERAPY REPORT – ${ctx.patient?.name.orEmpty()}, ${cur.d}\n"
        if (!first) {
            val on = ctx.prev.d.let { if (it.isBlank()) "" else " ($it)" }
            out += "Comparison with the previous visit$on: where a score has changed, the previous score follows in brackets. " +
                "For example, “2/3 (was 1)” means 2 out of 3 at this visit and 1 out of 3 at the previous visit. " +
                "Higher scores are more severe. L = left, R = right.\n"
        }
        out += "Grading scales are listed at the end of this report."

        /** Lower-case a label for mid-sentence use, keeping acronyms and vertebra codes (TMJ, C3-4). */
        fun lcl(label: String) = label.split(" ").joinToString(" ") { w -> if (w.any { it.isDigit() } || (w.length > 1 && w == w.uppercase())) w else w.lowercase() }

        /**
         * One finding for a left/right pair: "Bilateral caudal trapezius reactivity L>R (2/3, 1/3)",
         * "Left gluteals reactivity 1/3", with findings tags and the change since last visit.
         */
        fun pairFinding(label: String, term: String, lk: String, rk: String, tags: List<String>, leftName: String = "Left", rightName: String = "Right"): String? {
            val l = c[lk] ?: 0; val r = c[rk] ?: 0
            val tl = tags.filter { cur.on("$lk|$it") }; val tr = tags.filter { cur.on("$rk|$it") }
            if (l == 0 && r == 0 && tl.isEmpty() && tr.isEmpty()) return null
            val name = lcl(label)
            val core = when {
                l > 0 && r > 0 -> "Bilateral $name $term" + when {
                    l == r -> " ($l/3)"
                    l > r -> " L>R ($l/3, $r/3)"
                    else -> " R>L ($r/3, $l/3)"
                }
                l > 0 -> "$leftName $name $term $l/3"
                r > 0 -> "$rightName $name $term $r/3"
                tl.isNotEmpty() && tr.isNotEmpty() -> "Bilateral $name"
                tl.isNotEmpty() -> "$leftName $name"
                else -> "$rightName $name"
            }
            val pl = p[lk] ?: 0; val pr = p[rk] ?: 0
            val chg = if (!first && (pl != l || pr != r)) " (was L$pl R$pr)" else ""
            val tg = when {
                tl.isEmpty() && tr.isEmpty() -> ""
                tl == tr -> " [${tl.joinToString(", ")}]"
                else -> " [" + listOfNotNull(
                    tl.takeIf { it.isNotEmpty() }?.let { "L: ${it.joinToString(", ")}" },
                    tr.takeIf { it.isNotEmpty() }?.let { "R: ${it.joinToString(", ")}" },
                ).joinToString("; ") + "]"
            }
            return core + chg + tg
        }
        fun centreFinding(label: String, term: String, k: String, tags: List<String>): String? {
            val v = c[k] ?: 0
            val t = tags.filter { cur.on("$k|$it") }
            if (v == 0 && t.isEmpty()) return null
            return "$label" + (if (v > 0) " $term $v/3" else "") + was(k, v) + if (t.isNotEmpty()) " [${t.joinToString(", ")}]" else ""
        }
        // every palpation finding, grouped as the report lists them; the Int is the highest score
        fun lateralF() = Cfg.REG.mapNotNull { r -> pairFinding(r.label, "reactivity", "p_${r.key}_L", "p_${r.key}_R", Cfg.TAGS)?.let { it to maxOf(c["p_${r.key}_L"] ?: 0, c["p_${r.key}_R"] ?: 0) } }
        fun dorsalF() = Cfg.EPAX.mapNotNull { r ->
            val tags = r.tags ?: Cfg.DTAGS
            val f = if (r.bilateral) pairFinding(r.long, "reduced mobility", "p_e_${r.id}_L", "p_e_${r.id}_R", tags)
            else centreFinding(r.long, "reduced mobility", "p_e_${r.id}_C", tags)
            f?.let { it to r.sides.maxOf { sd -> c["p_e_${r.id}_$sd"] ?: 0 } }
        }
        /** Muscle tone per left/right pair: raised tone graded 1–4 (4 = extreme), low tone named. */
        fun toneF(): List<String> {
            val pairs = Cfg.REG.map { it.label to "p_${it.key}" }
            return pairs.mapNotNull { (label, base) ->
                val lk = "tn_${base}_L"; val rk = "tn_${base}_R"
                val l = c[lk] ?: 0; val r = c[rk] ?: 0
                if (l == 0 && r == 0) return@mapNotNull null
                val name = lcl(label)
                val tm = Cfg.TONE_MAX
                val parts = mutableListOf<String>()
                when {
                    l > 0 && r > 0 -> parts += "Bilateral $name increased tone" + when {
                        l == r -> " ($l/$tm)"; l > r -> " L>R ($l/$tm, $r/$tm)"; else -> " R>L ($r/$tm, $l/$tm)"
                    }
                    l > 0 -> parts += "Left $name increased tone $l/$tm"
                    r > 0 -> parts += "Right $name increased tone $r/$tm"
                }
                when {
                    l < 0 && r < 0 -> parts += "Bilateral $name reduced tone"
                    l < 0 -> parts += "Left $name reduced tone"
                    r < 0 -> parts += "Right $name reduced tone"
                }
                val pl = p[lk] ?: 0; val pr = p[rk] ?: 0
                parts.joinToString("; ") + if (!first && (pl != l || pr != r)) " (was L$pl R$pr)" else ""
            }
        }
        fun tendonF() = listOf("F" to "fore", "H" to "hind").flatMap { (end, word) ->
            Cfg.TS.mapNotNull { s ->
                pairFinding("$word ${s.short}", "pain on palpation", "p_t_L${end}_${s.key}", "p_t_R${end}_${s.key}", Cfg.tloc(s.key) + Cfg.TTAGS)
                    ?.let { it to maxOf(c["p_t_L${end}_${s.key}"] ?: 0, c["p_t_R${end}_${s.key}"] ?: 0) }
            }
        }

        // ---- key findings
        val key = mutableListOf<String>()
        // the physio's own starred key findings come first
        if (cur.kf.isNotEmpty()) key += "- ★ Physio's key findings: ${cur.kf.map(::keyLabel).distinct().joinToString("; ")}."
        val tot = { o: Map<String, Int> -> listOf("walk", "trotS", "lungeL", "lungeR").sumOf { o[it] ?: 0 } }
        if (!first) {
            val a = tot(p); val b = tot(c)
            key += "- Overall lameness " + (if (b < a) "improved" else if (b > a) "worse" else "unchanged") + " since last visit (total $a → $b)."
        }
        for (g in Cfg.GR) {
            val sv = c[g.key] ?: continue
            if (sv < 2) continue
            val limbs = Cfg.LIMB_KEYS.filter { cur.on("${g.key}|$it") }
            key += "- ${g.label}: $sv/5" + (if (limbs.isNotEmpty()) " ${limbs.joinToString("/")}" else "") +
                (pattern(cur, g.key)?.let { " (${it.cls} ${it.term})" } ?: "") + "."
        }
        val sorePalp = (lateralF() + dorsalF()).filter { it.second >= 2 }.map { it.first.substringBefore(" [") }
        if (sorePalp.isNotEmpty()) key += "- Palpation (2/3 or more): ${sorePalp.joinToString("; ")}."
        val tendons = tendonF().filter { it.second >= 1 }.map { it.first.substringBefore(" [") }
        jointF(cur).let { if (it.isNotEmpty()) key += "- Joints: ${it.joinToString("; ")}." }
        if (tendons.isNotEmpty()) key += "- Tendon/ligament: ${tendons.joinToString("; ")}."
        out += ""
        if (cur.ru.isNotBlank()) out += "RECENT UPDATES\n" + cur.ru.trim() + "\n"
        out += "KEY FINDINGS"
        out += if (key.isEmpty()) listOf("- No significant findings.") else key

        // ---- gait
        out += ""
        out += "GAIT"
        val sound = mutableListOf<String>()
        for (g in Cfg.GR) {
            val limbs = Cfg.LIMB_KEYS.filter { cur.on("${g.key}|$it") }
            val obs = ((g.obs ?: Cfg.OBS) + listOf("dishing", "hock wobble")).filter { cur.on("${g.key}|$it") }
                .map { o -> if (o == "drifting" && driftSide(cur, g.key).isNotEmpty()) "drifting (hindquarter to the ${driftSide(cur, g.key)})" else o }
            val extras = cur.x[g.key].orEmpty().filter { e -> e.l.isNotEmpty() && (e.s != null || e.f.any { it.value }) }.map { e ->
                val f = e.f.filterValues { it }.keys
                "${e.l}${if (e.s != null) " ${e.s}/5" else ""}" + if (f.isNotEmpty()) " (${f.joinToString(", ")})" else ""
            }
            // findings are reported even when the row wasn't graded
            val sv = c[g.key] ?: if (obs.isEmpty() && extras.isEmpty()) continue else null
            val pv = p[g.key]
            val change = if (!first && pv != null && sv != null) {
                if (sv < pv) " (improved from $pv/5)" else if (sv > pv) " (worse from $pv/5)" else " (unchanged)"
            } else ""
            if (sv == 0 && limbs.isEmpty() && obs.isEmpty() && extras.isEmpty()) {
                sound += g.label.replaceFirstChar { it.lowercase() } + change.takeIf { it.contains("improved") }.orEmpty()
                continue
            }
            val pace = cur.pc[g.key].orEmpty()
            val sb = StringBuilder("- ${g.label}${if (pace.isNotEmpty()) " ($pace)" else ""}: ${if (sv != null) "$sv/5" else "not graded"}")
            if (limbs.isNotEmpty()) sb.append(" ${limbs.joinToString("/")}")
            sb.append(change)
            if (obs.isNotEmpty()) sb.append("; findings: ${obs.joinToString(", ")}")
            if (extras.isNotEmpty()) sb.append("; also ${extras.joinToString(", ")}")
            pattern(cur, g.key)?.let { sb.append(" (${it.cls} ${it.term})") }
            out += "$sb."
        }
        if (sound.isNotEmpty()) out += "- Sound: ${sound.joinToString(", ")}."

        // ---- palpation
        out += ""
        out += "PALPATION"
        var any = false
        val muscle = lateralF()
        if (muscle.isNotEmpty()) { any = true; out += "- ${muscle.joinToString("; ") { it.first }}." }
        val tone = toneF()
        if (tone.isNotEmpty()) { any = true; out += "- Tone: ${tone.joinToString("; ")}." }
        val notes = listOf("L", "R").flatMap { sd ->
            Cfg.REG.filter { it.key in Cfg.NOTE_REGIONS }.mapNotNull { r ->
                cur.mn["p_${r.key}_$sd"]?.trim()?.ifEmpty { null }?.let { "${Cfg.sideName(sd)} ${lcl(r.label)}: $it" }
            }
        }
        if (notes.isNotEmpty()) { any = true; out += "- Muscles specified: ${notes.joinToString("; ")}." }
        listOf("Dorsal" to dorsalF(), "Tendons / ligaments" to tendonF()).forEach { (group, list) ->
            if (list.isNotEmpty()) { any = true; out += "- $group: ${list.joinToString("; ") { it.first }}." }
        }
        jointF(cur).let { if (it.isNotEmpty()) { any = true; out += "- Joints: ${it.joinToString("; ")}." } }
        if (!any) out += "- No findings."

        // ---- range of motion
        out += ""
        out += "RANGE OF MOTION"
        val rom = mutableListOf<String>()
        val cl = cerv(c["cervL"]); val cr = cerv(c["cervR"])
        if (cl != null || cr != null) {
            val pl = cerv(p["cervL"]); val pr = cerv(p["cervR"])
            rom += "- Cervical flexion, nose reaches: left ${cl ?: "n/a"}, right ${cr ?: "n/a"}" +
                (if (!first && (pl != cl || pr != cr)) " (was left ${pl ?: "n/a"}, right ${pr ?: "n/a"})" else "") + "."
        }
        Cfg.JOINTS.forEach { j ->
            val a = c[j.key + "L"] ?: 0
            val b = c[j.key + "R"] ?: 0
            val e = listOf("L", "R").flatMap { x -> Cfg.ENDF_ALL.filter { cur.on("${j.key}$x|$it") }.map { "$x $it" } }
            if (a == 0 && b == 0 && e.isEmpty()) return@forEach
            val core = when {
                a > 0 && b > 0 -> "${j.label} reduced range bilaterally" + when {
                    a == b -> " ($a/3)"
                    a > b -> " L>R ($a/3, $b/3)"
                    else -> " R>L ($b/3, $a/3)"
                }
                a > 0 -> "Left ${lcl(j.label)} reduced range $a/3"
                b > 0 -> "Right ${lcl(j.label)} reduced range $b/3"
                else -> j.label
            }
            val pa = p[j.key + "L"] ?: 0; val pb = p[j.key + "R"] ?: 0
            rom += "- $core" + (if (!first && (pa != a || pb != b)) " (was L$pa R$pb)" else "") +
                (if (e.isNotEmpty()) " [${if (j.key in Cfg.BACK_MOVES) "" else "end-feel "}${e.joinToString(", ")}]" else "") + "."
        }
        Cfg.RJ.filter { it.key in Cfg.RJ_MID }.forEach { j ->
            val k = j.key + "C"
            val v = c[k] ?: 0
            val e = Cfg.ENDF_ALL.filter { cur.on("$k|$it") }
            if (v > 0 || e.isNotEmpty()) {
                val pv = p[k] ?: 0
                rom += "- ${j.label}" + (if (v > 0) " reduced $v/3" else "") + (if (!first && pv != v) " (was $pv)" else "") +
                    (if (e.isNotEmpty()) " [${if (j.key in Cfg.BACK_MOVES) "" else "end-feel "}${e.joinToString(", ")}]" else "") + "."
            }
        }
        out += if (rom.isEmpty()) listOf("- Nothing of note.") else rom

        // ---- conformation
        val conf = mutableListOf<String>()
        for (r in Cfg.CF) {
            val sides = if (r.bilateral) listOf("") else listOf("L", "R")
            for (sd in sides) {
                val t = r.tags.filter { cur.on("cf_${r.id}$sd|$it") }
                if (t.isNotEmpty()) conf += "${if (r.bilateral) r.label else Cfg.sideName(sd) + " " + r.label.lowercase()}: ${t.joinToString(", ")}"
            }
        }
        for (h in Cfg.HOOVES) for (sd in listOf("L", "R")) {
            val t = Cfg.HOOF_FT.filter { cur.on("cf_${h.id}$sd|$it") }
            if (t.isNotEmpty()) conf += "${Cfg.sideName(sd)} ${h.label.lowercase()}: ${t.joinToString(", ")}"
        }
        if (conf.isNotEmpty() || cur.cn.isNotBlank()) {
            out += ""; out += "CONFORMATION"
            if (conf.isNotEmpty()) out += "- ${conf.joinToString("; ")}."
            if (cur.cn.isNotBlank()) out += "- Notes: " + cur.cn.trim()
        }

        out += ""
        out += "TREATMENT"
        out += if (cur.m.isNotEmpty()) "- " + cur.m.joinToString(", ") + "." else "- None recorded."
        if (cur.n.isNotBlank()) out += "- Notes: " + cur.n.trim()
        out += ""
        out += "PLAN"
        cur.pl.forEach { out += "- " + cur.planLine(it) }
        recheckLabel(cur.rc).takeIf { it.isNotEmpty() }?.let { out += "- Re-check: $it" }
        if (cur.pl.isEmpty() && cur.rc.isBlank()) out += "[Add home exercises and re-check date]"
        out += ""
        out += "GRADING SCALES"
        out += "- Gait (AAEP 0–5): 0 sound; 1 hard to see, not consistent; 2 hard to see at walk or straight-line trot, consistent under some conditions; 3 consistent at trot; 4 obvious at walk; 5 minimal weight bearing or unable to move."
        out += "- Palpation reactivity (0–3): 0 none; 1 mild; 2 moderate; 3 marked."
        out += "- Muscle tone: increased tone 1 mild, 2 moderate, 3 marked, 4 extreme tension; reduced tone noted where found."
        out += "- Dorsal spinal mobilisation (0–3): 0 moves freely; 1 mild; 2 moderate; 3 marked resistance or pain."
        out += "- Tendon / ligament pain on palpation (0–3): 0 none; 1 mild; 2 moderate; 3 marked."
        out += "- Joint mobilisation, reduced range (0–3): 0 full range; 1 mild; 2 moderate; 3 marked."
        out += "- Cervical lateral flexion: how far the nose reaches (shoulder, girth or flank)."
        out += "- L>R / R>L: the worse side first, scores given in that order."
        return out.joinToString("\n")
    }

    private fun cerv(v: Int?): String? = v?.let { Cfg.CERV.getOrNull(it)?.takeIf { s -> s.isNotEmpty() } }

    // ------------------------------------------------------------------ owner summary

    private val SEV = listOf("sound", "barely noticeable", "mild", "moderate", "obvious", "severe")
    private val LN = mapOf("LF" to "left front leg", "RF" to "right front leg", "LH" to "left hind leg", "RH" to "right hind leg")
    private val OF = mapOf(
        "head nod" to "a head nod", "hip hike" to "a hip that lifts higher on one side",
        "short stride" to "a shorter stride", "toe drag" to "some toe dragging",
        "plaiting" to "plaiting (placing one foot in front of the other)",
        "drifting" to "a tendency to drift the hindquarter",
        "wide hoof placement" to "hooves placed wider apart than usual",
        "dishing" to "some dishing of the front foot", "hock wobble" to "a wobble at the hock",
        "high head carriage" to "a high head carriage", "low head carriage" to "a low head carriage",
        "holds back rigid" to "a tendency to hold the back rigid",
        "resists" to "some resistance", "hollows back" to "hollowing of the back",
        "drags hoof" to "some hoof dragging", "uneven steps" to "uneven steps",
    )
    /**
     * Short stride tied to the legs it was ticked with: "a shorter stride in the left hind leg", or
     * "stiffness through the hindquarters" when both hind (or both front) legs have it.
     */
    private fun shortStride(cur: Visit, row: String): String {
        val legs = (if (cur.on("$row|short stride")) Cfg.LIMB_KEYS.filter { cur.on("$row|$it") } else emptyList()) +
            cur.x[row].orEmpty().filter { it.l.isNotEmpty() && it.f["short stride"] == true }.map { it.l }
        val set = legs.toSet()
        val pairs = listOfNotNull(
            "forequarters".takeIf { "LF" in set && "RF" in set },
            "hindquarters".takeIf { "LH" in set && "RH" in set },
        )
        val single = Cfg.LIMB_KEYS.filter { it in set && !(it.endsWith("F") && "forequarters" in pairs) && !(it.endsWith("H") && "hindquarters" in pairs) }
        val parts = listOfNotNull(
            pairs.takeIf { it.isNotEmpty() }?.let { "stiffness through the " + it.joinToString(" and ") },
            single.takeIf { it.isNotEmpty() }?.let { "a shorter stride in the ${legs(it)}" },
        )
        return if (parts.isEmpty()) "a shorter stride" else parts.joinToString(" and ")
    }

    private val CD = mapOf(
        "walk" to "at walk", "trotS" to "at trot", "lungeL" to "on the left circle",
        "lungeR" to "on the right circle", "rein" to "when backing up", "ridden" to "when ridden",
    )
    private val MF = mapOf(
        "PEMF" to "pulsed electromagnetic field therapy (PEMF)", "Tape" to "kinesiology taping",
        "Manual Therapy" to "hands-on manual therapy", "Cupping" to "cupping",
        "Shockwave" to "shockwave therapy", "Laser" to "laser therapy",
        "TENS" to "TENS (gentle electrical nerve stimulation)", "Equissage" to "Equissage massage",
    )

    /** Labelled list of every palpation key the owner summary talks about. */
    fun palpationAreas(): List<Pair<String, String>> {
        val all = mutableListOf<Pair<String, String>>()
        Cfg.REG.forEach { r -> listOf("L", "R").forEach { s -> all += "p_${r.key}_$s" to "${Cfg.sideName(s)} ${r.label.lowercase()}" } }
        Cfg.EPAX.forEach { r -> r.sides.forEach { s -> all += "p_e_${r.id}_$s" to ((if (s == "C") "" else Cfg.sideName(s) + " ") + r.long.lowercase()) } }
        return all
    }

    // Owner-friendly body areas for every palpation key. Several muscles share one area.
    private val AREA = mapOf(
        "tmj" to "jaw", "mandible" to "jaw",
        "uneck" to "neck", "mneck" to "neck", "lneck" to "neck",
        "newreg" to "shoulder", "withers" to "shoulder", "shoulder" to "shoulder",
        "lats" to "behind the shoulder", "thoracic" to "withers",
        "thor3" to "back", "lumbar" to "back", "hipflex" to "flank",
        "gluteal" to "hindquarters", "hamstring" to "hindquarters", "hamstringD" to "hindquarters", "tail" to "tail",
        // dorsal (spine mobilisation) map
        "e_c12" to "neck", "e_c34" to "neck", "e_c56" to "neck", "e_wi" to "withers",
        "e_t1" to "back", "e_t2" to "back", "e_lu" to "back", "e_lu2" to "back",
        "e_tc" to "pelvis", "e_ts" to "pelvis", "e_si" to "pelvis",
        // ventral map
        "h_pec" to "girth area", "h_rec" to "girth area", "h_obl" to "abdominals", "h_ilp" to "abdominals",
        "h_add" to "inner thigh muscles",
        "h_pecA" to "girth area", "h_pecD" to "girth area", "h_abd" to "abdominals",
    )
    private val AREA_ORDER = listOf(
        "jaw", "neck", "shoulder", "behind the shoulder", "withers", "back", "flank", "girth area",
        "abdominals", "pelvis", "hindquarters", "inner thigh muscles", "tail",
    )
    private val JOINT_NAME = mapOf(
        "fetF" to "front fetlock", "fetH" to "hind fetlock", "carpus" to "knee", "shoulder" to "shoulder joint",
        "hip" to "hip", "stifle" to "stifle", "hock" to "hock", "latflex" to "back", "jaw" to "jaw", "tmj" to "jaw joint",
    )

    /**
     * Which owner-summary bullet a starred key finding belongs to, e.g. "gait:trotS", "back", "neck",
     * "area:hindquarters", "joint:hock", "tendons". Null when it has no owner bullet.
     */
    fun ownerBucket(k: String): String? {
        if (Cfg.GR.any { it.key == k }) return "gait:$k"
        if (k.startsWith("p_t_")) return "tendons"
        if (k.startsWith("pj_")) return "joint:" + k.removePrefix("pj_").substringBeforeLast("_")
        fun area(a: String?) = when (a) { null -> null; "withers", "back" -> "back"; "neck" -> "neck"; else -> "area:$a" }
        if (k.startsWith("p_e_")) return area(AREA["e_" + k.removePrefix("p_e_").substringBeforeLast("_")])
        if (k.startsWith("p_")) {
            val reg = k.removePrefix("p_").substringBeforeLast("_")
            return area(AREA[reg] ?: Cfg.REG.firstOrNull { it.key == reg }?.label?.lowercase())
        }
        return when (val j = k.dropLast(1)) {
            "latflex", "thlift", "pelflex" -> "back"
            "cerv" -> "neck"
            else -> if (Cfg.RJ.any { it.key == j }) "joint:$j" else null
        }
    }

    /** Clinical name of a starred key finding, e.g. "Left caudal trapezius", "Right hock (ROM)". */
    fun keyLabel(k: String): String {
        fun side(sd: String) = when (sd) { "L" -> "Left "; "R" -> "Right "; else -> "" }
        Cfg.GR.firstOrNull { it.key == k }?.let { return it.label }
        if (k.startsWith("p_t_")) {
            val limb = k.removePrefix("p_t_").substringBefore("_")
            val st = Cfg.TS.firstOrNull { k.endsWith("_${it.key}") }
            return "${Cfg.LIMBS.firstOrNull { it.key == limb }?.label ?: limb} ${st?.short ?: k}"
        }
        if (k.startsWith("pj_")) {
            val j = Cfg.PJ.firstOrNull { it.key == k.removePrefix("pj_").substringBeforeLast("_") }
            return side(k.takeLast(1)) + (j?.label?.lowercase() ?: k) + " (joint palpation)"
        }
        if (k.startsWith("p_e_")) {
            val r = Cfg.EPAX.firstOrNull { it.id == k.removePrefix("p_e_").substringBeforeLast("_") }
            return side(k.takeLast(1)) + (r?.long ?: k) + " (mobilisation)"
        }
        if (k.startsWith("p_")) {
            val r = Cfg.REG.firstOrNull { it.key == k.removePrefix("p_").substringBeforeLast("_") }
            return side(k.takeLast(1)) + (r?.label?.let(::lowerName) ?: k)
        }
        val j = Cfg.RJ.firstOrNull { it.key == k.dropLast(1) } ?: return k
        return side(k.takeLast(1)) + (if (k.endsWith("C")) j.label else j.label.replaceFirstChar { it.lowercase() }) + " (ROM)"
    }

    /** "Caudal Trapezius" -> "caudal trapezius", keeping codes like SDFT or T9 as written. */
    private fun lowerName(label: String) = label.split(" ").joinToString(" ") { w -> if (w.any { it.isDigit() } || (w.length > 1 && w == w.uppercase())) w else w.lowercase() }

    private fun jointTags(v: Visit, key: String, side: String) =
        Cfg.PJ.first { it.key == key }.tags.filter { v.on("pj_${key}_$side|$it") }

    /** Joint palpation findings, e.g. "Left hock: effusion, heat". */
    private fun jointF(v: Visit): List<String> = Cfg.PJ.flatMap { j ->
        listOf("L", "R").mapNotNull { sd ->
            jointTags(v, j.key, sd).takeIf { it.isNotEmpty() }?.let { "${Cfg.sideName(sd)} ${j.label.lowercase()}: ${it.joinToString(", ")}" }
        }
    }

    /** Joint findings in the owner's words. */
    private val JOINT_FINDING = mapOf(
        "effusion" to "joint swelling", "reactive to palpation" to "sore to touch", "heat" to "warmth",
        "soft tissue swelling" to "swelling around the joint", "bony enlargement" to "firm, bony swelling",
        "crepitus" to "a crunchy feeling on movement", "cut/wound" to "a cut or wound",
        "carpal sheath effusion" to "swelling of the tendon sheath", "patella catching" to "the kneecap catching",
        "patellar ligament thickening" to "a thickened ligament", "annular ligament thickening" to "a thickened ligament",
        "thoroughpin" to "a soft swelling above the hock (thoroughpin)", "capped hock" to "swelling on the point of the hock (capped hock)",
        "curb" to "swelling at the back of the hock (curb)", "windgalls" to "soft swellings (windgalls)",
    )

    /** Owner wording for tone +4, Kirsty's top grade: extreme tension. */
    private const val EXTREME_TONE = "extremely tight"

    /** ", more stiffness to the left" (or tenderness) when one side is graded at least one higher; "" otherwise. */
    private fun moreTo(l: Int, r: Int, what: String) = if (l > 0 && r > 0 && l != r) ", more $what to the ${if (l > r) "left" else "right"}" else ""

    /** Parts of the back for the owner: muscles (left/right) and spinal segments (central) in each. */
    private class BackPart(val name: String, val muscles: List<String>, val spine: List<String>)
    private val BACK_PARTS = listOf(
        BackPart("withers", listOf("thoracic"), listOf("wi")),
        BackPart("mid back", listOf("thor3"), listOf("t1", "t2")),
        BackPart("lower back", listOf("lumbar"), listOf("lu", "lu2")),
    )
    private val NECK_PARTS = listOf(
        BackPart("upper neck", listOf("uneck"), listOf("c12")),
        BackPart("mid neck", listOf("mneck"), listOf("c34")),
        BackPart("lower neck", listOf("lneck"), listOf("c56")),
    )

    /** Score keys of spinal segment [id]: left and right, or the centre. */
    private fun spineKeys(id: String) = Cfg.EPAX.first { it.id == id }.sides.map { "p_e_${id}_$it" }
    private fun partKeys(parts: List<BackPart>) = parts.flatMap { bp -> bp.muscles.flatMap { listOf("p_${it}_L", "p_${it}_R") } + bp.spine.flatMap(::spineKeys) }

    /**
     * One phrase per part with anything recorded, e.g. "stiff and tender toward the left mid back, tight on the left".
     * Tender = muscle score, stiff = spinal mobility score; the side comes from both.
     */
    private fun partPhrases(cur: Visit, parts: List<BackPart>, withSpine: Boolean = true): List<String> {
        val c = cur.s
        fun v(k: String) = c[k] ?: 0
        fun sides(set: Set<String>, word: String) = when { set.size == 2 -> "$word both sides"; "L" in set -> "$word on the left"; "R" in set -> "$word on the right"; else -> null }
        return parts.mapNotNull { bp ->
            val spine = if (withSpine) bp.spine.flatMap(::spineKeys) else emptyList()
            fun side(sd: String) = maxOf(bp.muscles.maxOf { v("p_${it}_$sd") }, spine.filter { it.endsWith("_$sd") }.maxOfOrNull(::v) ?: 0)
            val l = side("L"); val r = side("R")
            val stiff = spine.any { v(it) > 0 }
            val sore = bp.muscles.any { v("p_${it}_L") > 0 || v("p_${it}_R") > 0 }
            val tone = bp.muscles.flatMap { m -> listOf("L", "R").map { sd -> sd to v("tn_p_${m}_$sd") } }
            // tone +4 (extreme) is named on its own: "extremely tight on the left"
            val extreme = tone.filter { it.second >= Cfg.TONE_MAX }.map { it.first }.toSet()
            val tight = tone.filter { it.second > 0 }.map { it.first }.toSet() - extreme; val slack = tone.filter { it.second < 0 }.map { it.first }.toSet()
            if (!stiff && !sore && tight.isEmpty() && slack.isEmpty() && extreme.isEmpty()) return@mapNotNull null
            // tone on the same side(s) as the tenderness joins it: "tender and tight on both sides of the mid back"
            val tenderSides = setOfNotNull("L".takeIf { l > 0 }, "R".takeIf { r > 0 })
            val toneWith = when {
                !sore -> null
                extreme.isNotEmpty() -> EXTREME_TONE.takeIf { tight.isEmpty() && extreme == tenderSides }
                tight.isNotEmpty() && tight == tenderSides -> "tight"; slack.isNotEmpty() && slack == tenderSides -> "low in tone"; else -> null }
            val what = listOfNotNull("stiff".takeIf { stiff }, "tender".takeIf { sore }, toneWith).let {
                if (it.size > 2) it.dropLast(1).joinToString(", ") + " and " + it.last() else it.joinToString(" and ")
            }
            val where = when {
                l > 0 && r > 0 && l == r -> "on both sides of the ${bp.name}"
                l > 0 && r > 0 -> "on both sides of the ${bp.name}" + moreTo(l, r, if (sore) "tenderness" else "stiffness")
                l > 0 || r > 0 -> "toward the ${if (l > r) "left" else "right"} ${bp.name}"
                what.isNotEmpty() -> "through the ${bp.name}"
                else -> "in the ${bp.name}"
            }
            val toneWords = listOfNotNull(
                sides(extreme, EXTREME_TONE).takeIf { toneWith != EXTREME_TONE },
                sides(tight, "tight").takeIf { toneWith != "tight" }, sides(slack, "low tone").takeIf { toneWith != "low in tone" },
            ).joinToString(", ")
            listOfNotNull(what.ifEmpty { toneWords.ifEmpty { null } }, where).joinToString(" ") +
                if (what.isNotEmpty() && toneWords.isNotEmpty()) ", $toneWords" else ""
        }
    }

    /** Neck in one owner bullet, part by part (upper, mid, lower), with the neck bend when given. Null when nothing recorded. */
    private fun neckBullet(cur: Visit, prev: Visit, first: Boolean, bend: String?): String? {
        // tenderness and tone from the muscles; stiffness from mobilising each segment (ROM), e.g.
        // "stiff when mobilising the upper and mid neck to the left"
        fun v(k: String) = cur.s[k] ?: 0
        val bySide = linkedMapOf<String, MutableList<String>>()
        NECK_PARTS.forEach { bp ->
            val lg = bp.spine.maxOf { v("p_e_${it}_L") }; val rg = bp.spine.maxOf { v("p_e_${it}_R") }
            val l = lg > 0; val r = rg > 0
            val way = when { l && r -> "bilaterally" + moreTo(lg, rg, "stiffness"); l -> "to the left"; r -> "to the right"; else -> return@forEach }
            bySide.getOrPut(way) { mutableListOf() } += bp.name.removeSuffix(" neck")
        }
        val mobilising = bySide.entries.map { (way, names) -> "the ${oxford(names)} neck $way" }
        // pain/discomfort ticked on a neck level (spine from above): "uncomfortable when mobilising the upper neck to the left"
        val painSide = linkedMapOf<String, MutableList<String>>()
        NECK_PARTS.forEach { bp ->
            val l = bp.spine.any { cur.on("p_e_${it}_L|${Cfg.SPINE_PAIN}") }; val r = bp.spine.any { cur.on("p_e_${it}_R|${Cfg.SPINE_PAIN}") }
            val way = when { l && r -> "on both sides"; l -> "to the left"; r -> "to the right"; else -> return@forEach }
            painSide.getOrPut(way) { mutableListOf() } += bp.name.removeSuffix(" neck")
        }
        val painful = painSide.entries.map { (way, names) -> "the ${oxford(names)} neck $way" }
        val parts = partPhrases(cur, NECK_PARTS, withSpine = false) +
            listOfNotNull(mobilising.takeIf { it.isNotEmpty() }?.let { "stiff when mobilising ${oxford(it)}" }) +
            listOfNotNull(painful.takeIf { it.isNotEmpty() }?.let { "uncomfortable when mobilising ${oxford(it)}" })
        if (parts.isEmpty()) return null
        val keys = partKeys(NECK_PARTS)
        fun total(m: Map<String, Int>) = keys.sumOf { m[it] ?: 0 }
        val change = if (first) "" else total(cur.s).compareTo(total(prev.s)).let { if (it < 0) " (better than last time)" else if (it > 0) " (worse than last time)" else "" }
        return "• Neck: ${parts.joinToString("; ")}$change." + (bend?.let { " Bending: $it." } ?: "")
    }

    private val BACK_MOVE_KEYS = listOf("latflexL", "latflexR", "thliftC", "pelflexC")

    /**
     * Everything about the back in one owner bullet, part by part (withers, mid back, lower back), then the
     * back movements, e.g. "• Back: tender on both sides of the withers; stiff and tender toward the left
     * mid back, tight on the left. Reduced: back lift (resistant) and bending to the left."
     * Null when nothing about the back was recorded.
     */
    private fun backBullet(cur: Visit, prev: Visit, first: Boolean): String? {
        val c = cur.s
        fun v(k: String) = c[k] ?: 0
        fun tags(k: String) = Cfg.BACK_F.filter { cur.on("$k|$it") }
        fun sides(set: Set<String>, word: String) = when { set.size == 2 -> "$word both sides"; "L" in set -> "$word on the left"; "R" in set -> "$word on the right"; else -> null }

        // tenderness and tone from the muscles; stiffness from mobilising the spine (ROM), e.g. "stiff on mobilisation of the mid back"
        val mobilised = BACK_PARTS.filter { bp -> bp.spine.flatMap(::spineKeys).any { v(it) > 0 } }.map { it.name }
        // pain/discomfort ticked on a back level (spine from above); joins the stiffness when it's the same parts:
        // "stiff and uncomfortable on mobilisation of the mid back"
        val painful = BACK_PARTS.filter { bp -> bp.spine.flatMap(::spineKeys).any { cur.on("$it|${Cfg.SPINE_PAIN}") } }.map { it.name }
        val both = mobilised.filter { it in painful }
        val mobParts = listOfNotNull(
            both.takeIf { it.isNotEmpty() }?.let { "stiff and uncomfortable on mobilisation of the ${oxford(it)}" },
            (mobilised - both.toSet()).takeIf { it.isNotEmpty() }?.let { "stiff on mobilisation of the ${oxford(it)}" },
            (painful - both.toSet()).takeIf { it.isNotEmpty() }?.let { "uncomfortable on mobilisation of the ${oxford(it)}" },
        )
        val parts = partPhrases(cur, BACK_PARTS, withSpine = false) + mobParts

        fun withTags(name: String, k: String) = name + tags(k).let { if (it.isEmpty()) "" else " (${it.joinToString(", ")})" }
        fun moved(k: String) = v(k) > 0 || tags(k).isNotEmpty()
        val reduced = listOfNotNull(
            withTags("back lift", "thliftC").takeIf { moved("thliftC") },
            *(if (moved("latflexL") && moved("latflexR"))
                arrayOf("bending to both sides" + (tags("latflexL") + tags("latflexR")).distinct().let { if (it.isEmpty()) "" else " (${it.joinToString(", ")})" } +
                    moreTo(v("latflexL"), v("latflexR"), "stiffness"))
            else arrayOf(
                withTags("bending to the left", "latflexL").takeIf { moved("latflexL") },
                withTags("bending to the right", "latflexR").takeIf { moved("latflexR") },
            )),
            withTags("pelvic flexion", "pelflexC").takeIf { moved("pelflexC") },
        )
        if (parts.isEmpty() && reduced.isEmpty()) return null

        // change since last visit, over every back score
        val allKeys = partKeys(BACK_PARTS) + BACK_MOVE_KEYS
        fun total(m: Map<String, Int>) = allKeys.sumOf { m[it] ?: 0 }
        val change = if (first) "" else total(c).compareTo(total(prev.s)).let { if (it < 0) " (better than last time)" else if (it > 0) " (worse than last time)" else "" }

        val main = if (parts.isEmpty()) "stiff" else parts.joinToString("; ")
        return "• Back: $main$change." + (if (reduced.isEmpty()) "" else " Reduced: ${oxford(reduced)}.")
    }

    /** Every palpation key with its owner area and side (L, R or C). */
    private fun areaKeys(): List<Triple<String, String, String>> {
        val all = mutableListOf<Triple<String, String, String>>()
        Cfg.REG.forEach { r -> listOf("L", "R").forEach { s -> all += Triple("p_${r.key}_$s", AREA[r.key] ?: r.label.lowercase(), s) } }
        Cfg.EPAX.forEach { r -> r.sides.forEach { s -> all += Triple("p_e_${r.id}_$s", AREA["e_${r.id}"] ?: r.short.lowercase(), s) } }
        return all
    }

    /**
     * One plain sentence for the top of the owner report: how the horse is doing overall, then the main
     * area of stiffness (joints, back mobility) and of tenderness (muscles), e.g.
     * "Bella is doing pretty well and has improved since last time, with some stiffness mainly in her left hock."
     */
    fun overallLine(ctx: VisitContext, name: String, pr: Pronouns): String {
        val c = ctx.cur.s; val p = ctx.prev.s
        fun v(m: Map<String, Int>, k: String) = m[k] ?: 0
        fun sideWord(l: Int, r: Int) = when { l > 0 && r > 0 -> ""; l > 0 -> "left "; r > 0 -> "right "; else -> "" }
        // muscles (tenderness) and spinal mobility / joints (stiffness)
        val muscle = areaKeys().filter { it.first.startsWith("p_") && !it.first.startsWith("p_e_") }
        val spine = areaKeys().filter { it.first.startsWith("p_e_") }
        data class Top(val score: Int, val what: String)
        fun topArea(keys: List<Triple<String, String, String>>, m: Map<String, Int>): Top? =
            keys.groupBy { it.second }.map { (area, ks) ->
                val l = ks.filter { it.third == "L" }.maxOfOrNull { v(m, it.first) } ?: 0
                val r = ks.filter { it.third == "R" }.maxOfOrNull { v(m, it.first) } ?: 0
                val cc = ks.filter { it.third == "C" }.maxOfOrNull { v(m, it.first) } ?: 0
                Top(maxOf(l, r, cc), if (cc > 0) area else sideWord(l, r) + area)
            }.filter { it.score > 0 }.maxByOrNull { it.score }
        val joints = Cfg.JOINTS.map { j ->
            val l = v(c, j.key + "L"); val r = v(c, j.key + "R")
            Top(maxOf(l, r), sideWord(l, r) + (JOINT_NAME[j.key] ?: j.label.lowercase()))
        } + listOf("thliftC" to "back lift", "pelflexC" to "pelvic flexion").map { (k, n) -> Top(v(c, k), n) }
        val stiff = (joints + listOfNotNull(topArea(spine, c))).filter { it.score > 0 }.maxByOrNull { it.score }
        val sore = topArea(muscle, c)
        val gaitKeys = listOf("walk", "trotS", "lungeL", "lungeR")
        // joint findings have no grade: one counts as mild, two or more in a joint as moderate
        val jointTop = Cfg.PJ.map { j ->
            val l = jointTags(ctx.cur, j.key, "L").size; val r = jointTags(ctx.cur, j.key, "R").size
            Top(maxOf(l, r), sideWord(l, r) + JOINT_NAME.getValue(j.key))
        }.filter { it.score > 0 }.maxByOrNull { it.score }
        fun jointCount(v: Visit) = Cfg.PJ.sumOf { j -> listOf("L", "R").sumOf { jointTags(v, j.key, it).size } }
        val gaitMax = gaitKeys.maxOf { v(c, it) }

        fun total(m: Map<String, Int>) = areaKeys().sumOf { v(m, it.first) } + gaitKeys.sumOf { v(m, it) } +
            Cfg.JOINTS.sumOf { v(m, it.key + "L") + v(m, it.key + "R") } + v(m, "thliftC") + v(m, "pelflexC")
        val change = if (ctx.isFirst) 0 else (total(c) + jointCount(ctx.cur)).compareTo(total(p) + jointCount(ctx.prev))
        val worst = maxOf(stiff?.score ?: 0, sore?.score ?: 0, minOf(2, jointTop?.score ?: 0), when { gaitMax >= 5 -> 3; gaitMax >= 3 -> 2; gaitMax >= 1 -> 1; else -> 0 })
        val verb = pr.v("is", "are"); val has = pr.v("has", "have")
        val how = when {
            worst == 0 -> return "$name $verb looking really well${ctx.today}, with nothing of concern found."
            change < 0 -> "$name $verb doing pretty well and $has improved since last time"
            worst <= 1 -> "$name $verb doing pretty well${ctx.today}"
            worst == 2 && change <= 0 -> "$name $verb doing okay${ctx.today}"
            change > 0 -> "$name $has a little more going on than last time"
            else -> "$name $has a few areas that need some attention${ctx.today}"
        }
        val parts = listOfNotNull(
            stiff?.let { "some stiffness mainly in ${pr.poss} ${it.what}" },
            sore?.let { "some tenderness mainly around ${pr.poss} ${it.what}" },
            jointTop?.let { "some changes felt around ${pr.poss} ${it.what}" },
        )
        return how + (if (parts.isEmpty()) "" else ", with " + oxford(parts)) + "."
    }

    /** Owner wording for a gait grade: 1–2 stiffness, 3–4 lameness, 5 overt lameness. */
    fun gaitTerm(g: Int) = when { g >= 5 -> "overt lameness"; g >= 3 -> "lameness"; g == 2 -> "stiffness"; g == 1 -> "mild asymmetry"; else -> "" }

    private val GAIT_NAME = mapOf(
        "walk" to "Walk", "trotS" to "Trot in a straight line", "lungeL" to "Circle on the left rein",
        "lungeR" to "Circle on the right rein", "rein" to "Rein back", "ridden" to "Ridden",
    )

    private fun legs(keys: List<String>): String {
        val names = keys.map { LN.getValue(it).removeSuffix(" leg") }
        return oxford(names) + if (names.size > 1) " legs" else " leg"
    }

    /**
     * A friendly note to the owner: a conversational opening, then movement and muscles as short
     * bullet points in plain words. Never mentions conformation or machine settings.
     */
    fun ownerSummary(ctx: VisitContext): String {
        val cur = ctx.cur
        val c = cur.s
        val p = ctx.prev.s
        val first = ctx.isFirst
        val pr = Pronouns.of(ctx.patient)
        fun v(k: String) = c[k] ?: 0
        fun pv(k: String) = p[k] ?: 0
        val name = ctx.patient?.name ?: "your horse"
        val ownerFirst = ctx.patient?.owner?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotEmpty() }

        val tot = { o: Map<String, Int> -> listOf("walk", "trotS", "lungeL", "lungeR").sumOf { o[it] ?: 0 } }
        val gd = if (first) 0 else tot(c) - tot(p)
        val lead = when {
            gd < 0 -> "${pr.possCap} movement is looking better than at the last visit."
            gd > 0 -> "${pr.possCap} movement is a little less comfortable than last time, so we’ll keep a close eye on it."
            first -> ""
            else -> "${pr.possCap} movement is much the same as last time."
        }
        val out = mutableListOf(
            "Hi ${ownerFirst ?: "there"},",
            "Thanks for having me out to see $name${ctx.today}.",
        )
        // "In short" carries the overall picture and every change since last time; filled in once the bullets are built
        val shortAt = out.size
        out += ""
        // recent updates, as one line
        cur.ru.trim().replace(Regex("\\s+"), " ").let { ru -> if (ru.isNotEmpty()) out += "Recent updates: " + ru + if (ru.last() in ".!?") "" else "." }

        // ---- movement bullets
        // each owner bullet keeps the bucket it belongs to, so starred key findings can lead the summary
        val gait = mutableListOf<Pair<String?, String>>()
        val sound = mutableListOf<String>()
        for (g in Cfg.GR) {
            val main = c[g.key] ?: 0
            val byTerm = linkedMapOf<String, MutableList<String>>()
            val mainLimbs = Cfg.LIMB_KEYS.filter { cur.on("${g.key}|$it") }
            if (main > 0) {
                if (mainLimbs.isEmpty()) byTerm.getOrPut(gaitTerm(main)) { mutableListOf() }
                else mainLimbs.forEach { byTerm.getOrPut(gaitTerm(main)) { mutableListOf() } += it }
            }
            cur.x[g.key].orEmpty().filter { it.l.isNotEmpty() && (it.s ?: 0) > 0 }.forEach { e ->
                val l = byTerm.getOrPut(gaitTerm(e.s!!)) { mutableListOf() }
                if (e.l !in l) l += e.l
            }
            val label = GAIT_NAME[g.key] ?: g.label
            val seen = mutableListOf<String>()
            (((g.obs ?: Cfg.OBS) + listOf("dishing", "hock wobble")).filter { cur.on("${g.key}|$it") } +
                cur.x[g.key].orEmpty().flatMap { e -> e.f.filterValues { it }.keys }).forEach { o ->
                val m = when (o) {
                    "short stride" -> shortStride(cur, g.key)
                    "drifting" -> "${pr.obj} tending to drift the hindquarter" + driftSide(cur, g.key).let { if (it.isEmpty()) "" else " to the $it" }
                    else -> OF[o] ?: o
                }
                if (m !in seen) seen += m
            }
            if (byTerm.isEmpty() && seen.isNotEmpty()) {
                gait += "gait:${g.key}" to "• $label: I noticed ${oxford(seen)}."
                continue
            }
            if (byTerm.isEmpty()) {
                if (c[g.key] == null) continue
                // grade 0 is sound: only worth telling the owner when it was graded higher last visit
                val before = maxOf(p[g.key] ?: 0, ctx.prev.x[g.key].orEmpty().maxOfOrNull { it.s ?: 0 } ?: 0)
                if (!first && before > 0) sound += label.lowercase()
                continue
            }
            val pace = cur.pc[g.key].orEmpty().let { if (it.isNotEmpty()) " (at $it)" else "" }
            val what = byTerm.entries.joinToString("; ") { (t, l) -> if (l.isEmpty()) t else "$t in the ${legs(l)}" }
            gait += "gait:${g.key}" to "• $label$pace: $what" + (if (seen.isNotEmpty()) ", with ${oxford(seen)}" else "") + "."
        }
        if (sound.isNotEmpty()) gait += null to "• Now sound: ${oxford(sound)} (improved since last time)."
        // the gait section is added once the key findings are known (see below)
        val gaitAt = out.size

        // ---- muscle bullets, grouped into plain body areas
        // neck bend (1 shoulder, 2 girth, 3 flank; 0 not recorded): mentioned unless it reaches the flank both ways
        val cvL = c["cervL"] ?: 0
        val cvR = c["cervR"] ?: 0
        fun neckWord(g: Int) = if (g == 1) "restricted" else "slightly restricted"
        val neckBend = when {
            cvL != 0 && cvR != 0 && cvL != cvR ->
                if (cvL > cvR) "struggles more to the right than the left" else "struggles more to the left than the right"
            cvL in 1..2 && cvL == cvR -> "${neckWord(cvL)} on both sides"
            cvL in 1..2 && cvR == 0 -> "${neckWord(cvL)} on the left"
            cvR in 1..2 && cvL == 0 -> "${neckWord(cvR)} on the right"
            else -> null
        }
        var neckInBullet = false
        val keys = areaKeys()
        val muscles = mutableListOf<Pair<String?, String>>()
        val settled = mutableListOf<String>()
        for (area in AREA_ORDER + keys.map { it.second }.distinct().filter { it !in AREA_ORDER }) {
            if (area == "withers") continue  // part of the Back bullet
            if (area == "neck") {
                neckBullet(cur, ctx.prev, first, neckBend)?.let { muscles += "neck" to it; neckInBullet = true }
                    ?: run { if (!first && neckBullet(ctx.prev, ctx.prev, true, null) != null) settled += area }
                continue
            }
            if (area == "back") {
                backBullet(cur, ctx.prev, first)?.let { muscles += "back" to it }
                    ?: run { if (!first && backBullet(ctx.prev, ctx.prev, true) != null) settled += area }
                continue
            }
            val ks = keys.filter { it.second == area }
            if (ks.isEmpty()) continue
            fun mx(side: String, f: (String) -> Int) = ks.filter { it.third == side }.maxOfOrNull { f(it.first) } ?: 0
            val l = mx("L", ::v); val r = mx("R", ::v); val cc = mx("C", ::v)
            val now = maxOf(l, r, cc)
            val before = ks.maxOf { pv(it.first) }
            val label = area.replaceFirstChar { it.uppercase() }
            // tone: raised = "tight", low = "low tone"
            fun tn(side: String) = ks.filter { it.third == side }.map { c["tn_" + it.first] ?: 0 }
            val tl = tn("L"); val tr = tn("R")
            // tone +4 (extreme) is named on its own: "extremely tight on the left"
            val extL = tl.any { it >= Cfg.TONE_MAX }; val extR = tr.any { it >= Cfg.TONE_MAX }
            val tightL = !extL && tl.any { it > 0 }; val tightR = !extR && tr.any { it > 0 }
            val lowL = tl.any { it < 0 }; val lowR = tr.any { it < 0 }
            fun sides(a: Boolean, b: Boolean, word: String) = when {
                a && b -> "$word both sides"; a -> "$word on the left"; b -> "$word on the right"; else -> null
            }
            val toneAll = listOfNotNull(sides(extL, extR, EXTREME_TONE), sides(tightL, tightR, "tight"), sides(lowL, lowR, "low tone"))
            if (now == 0 && toneAll.isEmpty()) { if (!first && before > 0) settled += area; continue }
            // tone on the same side(s) as the tenderness joins it: "tender and tight on both sides"
            val joinTone = when {
                l == 0 && r == 0 -> null
                extL || extR -> EXTREME_TONE.takeIf { !tightL && !tightR && extL == (l > 0) && extR == (r > 0) }
                tightL == (l > 0) && tightR == (r > 0) -> "tight"
                lowL == (l > 0) && lowR == (r > 0) -> "low in tone"
                else -> null
            }
            val tender = if (joinTone == null) "tender" else "tender and $joinTone"
            val where = if (now == 0) null else when {
                l > 0 && r > 0 -> "$tender on both sides" + moreTo(l, r, "tenderness")
                l > 0 -> "$tender on the left"
                r > 0 -> "$tender on the right"
                else -> "tender"
            }
            val change = if (first || now == 0) "" else if (now < before) " (better than last time)" else if (now > before) " (worse than last time)" else ""
            val tone = listOfNotNull(
                sides(extL, extR, EXTREME_TONE).takeIf { joinTone != EXTREME_TONE || now == 0 },
                sides(tightL, tightR, "tight").takeIf { joinTone != "tight" || now == 0 },
                sides(lowL, lowR, "low tone").takeIf { joinTone != "low in tone" || now == 0 },
            )
            muscles += "area:$area" to "• $label: " + (listOfNotNull(where?.let { it + change }) + tone).joinToString("; ") + "."
        }
        val pelvic = mutableListOf<String>()
        Cfg.EPAX.filter { it.tags != null }.forEach { r ->
            r.sides.forEach { sd ->
                val t = r.tags!!.filter { cur.on("p_e_${r.id}_$sd|$it") }
                if (t.isNotEmpty()) pelvic += "${if (sd == "C") "" else Cfg.sideName(sd).lowercase() + " "}${r.short.lowercase()} (${t.joinToString(", ")})"
            }
        }
        if (pelvic.isNotEmpty()) muscles += "area:pelvis" to "• Pelvis: I noted the ${oxford(pelvic)}."
        if (muscles.isEmpty()) muscles += null to "• No muscle tenderness${ctx.today}, which is lovely to see."
        out[shortAt] = "In short: " + listOfNotNull(
            overallLine(ctx, name, pr),
            lead.ifEmpty { null },
            settled.takeIf { it.isNotEmpty() }?.let { "${pr.possCap} ${oxford(it)} ${if (it.size > 1) "have" else "has"} settled since last time." },
        ).joinToString(" ")

        // ---- joints: palpation findings and range of motion (1–2 stiffness, 3 reduced flexion) in one bullet per joint,
        // e.g. "• Right hind fetlock: swelling around the joint and stiffness."
        val joints = mutableListOf<Pair<String?, String>>()
        fun romWord(g: Int) = if (g >= 3) "reduced flexion" else "stiffness"
        fun words(t: List<String>) = t.map { JOINT_FINDING[it] ?: it }.distinct().let { w -> if (w.size > 1) w.dropLast(1).joinToString(", ") + " and " + w.last() else w[0] }
        Cfg.JOINTS.forEach { j ->
            if (j.key == "latflex") return@forEach  // sideways bending is in the Back bullet
            val name = JOINT_NAME[j.key] ?: j.label.lowercase()
            val palp = Cfg.PJ.any { it.key == j.key }
            val pl = if (palp) jointTags(cur, j.key, "L") else emptyList()
            val pr = if (palp) jointTags(cur, j.key, "R") else emptyList()
            val l = v(j.key + "L"); val r = v(j.key + "R")
            if (pl.isEmpty() && pr.isEmpty() && l == 0 && r == 0) return@forEach
            val left = pl.isNotEmpty() || l > 0; val right = pr.isNotEmpty() || r > 0
            if (left != right) {
                // one side only: name it in the heading, everything in one sentence
                val (t, g, sd) = if (left) Triple(pl, l, "Left") else Triple(pr, r, "Right")
                val what = listOfNotNull(romWord(g).takeIf { g > 0 }, t.takeIf { it.isNotEmpty() }?.let(::words))
                joints += "joint:${j.key}" to "• $sd $name: ${what.joinToString(" and ")}."
                return@forEach
            }
            val parts = mutableListOf<String>()
            when {
                l > 0 && r > 0 && romWord(l) == romWord(r) -> parts += "${romWord(l)} on both sides" + moreTo(l, r, "stiffness")
                else -> {
                    if (l > 0) parts += "${romWord(l)} on the left"
                    if (r > 0) parts += "${romWord(r)} on the right"
                }
            }
            when {
                pl.isNotEmpty() && pl == pr -> parts += "${words(pl)} on both sides"
                else -> {
                    if (pl.isNotEmpty()) parts += "${words(pl)} on the left"
                    if (pr.isNotEmpty()) parts += "${words(pr)} on the right"
                }
            }
            joints += "joint:${j.key}" to "• ${name.replaceFirstChar { it.uppercase() }}: ${parts.joinToString("; ")}."
        }
        if (!neckInBullet) neckBend?.let { joints += "neck" to "• Neck bend: $it." }

        // ---- key findings: the bullets holding anything the physio starred move up to their own section,
        // so they lead the summary and aren't repeated further down
        val keyB = cur.kf.mapNotNull(::ownerBucket).toSet()
        fun isKey(b: Pair<String?, String>) = b.first != null && b.first in keyB
        val keyLines = (gait + muscles + joints).filter(::isKey).map { it.second }.toMutableList()
        val palp = (muscles + joints).filterNot(::isKey).map { it.second }
        val gaitLeft = gait.filterNot(::isKey).map { it.second }
        val section = mutableListOf<String>()
        if (gaitLeft.isNotEmpty()) section += "Gait assessment:\n" + gaitLeft.joinToString("\n")
        if (palp.isNotEmpty()) section += "Palpation assessment:\n" + palp.joinToString("\n")
        out.addAll(gaitAt, section)
        val keyAt = gaitAt

        // ---- tendons stay conversational
        val tend = Cfg.LIMBS.flatMap { l -> Cfg.TS.map { s -> "p_t_${l.key}_${s.key}" to "${l.label.lowercase()} ${s.short}" } }
        val tn = tend.filter { v(it.first) >= 1 }
        val tb = tend.filter { v(it.first) >= 2 }
        if (tn.isNotEmpty()) {
            val advice = if (tb.isNotEmpty()) " As it’s more than mild, it would be worth asking your vet to check it (possibly with a scan) if it doesn’t settle." else " It’s only mild, so we’ll just keep an eye on it."
            if ("tendons" in keyB) keyLines += "• Tendons: some sensitivity in the ${oxford(tn.map { it.second })}.$advice"
            else out += "I also picked up some sensitivity in the ${oxford(tn.map { it.second })}.$advice"
        }
        if (keyLines.isNotEmpty()) out.add(keyAt, "Key findings:\n" + keyLines.joinToString("\n"))

        if (cur.m.isNotEmpty()) {
            val mm = cur.m.map { MF[it] ?: it }
            out += "For treatment${ctx.today} I used ${if (mm.size > 1) mm.dropLast(1).joinToString(", ") + " and " + mm.last() else mm[0]}."
        }

        val rcl = recheckLabel(cur.rc)
        if (cur.pl.isEmpty() && rcl.isEmpty()) out += "Advice going forward: [add home exercises, rest or work advice and re-check date]"
        else {
            val nx = mutableListOf("Advice going forward:")
            cur.pl.forEach { nx += "• " + cur.planLine(it) }
            if (rcl.isNotEmpty()) nx += "I’d like to see $name again around $rcl."
            out += nx.joinToString("\n")
        }
        out += "Any questions at all, just give me a shout."
        return out.joinToString("\n\n")
    }
}
