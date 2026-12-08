package com.erl.gaitkeeper.logic

import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.data.Patient
import com.erl.gaitkeeper.data.Visit
import kotlin.math.abs
import kotlin.math.max

/** Everything report generation needs: the patient, saved visits, the previous visit and today's. */
data class VisitContext(
    val patient: Patient?,
    val saved: List<Visit>,
    val prev: Visit,
    val cur: Visit,
) {
    val isFirst get() = saved.isEmpty()
}

/** Pronouns for the owner summary (the prototype always said "she"). */
data class Pronouns(val subj: String, val poss: String, val plural: Boolean) {
    val subjCap get() = subj.replaceFirstChar { it.uppercase() }
    val possCap get() = poss.replaceFirstChar { it.uppercase() }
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

/** Observation chips shown for a gait row: dishing only for forelimbs, hock wobble only for hindlimbs. */
fun gaitFindings(cur: Visit, k: String): List<String> {
    val row = Cfg.GR.first { it.key == k }
    val base = row.obs ?: Cfg.OBS
    if (k == "rein") return base
    val f = listOf("LF", "RF").any { cur.on("$k|$it") }
    val h = listOf("LH", "RH").any { cur.on("$k|$it") }
    return base + (if (f || !h) listOf("dishing") else emptyList()) + (if (h || !f) listOf("hock wobble") else emptyList())
}

fun extraFindings(k: String, limb: String): List<String> {
    val row = Cfg.GR.first { it.key == k }
    val base = row.obs ?: Cfg.OBS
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

    fun clinical(ctx: VisitContext): String {
        val cur = ctx.cur
        val c = cur.s
        val p = ctx.prev.s
        val first = ctx.isFirst
        val out = mutableListOf<String>()
        fun cmp(a: Int, b: Int) = if (a < b) "improved from" else if (a > b) "worse than" else "unchanged from"

        out += "PHYSIOTHERAPY REPORT – ${ctx.patient?.name.orEmpty()}, ${cur.d}\n"
        out += "GAIT"
        for (g in Cfg.GR) {
            val sv = c[g.key] ?: continue
            val o = ((g.obs ?: Cfg.OBS) + listOf("dishing", "hock wobble") + Cfg.LIMB_KEYS).filter { cur.on("${g.key}|$it") }
            val pace = cur.pc[g.key].orEmpty()
            val sb = StringBuilder("- ${g.label}${if (pace.isNotEmpty()) " ($pace)" else ""}: $sv/5")
            val pv = p[g.key]
            if (!first && pv != null) sb.append(" (${cmp(sv, pv)} $pv/5 last visit)")
            if (o.isNotEmpty()) sb.append("; ${o.joinToString(", ")}")
            cur.x[g.key].orEmpty().filter { it.l.isNotEmpty() && it.s != null }.forEach { e ->
                sb.append("; also ${e.l} ${e.s}/5")
                val f = e.f.filterValues { it }.keys
                if (f.isNotEmpty()) sb.append(" (${f.joinToString(", ")})")
            }
            pattern(cur, g.key)?.let { sb.append(" (${it.cls} ${it.term})") }
            out += "$sb."
        }

        out += ""
        out += "PALPATION"
        var any = false
        for (r in Cfg.REG) for (sd in listOf("L", "R")) {
            val k = "p_${r.key}_$sd"
            val v = c[k] ?: 0
            val pv = p[k] ?: 0
            val t = Cfg.TAGS.filter { cur.on("$k|$it") }
            if (v != 0 || t.isNotEmpty()) {
                any = true
                out += "- ${Cfg.sideName(sd)} ${r.label.lowercase()}: ${listOf("no", "mild", "moderate", "marked")[v.coerceIn(0, 3)]} tenderness ($v/3)" +
                    (if (!first && v != pv) ", ${cmp(v, pv)} $pv/3" else "") +
                    (if (t.isNotEmpty()) "; ${t.joinToString(", ")}" else "") + "."
            }
        }
        val spinal = Cfg.EPAX.map { Triple("p_e_${it.id}_", it, it.tags ?: Cfg.DTAGS) } +
            Cfg.HYP.map { Triple("p_h_${it.id}_", it, Cfg.TAGS) }
        for ((pre, r, tags) in spinal) for (sd in r.sides) {
            val k = pre + sd
            val v = c[k] ?: 0
            val pv = p[k] ?: 0
            val t = tags.filter { cur.on("$k|$it") }
            if (v != 0 || t.isNotEmpty()) {
                any = true
                out += "- ${if (sd == "C") r.long else Cfg.sideName(sd) + " " + r.long.lowercase()}: $v/3" +
                    (if (!first && v != pv) ", ${cmp(v, pv)} $pv/3" else "") +
                    (if (t.isNotEmpty()) "; ${t.joinToString(", ")}" else "") + "."
            }
        }
        for (l in Cfg.LIMBS) for (s in Cfg.TS) {
            val k = "p_t_${l.key}_${s.key}"
            val v = c[k] ?: 0
            val pv = p[k] ?: 0
            val t = Cfg.TTAGS.filter { cur.on("$k|$it") }
            if (v != 0 || t.isNotEmpty()) {
                any = true
                out += "- ${l.label} ${s.key}: $v/3 pain on palpation" +
                    (if (!first && v != pv) ", ${cmp(v, pv)} $pv/3" else "") +
                    (if (t.isNotEmpty()) "; ${t.joinToString(", ")}" else "") + "."
            }
        }
        if (!any) out += "- No findings recorded."

        out += ""
        out += "RANGE OF MOTION"
        for (x in listOf("L", "R")) {
            val cv = c["cerv$x"]
            val pv = p["cerv$x"]
            out += "- Cervical flexion ${if (x == "L") "left" else "right"}: nose reaches ${cerv(cv) ?: "n/a"}" +
                (if (!first && pv != cv) " (previously ${cerv(pv) ?: "n/a"})" else "") + "."
        }
        for (j in Cfg.JOINTS) {
            val a = c[j.key + "L"] ?: 0
            val b = c[j.key + "R"] ?: 0
            val e = listOf("L", "R").flatMap { x -> Cfg.ENDF.filter { cur.on("${j.key}$x|$it") }.map { (if (x == "L") "left " else "right ") + it } }
            if (a != 0 || b != 0 || e.isNotEmpty()) {
                out += "- ${j.label} mobilisation response: left $a/3, right $b/3" +
                    (if (a != b) " (asymmetry ${abs(a - b)})" else "") +
                    (if (e.isNotEmpty()) "; end-feel ${e.joinToString(", ")}" else "") + "."
            }
        }

        val conf = mutableListOf<String>()
        for (r in Cfg.CF) {
            val sides = if (r.bilateral) listOf("") else listOf("L", "R")
            for (sd in sides) {
                val t = r.tags.filter { cur.on("cf_${r.id}$sd|$it") }
                if (t.isNotEmpty()) conf += "- ${if (r.bilateral) r.label else Cfg.sideName(sd) + " " + r.label.lowercase()}: ${t.joinToString(", ")}."
            }
        }
        if (cur.cn.isNotBlank()) conf += "Notes: " + cur.cn.trim()
        if (conf.isNotEmpty()) { out += ""; out += "CONFORMATION"; out += conf }

        out += ""
        out += "TREATMENT TODAY"
        out += if (cur.m.isNotEmpty()) "- " + cur.m.joinToString(", ") + "." else "- None recorded."
        if (cur.n.isNotBlank()) { out += ""; out += "Treatment notes: " + cur.n.trim() }
        out += ""
        out += "PLAN / NOTES\n[Add treatment given, home exercises and re-check date]"
        return out.joinToString("\n")
    }

    private fun cerv(v: Int?): String? = v?.let { Cfg.CERV.getOrNull(it)?.takeIf { s -> s.isNotEmpty() } }

    // ------------------------------------------------------------------ owner summary

    private val SEV = listOf("sound", "barely noticeable", "mild", "moderate", "obvious", "severe")
    private val LN = mapOf("LF" to "left front leg", "RF" to "right front leg", "LH" to "left hind leg", "RH" to "right hind leg")
    private val OF = mapOf(
        "head nod" to "a head nod", "hip hike" to "a hip that lifts higher on one side",
        "short stride" to "a shorter stride", "toe drag" to "some toe dragging",
        "narrow hoof placement" to "hooves placed close together (narrow)",
        "wide hoof placement" to "hooves placed wider apart than usual",
        "dishing" to "some dishing of the front foot", "hock wobble" to "a wobble at the hock",
    )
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
        Cfg.HYP.forEach { r -> r.sides.forEach { s -> all += "p_h_${r.id}_$s" to ((if (s == "C") "" else Cfg.sideName(s) + " ") + r.long.lowercase()) } }
        return all
    }

    fun ownerSummary(ctx: VisitContext): String {
        val cur = ctx.cur
        val c = cur.s
        val p = ctx.prev.s
        val first = ctx.isFirst
        val pr = Pronouns.of(ctx.patient)
        fun v(k: String) = c[k] ?: 0
        fun pv(k: String) = p[k] ?: 0
        val name = ctx.patient?.name ?: "the horse"
        val out = mutableListOf("Here’s a summary of $name’s session today (${cur.d}).")

        val tot = { o: Map<String, Int> -> listOf("walk", "trotS", "lungeL", "lungeR").sumOf { o[it] ?: 0 } }
        val gd = if (first) 0 else tot(c) - tot(p)

        fun fx(k: String): String {
            val q = mutableListOf<String>()
            cur.x[k].orEmpty().forEach { e -> e.f.filterValues { it }.keys.forEach { x -> val m = OF[x] ?: x; if (m !in q) q += m } }
            return if (q.isNotEmpty()) ", with " + q.joinToString(" and ") else ""
        }
        fun lm(k: String) = LN.keys.filter { cur.on("$k|$it") }.map { LN.getValue(it) }
        fun ob(k: String) = (Cfg.OBS + listOf("dishing", "hock wobble")).filter { cur.on("$k|$it") }.map { OF.getValue(it) }

        val gt = c["trotS"] ?: 0
        val tl = lm("trotS")
        val to = ob("trotS")
        val mx = listOf("trotS", "lungeL", "lungeR", "walk").maxOf { c[it] ?: 0 }
        val pt = pattern(cur, "trotS")
        val ts = (when {
            gt == 0 -> " At trot in a straight line ${pr.subj} ${pr.v("looks", "look")} sound."
            pt != null -> " At trot in a straight line there is ${SEV[pt.g.coerceIn(0, 5)]} ${pt.term} ${pt.where}${fx("trotS")}."
            else -> " At trot in a straight line there is a ${SEV[gt.coerceIn(0, 5)]} " +
                (if (gt >= 3) "unevenness" else "change in how ${pr.subj} ${pr.v("moves", "move")}") +
                (if (tl.isNotEmpty()) (if (gt >= 3) " in ${pr.poss} " else ", mostly in ${pr.poss} ") + oxford(tl) else "") + "."
        }) + (if (to.isNotEmpty()) " We noticed ${oxford(to)}." else "")

        val cl = c["lungeL"] ?: 0
        val cr = c["lungeR"] ?: 0
        val cs = if (cl > cr) "left" else "right"
        val ck = if (cl > cr) "lungeL" else "lungeR"
        val cw = if (lm(ck).isNotEmpty()) ", mostly through ${pr.poss} ${oxford(lm(ck))}" else ""
        val pace = cur.pc[ck].orEmpty().let { if (it.isNotEmpty()) " at $it" else "" }
        val cs2 = when {
            cl == cr -> ""
            mx >= 3 && max(cl, cr) >= 3 -> " ${pr.subjCap} ${pr.v("is", "are")} more uneven on the $cs circle$pace$cw."
            else -> " ${pr.subjCap} ${pr.v("finds", "find")} the $cs circle$pace a little harder than the other$cw."
        }
        val ex = Cfg.GR.map { it.key }.filter { it != "trotS" }.joinToString("") { k ->
            val pk = pattern(cur, k)
            if (pk != null) " ${pr.subjCap} ${pr.v("shows", "show")} ${SEV[pk.g.coerceIn(0, 5)]} ${pk.term} ${pk.where} ${CD[k]}${fx(k)}."
            else cur.x[k].orEmpty().filter { it.l.isNotEmpty() && (it.s ?: 0) > 0 }.joinToString("") { e ->
                " ${pr.subjCap} also ${pr.v("shows", "show")} ${if ((e.s ?: 0) >= 3) "some unevenness" else "a slight change"} in ${pr.poss} ${LN[e.l]} ${CD[k]}${fx(k)}."
            }
        }
        val lead = when {
            gd < 0 -> "${pr.possCap} movement is looking better than at the last visit, and ${pr.poss} lameness scores have come down."
            gd > 0 -> if (mx >= 3) "${pr.possCap} movement looks a little less even than last time, so we will keep a close eye on it."
            else "${pr.subjCap} ${pr.v("is", "are")} moving a little less comfortably than last time, so we will keep a close eye on it."
            first -> ""
            else -> "${pr.possCap} movement is about the same as at the last visit."
        }
        out += (lead + ts + cs2 + ex).trim()

        val all = palpationAreas()
        val sore = all.filter { v(it.first) >= 2 }.map { it.second }
        val eased = all.filter { v(it.first) < pv(it.first) }.map { it.second }
        val wors = if (first) emptyList() else all.filter { v(it.first) > pv(it.first) }.map { it.second }
        out += if (sore.isNotEmpty()) "Muscles and areas that are still tight or sensitive: ${oxford(sore)}." else "No areas of significant muscle tightness today."
        if (eased.isNotEmpty()) out += "Good news – these have eased since last time: ${oxford(eased)}."
        if (wors.isNotEmpty()) out += "These are a little worse than last time and need watching: ${oxford(wors)}."

        val stiff = mutableListOf<String>()
        Cfg.JOINTS.forEach { j -> listOf("L", "R").forEach { x -> if (v(j.key + x) >= 2) stiff += Cfg.sideName(x).lowercase() + " " + j.label.lowercase() } }
        if (stiff.isNotEmpty()) out += "Joints that feel a bit stiff: ${oxford(stiff)}."

        val cvL = c["cervL"] ?: 0
        val cvR = c["cervR"] ?: 0
        if (cvL != 0 && cvR != 0 && cvL != cvR) {
            val more = if (cvL > cvR) "left" else "right"
            val less = if (cvL > cvR) "right" else "left"
            out += "${pr.subjCap} ${pr.v("bends", "bend")} ${pr.poss} neck further to the $more than the $less, which is one of the things we are working on."
        }

        val tend = Cfg.LIMBS.flatMap { l -> Cfg.TS.map { s -> "p_t_${l.key}_${s.key}" to "${l.label.lowercase()} ${s.key}" } }
        val tn = tend.filter { v(it.first) >= 1 }
        val tb = tend.filter { v(it.first) >= 2 }
        if (tn.isNotEmpty()) out += "Tendons and ligaments: some sensitivity was noted in the ${oxford(tn.map { it.second })}." +
            if (tb.isNotEmpty()) " Because this is more than mild, I recommend a vet check or ultrasound if it persists." else " This is mild, but we will monitor it."

        if (cur.m.isNotEmpty()) {
            val mm = cur.m.map { MF[it] ?: it }
            out += "Treatment today: ${if (mm.size > 1) mm.dropLast(1).joinToString(", ") + " and " + mm.last() else mm[0]}."
        }

        val pelvic = mutableListOf<String>()
        Cfg.EPAX.filter { it.tags != null }.forEach { r ->
            r.sides.forEach { s ->
                val k = "p_e_${r.id}_$s"
                val t = r.tags!!.filter { cur.on("$k|$it") }
                if (t.isNotEmpty()) pelvic += "${if (s == "C") "" else Cfg.sideName(s).lowercase() + " "}${r.short.lowercase()} (${t.joinToString(", ")})"
            }
        }
        if (pelvic.isNotEmpty()) out += "In the pelvic area we noted: ${oxford(pelvic)}."
        out += "Next steps: [add home exercises, rest or work advice and re-check date]"
        return out.joinToString("\n\n")
    }
}
