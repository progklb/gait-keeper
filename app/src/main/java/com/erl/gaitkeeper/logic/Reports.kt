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

    /**
     * Condensed clinical report for vets: key findings first, then one line per gait row
     * that showed something, and palpation / ROM grouped onto a few lines.
     */
    fun clinical(ctx: VisitContext): String {
        val cur = ctx.cur
        val c = cur.s
        val p = ctx.prev.s
        val first = ctx.isFirst
        val out = mutableListOf<String>()
        fun was(k: String, v: Int): String { val pv = p[k] ?: 0; return if (!first && v != pv) " (was $pv)" else "" }
        fun tagged(list: List<String>, k: String) = list.filter { cur.on("$k|$it") }.let { if (it.isEmpty()) "" else " [${it.joinToString(", ")}]" }

        out += "PHYSIOTHERAPY REPORT – ${ctx.patient?.name.orEmpty()}, ${cur.d}\n"
        out += "Gait graded /5; palpation and mobilisation /3" + (if (first) "." else "; (was n) = last visit.")

        // ---- key findings
        val key = mutableListOf<String>()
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
        val sorePalp = palpationAreas().mapNotNull { (k, label) -> (c[k] ?: 0).takeIf { it >= 2 }?.let { "$label $it/3" } }
        if (sorePalp.isNotEmpty()) key += "- Palpation ≥2/3: ${sorePalp.joinToString(", ")}."
        val tendons = Cfg.LIMBS.flatMap { l -> Cfg.TS.mapNotNull { s -> (c["p_t_${l.key}_${s.key}"] ?: 0).takeIf { it >= 1 }?.let { "${l.key} ${s.key} $it/3" } } }
        if (tendons.isNotEmpty()) key += "- Tendon/ligament pain: ${tendons.joinToString(", ")}."
        out += ""
        out += "KEY FINDINGS"
        out += if (key.isEmpty()) listOf("- No significant findings.") else key

        // ---- gait
        out += ""
        out += "GAIT"
        val sound = mutableListOf<String>()
        for (g in Cfg.GR) {
            val sv = c[g.key] ?: continue
            val limbs = Cfg.LIMB_KEYS.filter { cur.on("${g.key}|$it") }
            val obs = ((g.obs ?: Cfg.OBS) + listOf("dishing", "hock wobble")).filter { cur.on("${g.key}|$it") }
            val extras = cur.x[g.key].orEmpty().filter { it.l.isNotEmpty() && it.s != null }.map { e ->
                val f = e.f.filterValues { it }.keys
                "${e.l} ${e.s}/5" + if (f.isNotEmpty()) " (${f.joinToString(", ")})" else ""
            }
            val pv = p[g.key]
            val change = if (!first && pv != null) {
                if (sv < pv) " (improved from $pv/5)" else if (sv > pv) " (worse from $pv/5)" else " (unchanged)"
            } else ""
            if (sv == 0 && limbs.isEmpty() && obs.isEmpty() && extras.isEmpty()) {
                sound += g.label.replaceFirstChar { it.lowercase() } + change.takeIf { it.contains("improved") }.orEmpty()
                continue
            }
            val pace = cur.pc[g.key].orEmpty()
            val sb = StringBuilder("- ${g.label}${if (pace.isNotEmpty()) " ($pace)" else ""}: $sv/5")
            if (limbs.isNotEmpty()) sb.append(" ${limbs.joinToString("/")}")
            sb.append(change)
            if (extras.isNotEmpty()) sb.append("; also ${extras.joinToString(", ")}")
            if (obs.isNotEmpty()) sb.append("; ${obs.joinToString(", ")}")
            pattern(cur, g.key)?.let { sb.append(" (${it.cls} ${it.term})") }
            out += "$sb."
        }
        if (sound.isNotEmpty()) out += "- Sound: ${sound.joinToString(", ")}."

        // ---- palpation
        out += ""
        out += "PALPATION"
        var any = false
        for (sd in listOf("L", "R")) {
            val items = Cfg.REG.mapNotNull { r ->
                val k = "p_${r.key}_$sd"
                val v = c[k] ?: 0
                val t = tagged(Cfg.TAGS, k)
                if (v == 0 && t.isEmpty()) null else "${r.label} $v/3${was(k, v)}$t"
            }
            if (items.isNotEmpty()) { any = true; out += "- ${Cfg.sideName(sd)} side: ${items.joinToString("; ")}." }
        }
        val spinal = (Cfg.EPAX.map { Triple("p_e_${it.id}_", it, it.tags ?: Cfg.DTAGS) } + Cfg.HYP.map { Triple("p_h_${it.id}_", it, Cfg.TAGS) })
            .flatMap { (pre, r, tags) ->
                r.sides.mapNotNull { sd ->
                    val k = pre + sd
                    val v = c[k] ?: 0
                    val t = tagged(tags, k)
                    if (v == 0 && t.isEmpty()) null
                    else "${if (sd == "C") r.long else Cfg.sideName(sd) + " " + r.long} $v/3${was(k, v)}$t"
                }
            }
        if (spinal.isNotEmpty()) { any = true; out += "- Dorsal / ventral: ${spinal.joinToString("; ")}." }
        val tend = Cfg.LIMBS.flatMap { l ->
            Cfg.TS.mapNotNull { s ->
                val k = "p_t_${l.key}_${s.key}"
                val v = c[k] ?: 0
                val t = tagged(Cfg.TTAGS, k)
                if (v == 0 && t.isEmpty()) null else "${l.key} ${s.key} $v/3${was(k, v)}$t"
            }
        }
        if (tend.isNotEmpty()) { any = true; out += "- Tendons / ligaments: ${tend.joinToString("; ")}." }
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
        val joints = Cfg.JOINTS.mapNotNull { j ->
            val a = c[j.key + "L"] ?: 0
            val b = c[j.key + "R"] ?: 0
            val e = listOf("L", "R").flatMap { x -> Cfg.ENDF.filter { cur.on("${j.key}$x|$it") }.map { "$x $it" } }
            if (a == 0 && b == 0 && e.isEmpty()) null
            else "${j.label} L$a R$b" + if (e.isNotEmpty()) " [end-feel ${e.joinToString(", ")}]" else ""
        }
        if (joints.isNotEmpty()) rom += "- Mobilisation response: ${joints.joinToString("; ")}."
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
        out += "[Add home exercises and re-check date]"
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

    /** A friendly, first-person note to the owner. Never mentions conformation or machine settings. */
    fun ownerSummary(ctx: VisitContext): String {
        val cur = ctx.cur
        val c = cur.s
        val p = ctx.prev.s
        val first = ctx.isFirst
        val pr = Pronouns.of(ctx.patient)
        fun v(k: String) = c[k] ?: 0
        fun pv(k: String) = p[k] ?: 0
        fun lc(s: String) = s.replaceFirstChar { it.lowercase() }
        val name = ctx.patient?.name ?: "your horse"
        val ownerFirst = ctx.patient?.owner?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotEmpty() }
        val out = mutableListOf(
            "Hi ${ownerFirst ?: "there"},",
            "Thanks for having me out to see $name today (${cur.d}). Here’s a quick catch-up on how ${pr.subj} got on.",
        )

        val tot = { o: Map<String, Int> -> listOf("walk", "trotS", "lungeL", "lungeR").sumOf { o[it] ?: 0 } }
        val gd = if (first) 0 else tot(c) - tot(p)

        fun fx(k: String): String {
            val q = mutableListOf<String>()
            cur.x[k].orEmpty().forEach { e -> e.f.filterValues { it }.keys.forEach { x -> val m = OF[x] ?: x; if (m !in q) q += m } }
            return if (q.isNotEmpty()) ", with " + q.joinToString(" and ") else ""
        }
        fun lm(k: String) = LN.keys.filter { cur.on("$k|$it") }.map { LN.getValue(it) }
        fun ob(k: String) = (Cfg.OBS + listOf("dishing", "hock wobble")).filter { cur.on("$k|$it") }.map { OF.getValue(it) }

        // ---- movement
        val gt = c["trotS"] ?: 0
        val tl = lm("trotS")
        val to = ob("trotS")
        val mx = listOf("trotS", "lungeL", "lungeR", "walk").maxOf { c[it] ?: 0 }
        val pt = pattern(cur, "trotS")
        val ts = (when {
            gt == 0 -> " Trotting in a straight line, ${pr.subj} ${pr.v("looks", "look")} sound."
            pt != null -> " Trotting in a straight line, I could see ${SEV[pt.g.coerceIn(0, 5)]} ${pt.term} ${pt.where}${fx("trotS")}."
            else -> " Trotting in a straight line, there’s a ${SEV[gt.coerceIn(0, 5)]} " +
                (if (gt >= 3) "unevenness" else "change in how ${pr.subj} ${pr.v("moves", "move")}") +
                (if (tl.isNotEmpty()) (if (gt >= 3) " in ${pr.poss} " else ", mostly in ${pr.poss} ") + oxford(tl) else "") + "."
        }) + (if (to.isNotEmpty()) " I also spotted ${oxford(to)}." else "")

        val cl = c["lungeL"] ?: 0
        val cr = c["lungeR"] ?: 0
        val cs = if (cl > cr) "left" else "right"
        val ck = if (cl > cr) "lungeL" else "lungeR"
        val cw = if (lm(ck).isNotEmpty()) ", mostly through ${pr.poss} ${oxford(lm(ck))}" else ""
        val pace = cur.pc[ck].orEmpty().let { if (it.isNotEmpty()) " at $it" else "" }
        val cs2 = when {
            cl == cr -> ""
            mx >= 3 && max(cl, cr) >= 3 -> " On the lunge, ${pr.subj} ${pr.v("was", "were")} more uneven going $cs$pace$cw."
            else -> " On the lunge, ${pr.subj} found going $cs$pace a little harder than the other way$cw."
        }
        val ex = Cfg.GR.map { it.key }.filter { it != "trotS" }.joinToString("") { k ->
            val pk = pattern(cur, k)
            if (pk != null) " ${pr.subjCap} ${pr.v("shows", "show")} ${SEV[pk.g.coerceIn(0, 5)]} ${pk.term} ${pk.where} ${CD[k]}${fx(k)}."
            else cur.x[k].orEmpty().filter { it.l.isNotEmpty() && (it.s ?: 0) > 0 }.joinToString("") { e ->
                " There’s also ${if ((e.s ?: 0) >= 3) "some unevenness" else "a slight change"} in ${pr.poss} ${LN[e.l]} ${CD[k]}${fx(k)}."
            }
        }
        val lead = when {
            gd < 0 -> "Good news first: ${pr.poss} movement is looking better than at the last visit, and ${pr.poss} lameness scores have come down."
            gd > 0 -> if (mx >= 3) "${pr.possCap} movement looks a little less even than last time, so it’s something we’ll keep a close eye on."
            else "${pr.subjCap} ${pr.v("is", "are")} moving a little less comfortably than last time, so we’ll keep a close eye on that."
            first -> ""
            else -> "${pr.possCap} movement is much the same as last time."
        }
        out += (lead + ts + cs2 + ex).trim()

        // ---- muscles
        val all = palpationAreas()
        val sore = all.filter { v(it.first) >= 2 }.map { lc(it.second) }
        val eased = all.filter { v(it.first) < pv(it.first) }.map { lc(it.second) }
        val wors = if (first) emptyList() else all.filter { v(it.first) > pv(it.first) }.map { lc(it.second) }
        val musc = StringBuilder(
            if (sore.isNotEmpty()) "When I went over ${pr.poss} muscles, the areas that still felt tight or a bit sensitive were the ${oxford(sore)}."
            else "When I went over ${pr.poss} muscles, nothing felt particularly tight or sore today, which is lovely to see.",
        )
        if (eased.isNotEmpty()) musc.append(" The good news is that the ${oxford(eased)} ${if (eased.size > 1) "have" else "has"} eased since last time.")
        if (wors.isNotEmpty()) musc.append(" The ${oxford(wors)} felt a little more sensitive than last time, so ${if (wors.size > 1) "those are" else "that’s"} worth keeping an eye on.")
        val pelvic = mutableListOf<String>()
        Cfg.EPAX.filter { it.tags != null }.forEach { r ->
            r.sides.forEach { s ->
                val k = "p_e_${r.id}_$s"
                val t = r.tags!!.filter { cur.on("$k|$it") }
                if (t.isNotEmpty()) pelvic += "${if (s == "C") "" else Cfg.sideName(s).lowercase() + " "}${r.short.lowercase()} (${t.joinToString(", ")})"
            }
        }
        if (pelvic.isNotEmpty()) musc.append(" Around the pelvis I noted the ${oxford(pelvic)}.")
        out += musc.toString()

        // ---- joints and neck
        val stiff = mutableListOf<String>()
        Cfg.JOINTS.forEach { j -> listOf("L", "R").forEach { x -> if (v(j.key + x) >= 2) stiff += Cfg.sideName(x).lowercase() + " " + j.label.lowercase() } }
        val jn = mutableListOf<String>()
        if (stiff.isNotEmpty()) jn += "${pr.subjCap} felt a little stiff through ${pr.poss} ${oxford(stiff)}."
        val cvL = c["cervL"] ?: 0
        val cvR = c["cervR"] ?: 0
        if (cvL != 0 && cvR != 0 && cvL != cvR) {
            val more = if (cvL > cvR) "left" else "right"
            val less = if (cvL > cvR) "right" else "left"
            jn += "${pr.subjCap} ${pr.v("bends", "bend")} ${pr.poss} neck further to the $more than the $less, which is one of the things we’re working on together."
        }
        if (jn.isNotEmpty()) out += jn.joinToString(" ")

        // ---- tendons
        val tend = Cfg.LIMBS.flatMap { l -> Cfg.TS.map { s -> "p_t_${l.key}_${s.key}" to "${l.label.lowercase()} ${s.key}" } }
        val tn = tend.filter { v(it.first) >= 1 }
        val tb = tend.filter { v(it.first) >= 2 }
        if (tn.isNotEmpty()) out += "I also picked up some sensitivity in the ${oxford(tn.map { it.second })}." +
            if (tb.isNotEmpty()) " As it’s more than mild, it would be worth asking your vet to check it (possibly with a scan) if it doesn’t settle." else " It’s only mild, so we’ll just keep an eye on it."

        if (cur.m.isNotEmpty()) {
            val mm = cur.m.map { MF[it] ?: it }
            out += "For treatment today I used ${if (mm.size > 1) mm.dropLast(1).joinToString(", ") + " and " + mm.last() else mm[0]}."
        }

        out += "What’s next: [add home exercises, rest or work advice and re-check date]"
        out += "Any questions at all, just give me a shout."
        return out.joinToString("\n\n")
    }
}
