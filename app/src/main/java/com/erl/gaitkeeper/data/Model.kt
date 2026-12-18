package com.erl.gaitkeeper.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** An extra lame limb on a gait row: limb, AAEP score, findings. */
data class Extra(val l: String = "", val s: Int? = null, val f: Map<String, Boolean> = emptyMap())

/**
 * One visit. Field names follow the prototype's storage contract:
 * d = short date, iso = save time, s = scores, t = ticked findings, x = extra limbs,
 * m = modalities, n = treatment notes, cn = conformation notes, pc = circle pace.
 * Added by the Android app (older apps and the web prototype ignore them):
 * pl = plan items picked from the plan library, rc = re-check date (yyyy-MM-dd),
 * pt / po / pr / ps = how long / how often / reps / sets for a plan item (keyed by the item's text).
 */
data class Visit(
    val d: String = "",
    val iso: String? = null,
    val s: Map<String, Int> = emptyMap(),
    val t: Map<String, Boolean> = emptyMap(),
    val x: Map<String, List<Extra>> = emptyMap(),
    val m: List<String> = emptyList(),
    val n: String = "",
    val cn: String = "",
    val pc: Map<String, String> = emptyMap(),
    val pl: List<String> = emptyList(),
    val rc: String = "",
    val pt: Map<String, String> = emptyMap(),
    val po: Map<String, String> = emptyMap(),
    val pr: Map<String, String> = emptyMap(),
    val ps: Map<String, String> = emptyMap(),
    /** Muscle notes per palpation key, e.g. "p_lneck_L" to "brachiocephalicus". Physio report only. */
    val mn: Map<String, String> = emptyMap(),
    /** Recent updates: what has happened to the horse since the last visit. */
    val ru: String = "",
    /**
     * Key findings the physio starred on this visit: the same keys the popups grade (gait row "trotS",
     * muscle "p_thor3_L", palpated joint "pj_hock_L", tendon "p_t_LF_SDFT", ROM "hockL" / "thliftC", spine "p_e_t1_C").
     * They lead the owner summary. Missing in older visits = none starred.
     */
    val kf: List<String> = emptyList(),
) {
    fun isKey(key: String) = key in kf
    /** A plan item with its dose, e.g. "Hand walk: 10 min, daily". */
    fun planLine(item: String): String {
        fun get(m: Map<String, String>) = m[item]?.trim()?.ifEmpty { null }
        // a bare number gets its unit: "3" sets, "5" reps -> "3 sets of 5 reps"
        fun unit(v: String?, one: String, many: String) = v?.let { if (it.all(Char::isDigit)) "$it ${if (it == "1") one else many}" else it }
        val sets = unit(get(ps), "set", "sets")
        val reps = unit(get(pr), "rep", "reps")
        val sr = when {
            sets != null && reps != null -> "$sets of $reps"
            else -> sets ?: reps
        }
        val dose = listOfNotNull(sr, get(pt), get(po))
        return if (dose.isEmpty()) item else item + ": " + dose.joinToString(", ")
    }

    fun on(key: String) = t[key] == true
    fun score(key: String) = s[key] ?: 0
}

data class Patient(
    val id: String,
    val name: String,
    val owner: String = "",
    val age: String = "",
    val breed: String = "",
    val disc: String = "",
    /** "mare", "gelding", "stallion" or "" (unknown). Not in the prototype; older apps ignore it. */
    val sex: String = "",
    val visits: List<Visit> = emptyList(),
    val upd: Long = 0,
    val demo: Boolean = false,
) {
    val details get() = listOf(breed, age, disc).filter { it.isNotBlank() }.joinToString(" · ")
}

fun todayShort(date: LocalDate = LocalDate.now()): String =
    date.format(DateTimeFormatter.ofPattern("d MMM", Locale.UK)).replace("Sept", "Sep")

/** The calendar day of a visit, from its saved time. Null when there is none (unsaved, or very old data). */
fun visitDay(v: Visit): LocalDate? =
    v.iso?.let { runCatching { java.time.Instant.parse(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrNull() }

/** The saved time for a visit on [day]: right now if that is today, else midday on that day. */
fun isoFor(day: LocalDate): String =
    if (day == LocalDate.now()) java.time.Instant.now().toString()
    else day.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toString()

/** Where a visit on [day] belongs in date order: after everything on or before that day. */
fun visitSlot(visits: List<Visit>, day: LocalDate): Int {
    var i = visits.size
    while (i > 0 && visitDay(visits[i - 1])?.isAfter(day) == true) i--
    return i
}

/** A re-check date (yyyy-MM-dd) written for people, e.g. "Tue 12 Jan". Blank if unreadable. */
fun recheckLabel(iso: String): String = try {
    LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)).replace("Sept", "Sep")
} catch (e: Exception) { "" }

/**
 * Carry-forward rule: a new visit starts as a full copy of the last saved one (scores, findings,
 * extra limbs, notes and plan). Treatments, treatment notes, recent updates, the re-check date and the
 * starred key findings start empty (key findings are picked afresh each visit).
 */
fun carryForward(last: Visit?, today: String): Visit =
    last?.let { l ->
        // drop old ventral-map scores (and their tone) that can no longer be seen or edited
        val gone = Cfg.RETIRED_VENTRAL.flatMap { listOf(it, "tn_$it") }.toSet()
        l.copy(s = l.s - gone, t = l.t.filterKeys { it.substringBefore("|") !in gone })
    }?.copy(iso = null, d = today, rc = "", m = emptyList(), n = "", ru = "", kf = emptyList()) ?: Visit(d = today)

// ---------------------------------------------------------------- JSON (prototype-compatible)

object Json {
    /** Gait findings renamed since older visits were saved ("narrow hoof placement" is now "plaiting"). */
    private fun renamedTag(k: String) = if (k.endsWith("narrow hoof placement")) k.removeSuffix("narrow hoof placement") + "plaiting" else k

    private fun strMap(o: JSONObject?): Map<String, String> =
        o?.keys()?.asSequence()?.associateWith { o.optString(it) }?.filterValues { it.isNotBlank() } ?: emptyMap()

    const val APP = "equine-physio"

    fun visitToJson(v: Visit): JSONObject = JSONObject().apply {
        put("d", v.d)
        if (v.iso != null) put("iso", v.iso)
        put("s", JSONObject().also { o -> v.s.forEach { (k, n) -> o.put(k, n) } })
        put("t", JSONObject().also { o -> v.t.forEach { (k, b) -> o.put(k, b) } })
        put("x", JSONObject().also { o ->
            v.x.forEach { (k, list) ->
                o.put(k, JSONArray().also { a ->
                    list.forEach { e ->
                        a.put(JSONObject().apply {
                            put("l", e.l)
                            put("s", e.s ?: JSONObject.NULL)
                            put("f", JSONObject().also { f -> e.f.forEach { (n, b) -> f.put(n, b) } })
                        })
                    }
                })
            }
        })
        put("m", JSONArray(v.m))
        put("n", v.n)
        put("cn", v.cn)
        put("pc", JSONObject().also { o -> v.pc.forEach { (k, p) -> o.put(k, p) } })
        if (v.pl.isNotEmpty()) put("pl", JSONArray(v.pl))
        if (v.rc.isNotBlank()) put("rc", v.rc)
        if (v.pt.isNotEmpty()) put("pt", JSONObject(v.pt))
        if (v.po.isNotEmpty()) put("po", JSONObject(v.po))
        if (v.pr.isNotEmpty()) put("pr", JSONObject(v.pr))
        if (v.ps.isNotEmpty()) put("ps", JSONObject(v.ps))
        if (v.ru.isNotBlank()) put("ru", v.ru)
        if (v.mn.isNotEmpty()) put("mn", JSONObject(v.mn))
        if (v.kf.isNotEmpty()) put("kf", JSONArray(v.kf))
    }

    fun visitFromJson(o: JSONObject): Visit {
        val s = mutableMapOf<String, Int>()
        o.optJSONObject("s")?.let { so ->
            so.keys().forEach { k ->
                when (val raw = so.opt(k)) {
                    is Number -> s[k] = raw.toInt()
                    is String -> raw.toDoubleOrNull()?.let { s[k] = it.toInt() }
                }
            }
        }
        val t = mutableMapOf<String, Boolean>()
        o.optJSONObject("t")?.let { to -> to.keys().forEach { k -> t[renamedTag(k)] = to.optBoolean(k, false) } }
        val x = mutableMapOf<String, List<Extra>>()
        o.optJSONObject("x")?.let { xo ->
            xo.keys().forEach { k ->
                val arr = xo.optJSONArray(k) ?: return@forEach
                x[k] = (0 until arr.length()).mapNotNull { i ->
                    val e = arr.optJSONObject(i) ?: return@mapNotNull null
                    val f = mutableMapOf<String, Boolean>()
                    e.optJSONObject("f")?.let { fo -> fo.keys().forEach { n -> f[renamedTag(n)] = fo.optBoolean(n, false) } }
                    Extra(
                        l = e.optString("l", ""),
                        s = if (e.isNull("s") || !e.has("s")) null else e.optInt("s"),
                        f = f,
                    )
                }
            }
        }
        val m = o.optJSONArray("m")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val pc = mutableMapOf<String, String>()
        o.optJSONObject("pc")?.let { po -> po.keys().forEach { k -> pc[k] = po.optString(k, "") } }
        return Visit(
            d = o.optString("d", ""),
            iso = if (o.has("iso") && !o.isNull("iso")) o.optString("iso") else null,
            s = s, t = t, x = x, m = m,
            n = o.optString("n", ""), cn = o.optString("cn", ""), pc = pc,
            pl = o.optJSONArray("pl")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
            rc = o.optString("rc", ""),
            pt = strMap(o.optJSONObject("pt")), po = strMap(o.optJSONObject("po")),
            pr = strMap(o.optJSONObject("pr")), ps = strMap(o.optJSONObject("ps")),
            ru = o.optString("ru", ""),
            mn = strMap(o.optJSONObject("mn")),
            kf = o.optJSONArray("kf")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList(),
        )
    }

    fun patientToJson(p: Patient): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("kind", "patient")
        put("name", p.name)
        put("owner", p.owner)
        put("age", p.age)
        put("breed", p.breed)
        put("disc", p.disc)
        if (p.sex.isNotBlank()) put("sex", p.sex)
        put("visits", JSONArray().also { a -> p.visits.forEach { a.put(visitToJson(it)) } })
        put("upd", p.upd)
    }

    fun patientFromJson(o: JSONObject): Patient? {
        val id = o.optString("id", "")
        val name = o.optString("name", "")
        if (id.isBlank() || name.isBlank()) return null
        val va = o.optJSONArray("visits")
        return Patient(
            id = id, name = name,
            owner = o.optString("owner", ""), age = o.optString("age", ""),
            breed = o.optString("breed", ""), disc = o.optString("disc", ""),
            sex = o.optString("sex", ""),
            visits = if (va == null) emptyList() else (0 until va.length()).mapNotNull { va.optJSONObject(it)?.let(::visitFromJson) },
            upd = o.optLong("upd", 0),
        )
    }

    fun patientsToArray(ps: List<Patient>) = JSONArray().also { a -> ps.forEach { a.put(patientToJson(it)) } }

    fun patientsFromArray(a: JSONArray): List<Patient> =
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::patientFromJson) }

    /** The backup format shared with the web prototype: {app, v, patients}. */
    fun backup(ps: List<Patient>): String =
        JSONObject().apply {
            put("app", APP)
            put("v", 1)
            put("patients", patientsToArray(ps.filter { !it.demo }))
        }.toString(1)

    /** Accepts a backup object, or a bare array (the prototype's localStorage dump). */
    fun parseBackup(text: String): List<Patient> {
        val trimmed = text.trim()
        return if (trimmed.startsWith("[")) patientsFromArray(JSONArray(trimmed))
        else patientsFromArray(JSONObject(trimmed).optJSONArray("patients") ?: JSONArray())
    }
}

/** Import rule from the prototype: merge by id, the newer `upd` wins. Returns merged list and count changed. */
fun mergePatients(existing: List<Patient>, incoming: List<Patient>): Pair<List<Patient>, Int> {
    val out = existing.toMutableList()
    var n = 0
    for (p in incoming) {
        val i = out.indexOfFirst { it.id == p.id }
        if (i < 0) { out += p; n++ }
        else if (p.upd > out[i].upd) { out[i] = p; n++ }
    }
    return out to n
}
