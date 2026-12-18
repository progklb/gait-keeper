package com.erl.gaitkeeper

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.erl.gaitkeeper.data.Brand
import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.data.BrandStore
import com.erl.gaitkeeper.data.Demo
import com.erl.gaitkeeper.data.Extra
import com.erl.gaitkeeper.data.Json
import com.erl.gaitkeeper.data.Patient
import com.erl.gaitkeeper.data.PatientStore
import com.erl.gaitkeeper.data.PlanStore
import com.erl.gaitkeeper.data.Visit
import com.erl.gaitkeeper.data.carryForward
import com.erl.gaitkeeper.data.mergePatients
import com.erl.gaitkeeper.data.todayShort
import com.erl.gaitkeeper.logic.VisitContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.erl.gaitkeeper.data.isoFor
import com.erl.gaitkeeper.data.visitDay
import com.erl.gaitkeeper.data.visitSlot
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Tab(val label: String) {
    PATIENTS("Patients"), GAIT("Gait"), CONF("Conformation"), PALP("Palpation"),
    ROM("ROM"), TX("Treatment"), TRENDS("Trends"), REPORT("Report"),
}

/** Tabs that get a tick once something is recorded on them today. */
val TICKABLE = setOf(Tab.GAIT, Tab.CONF, Tab.PALP, Tab.ROM, Tab.TX)

enum class PalpView { LATERAL, VENTRAL, TENDONS }
enum class RomView { LATERAL, DORSAL }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = PatientStore(app.filesDir)
    private val brandStore = BrandStore(app)
    private val planStore = PlanStore(app)

    /** Ready-made plan items (home exercises and advice) that can be ticked into today's plan. */
    var planLibrary by mutableStateOf(planStore.load()); private set
    private val backupPrefs = app.getSharedPreferences("eq_backup_v1", android.content.Context.MODE_PRIVATE)

    /** When a backup was last exported or sent (millis, 0 = never), and how many saves happened since. */
    var lastBackupAt by mutableStateOf(backupPrefs.getLong("at", 0L)); private set
    var changesSinceBackup by mutableIntStateOf(backupPrefs.getInt("changes", 0)); private set

    fun markBackedUp() {
        lastBackupAt = System.currentTimeMillis()
        changesSinceBackup = 0
        backupPrefs.edit().putLong("at", lastBackupAt).putInt("changes", 0).apply()
    }

    /** True when there is unsaved-to-backup work and the last backup is missing or over a week old. */
    val backupOverdue get() = changesSinceBackup > 0 &&
        (lastBackupAt == 0L || System.currentTimeMillis() - lastBackupAt > 7L * 24 * 3600 * 1000)

    var patients by mutableStateOf<List<Patient>>(emptyList()); private set
    var loaded by mutableStateOf(false); private set

    /** The open patient, their saved visits, the visit used for comparisons and today's form. */
    var patient by mutableStateOf<Patient?>(null); private set
    var saved by mutableStateOf<List<Visit>>(emptyList()); private set
    var prev by mutableStateOf(Visit()); private set
    var cur by mutableStateOf(Visit()); private set

    /** The day the open visit happened. Today unless changed, e.g. when logging a visit a day or two late. */
    var visitDate by mutableStateOf<LocalDate>(LocalDate.now()); private set

    /** Which saved visit is being edited (its place in the patient's list), or null for a new visit. */
    var editIndex by mutableStateOf<Int?>(null); private set

    /** Goes up each time a visit is opened, so screens can reset. */
    var session by mutableIntStateOf(0); private set

    /** Saved visits on the open patient, whichever one is being edited. */
    val visitCount get() = patient?.visits?.size ?: 0

    var tab by mutableStateOf(Tab.PATIENTS)

    /** Assessment tabs changed during today's visit, shown with a tick in the navigation. */
    var touched by mutableStateOf<Set<Tab>>(emptySet()); private set
    var message by mutableStateOf("")
    var confirmDelete by mutableStateOf("")
    var celebration by mutableStateOf<String?>(null)
    var brand by mutableStateOf(Brand()); private set

    /** Bumped whenever a visit's data changes, so the Report tab knows to regenerate. */
    var revision by mutableIntStateOf(0); private set

    // view selections (mirror the prototype's globals)
    var palpView by mutableStateOf(PalpView.LATERAL)
    var palpSide by mutableStateOf("L")
    var palpSel by mutableStateOf("thoracic")
    var ventralSel by mutableStateOf("p_h_pec_L")
    var tendonLimb by mutableStateOf("LF")
    var tendonSel by mutableStateOf("DDFT")
    var romView by mutableStateOf(RomView.LATERAL)
    var romSide by mutableStateOf("L")
    var romSel by mutableStateOf("shoulder")
    var dorsalSel by mutableStateOf("p_e_c12_L")
    var confSide by mutableStateOf("L")
    var confSel by mutableStateOf("neck")
    var trendModality by mutableStateOf("")

    /** True when [key]'s score today differs from the last saved visit (never on a first visit). */
    fun changed(key: String): Boolean = saved.isNotEmpty() && (cur.s[key] ?: 0) != (prev.s[key] ?: 0)

    /** Better or worse than the last saved visit, across one or more scores (e.g. tenderness and tone). */
    fun trend(vararg keys: String): Trend = if (saved.isEmpty()) Trend.NONE
        else Trend.of(keys.map { badness(it, cur.s[it] ?: 0) - badness(it, prev.s[it] ?: 0) })

    val ctx get() = VisitContext(patient, saved, prev, cur, late = visitDate != LocalDate.now())
    val allVisits get() = saved + cur

    init {
        brand = brandStore.load()
        viewModelScope.launch {
            patients = withContext(Dispatchers.IO) { store.load() }
            loaded = true
        }
    }

    private fun persist(list: List<Patient>) {
        patients = list
        changesSinceBackup++
        backupPrefs.edit().putInt("changes", changesSinceBackup).apply()
        viewModelScope.launch(Dispatchers.IO) { store.saveAll(list) }
    }

    // ------------------------------------------------------------ patients

    fun createPatient(name: String, owner: String, age: String, breed: String, disc: String, sex: String): Boolean {
        if (name.isBlank()) {
            message = "Please enter the horse’s name first."
            return false
        }
        val p = Patient(
            id = "p" + System.currentTimeMillis(), name = name.trim(), owner = owner.trim(), age = age.trim(),
            breed = breed.trim(), disc = disc.trim(), sex = sex, upd = System.currentTimeMillis(),
        )
        persist(patients + p)
        patient = p
        saved = emptyList()
        prev = Visit()
        visitDate = LocalDate.now()
        editIndex = null
        session++
        cur = Visit(d = todayShort())
        touched = emptySet()
        message = ""
        revision++
        tab = Tab.GAIT
        return true
    }

    fun updatePatientDetails(id: String, name: String, owner: String, age: String, breed: String, disc: String, sex: String) {
        if (name.isBlank()) return
        val list = patients.map {
            if (it.id == id) it.copy(name = name.trim(), owner = owner.trim(), age = age.trim(), breed = breed.trim(), disc = disc.trim(), sex = sex, upd = System.currentTimeMillis()) else it
        }
        persist(list)
        if (patient?.id == id) patient = list.first { it.id == id }
        revision++
    }

    fun openPatient(id: String) {
        val p = patients.firstOrNull { it.id == id } ?: return
        open(p)
    }

    /** Reopen the latest saved visit to add or change something; saving updates it instead of adding a visit. */
    fun editLastVisit(id: String) {
        val p = patients.firstOrNull { it.id == id } ?: return
        val i = p.visits.lastIndex
        if (i < 0) return
        open(p)
        val v = p.visits[i]
        editIndex = i
        saved = p.visits.take(i)
        prev = saved.lastOrNull() ?: Visit()
        cur = v
        visitDate = visitDay(v) ?: LocalDate.now()
        revision++
    }

    /** Change the day of the open visit. Never in the future; a re-check date moves with it. */
    fun changeVisitDate(day: LocalDate) {
        if (patient == null || day == visitDate || day.isAfter(LocalDate.now())) return
        val shift = ChronoUnit.DAYS.between(visitDate, day)
        val rc = runCatching { LocalDate.parse(cur.rc).plusDays(shift).toString() }.getOrDefault(cur.rc)
        visitDate = day
        cur = cur.copy(d = todayShort(day), rc = rc, iso = if (editIndex != null) isoFor(day) else null)
        // compare with the visits before this day
        val others = otherVisits()
        saved = others.take(visitSlot(others, day))
        prev = saved.lastOrNull() ?: Visit()
        revision++
    }

    private fun otherVisits(): List<Visit> =
        patient?.visits.orEmpty().filterIndexed { i, _ -> i != editIndex }

    fun openDemo() = open(Demo.patient)

    private fun open(p: Patient) {
        patient = p
        saved = p.visits
        startVisit()
        message = ""
        confirmDelete = ""
        tab = Tab.GAIT
    }

    /** Carry-forward: start from a full copy of the last visit; treatments, treatment notes and the re-check date start empty. */
    private fun startVisit() {
        val last = saved.lastOrNull()
        prev = last ?: Visit()
        visitDate = LocalDate.now()
        editIndex = null
        session++
        cur = carryForward(last, todayShort())
        touched = emptySet()
        revision++
    }

    fun closePatient() {
        patient = null
        editIndex = null
        saved = emptyList()
        prev = Visit()
        cur = Visit()
        tab = Tab.PATIENTS
    }

    fun requestDelete(id: String) {
        if (confirmDelete == id) {
            persist(patients.filter { it.id != id })
            confirmDelete = ""
            message = "Patient deleted."
        } else confirmDelete = id
    }

    fun saveVisit() {
        val p = patient ?: return
        val editing = editIndex
        val v = if (editing != null) cur else cur.copy(iso = isoFor(visitDate))
        if (p.demo) {
            message = "Demo visit not stored. The form is reset for the next patient."
        } else {
            // same date: back in its own place; otherwise slotted in by date
            val visits = if (editing != null && visitDay(p.visits[editing]) == visitDay(v)) p.visits.toMutableList().also { it[editing] = v }
                else otherVisits().toMutableList().also { it.add(visitSlot(it, visitDate), v) }
            val updated = p.copy(visits = visits, upd = System.currentTimeMillis())
            persist(patients.map { if (it.id == p.id) updated else it }.let { l -> if (l.any { it.id == p.id }) l else l + updated })
            message = if (editing != null) "Updated ${p.name}’s visit of ${v.d}. Still ${visits.size} visit${if (visits.size == 1) "" else "s"}."
                else "Saved ${p.name}’s visit of ${v.d} (${visits.size} visit${if (visits.size == 1) "" else "s"}). The form is ready for the next patient."
            if (editing == null) celebration = Celebrations.pick(p)
            if (backupOverdue) message += " Don’t forget to export a backup (Patients page)."
        }
        closePatient()
    }

    // ------------------------------------------------------------ editing today's visit

    private fun edit(f: (Visit) -> Visit) {
        val before = cur
        cur = f(cur)
        if (cur != before && tab in TICKABLE) touched = touched + tab
        revision++
    }

    /** Tap a score: set it, or clear it if it is already set (as in the prototype). */
    fun toggleScore(key: String, value: Int) = edit { v ->
        // gait grades above 0 need a limb picked first
        if (value > 0 && gaitKeys.contains(key) && Cfg.LIMB_KEYS.none { v.on("$key|$it") }) v
        else v.copy(s = if (v.s[key] == value) v.s - key else v.s + (key to value))
    }

    private val gaitKeys = Cfg.GR.map { it.key }.toSet()

    fun setScore(key: String, value: Int) = edit { v -> v.copy(s = v.s + (key to value)) }

    fun toggleTag(key: String) = edit { v ->
        val nv = v.copy(t = v.t + (key to !v.on(key)))
        // un-picking the last limb on a gait row clears the 1–5 grade and the findings that need a limb
        val row = key.substringBefore("|")
        if (row in gaitKeys && row != "rein" && key.substringAfter("|") in Cfg.LIMB_KEYS && Cfg.LIMB_KEYS.none { nv.on("$row|$it") }) {
            val t = nv.t.mapValues { (k, on) ->
                on && !(k.startsWith("$row|") && k.substringAfter("|").let { it !in Cfg.LIMB_KEYS && it !in Cfg.NO_LIMB_OBS })
            }
            nv.copy(t = t, s = if ((nv.s[row] ?: 0) > 0) nv.s - row else nv.s)
        } else nv
    }

    fun setTag(key: String, on: Boolean) = edit { v -> v.copy(t = v.t + (key to on)) }

    fun togglePace(key: String, pace: String) = edit { v ->
        v.copy(pc = v.pc + (key to if (v.pc[key] == pace) "" else pace))
    }

    fun addExtra(key: String) = edit { v -> v.copy(x = v.x + (key to (v.x[key].orEmpty() + Extra()))) }

    private fun editExtra(key: String, i: Int, f: (Extra) -> Extra) = edit { v ->
        val list = v.x[key].orEmpty().toMutableList()
        if (i in list.indices) list[i] = f(list[i])
        v.copy(x = v.x + (key to list))
    }

    fun setExtraLimb(key: String, i: Int, limb: String) = editExtra(key, i) {
        val l = if (it.l == limb) "" else limb
        it.copy(
            l = l, s = if (l.isEmpty() && (it.s ?: 0) > 0) null else it.s,
            f = if (l.isEmpty()) it.f.filterKeys { k -> k in Cfg.NO_LIMB_OBS } else it.f,
        )
    }
    fun setExtraScore(key: String, i: Int, s: Int) = editExtra(key, i) { if (s > 0 && it.l.isEmpty()) it else it.copy(s = s) }
    fun toggleExtraFinding(key: String, i: Int, f: String) = editExtra(key, i) { it.copy(f = it.f + (f to (it.f[f] != true))) }
    fun removeExtra(key: String, i: Int) = edit { v ->
        v.copy(x = v.x + (key to v.x[key].orEmpty().filterIndexed { j, _ -> j != i }))
    }

    fun toggleModality(m: String) = edit { v -> v.copy(m = if (m in v.m) v.m - m else v.m + m) }
    fun setTreatmentNotes(t: String) = edit { it.copy(n = t) }
    /** Not through edit(): the box is on the Palpation page but doesn't mean palpation has been done. */
    fun setRecentUpdates(t: String) { cur = cur.copy(ru = t); revision++ }
    fun setConfNotes(t: String) = edit { it.copy(cn = t) }
    /** Star or unstar a finding as a key finding (leads the owner summary). */
    fun toggleKey(key: String) = edit { v -> v.copy(kf = if (key in v.kf) v.kf - key else v.kf + key) }

    fun setMuscleNote(key: String, t: String) = edit { v -> v.copy(mn = if (t.isBlank()) v.mn - key else v.mn + (key to t)) }

    fun togglePlan(item: String) = edit { v -> v.copy(pl = if (item in v.pl) v.pl - item else v.pl + item) }
    fun setPlanLong(item: String, t: String) = edit { v -> v.copy(pt = v.pt + (item to t)) }
    fun setPlanOften(item: String, t: String) = edit { v -> v.copy(po = v.po + (item to t)) }
    fun setPlanReps(item: String, t: String) = edit { v -> v.copy(pr = v.pr + (item to t)) }
    fun setPlanSets(item: String, t: String) = edit { v -> v.copy(ps = v.ps + (item to t)) }

    /** Adds a new item to the library and ticks it for today. */
    fun addPlanItem(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (planLibrary.none { it.equals(t, true) }) {
            planLibrary = planLibrary + t
            planStore.save(planLibrary)
        }
        val item = planLibrary.first { it.equals(t, true) }
        if (item !in cur.pl) togglePlan(item)
    }

    fun removePlanItem(item: String) {
        planLibrary = planLibrary - item
        planStore.save(planLibrary)
        planStore.markRemoved(item)
    }

    /** Re-check in [weeks] weeks from the visit; 0 clears it. */
    fun setRecheckWeeks(weeks: Int) = edit { v ->
        v.copy(rc = if (weeks <= 0) "" else visitDate.plusWeeks(weeks.toLong()).toString())
    }

    // ------------------------------------------------------------ branding

    fun updateBrand(b: Brand) {
        brand = b
        brandStore.save(b)
    }

    // ------------------------------------------------------------ backup

    fun backupJson(): String = Json.backup(patients)

    fun backupFileName() = "equine-physio-backup-" + java.time.LocalDate.now() + ".json"

    fun exportTo(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(backupJson().toByteArray()) }
                }
                val n = patients.count { !it.demo }
                markBackedUp()
                "Backup saved: $n patient${if (n == 1) "" else "s"}. Keep it somewhere safe; it is plain text."
            } catch (e: Exception) {
                "Could not create the file."
            }
        }
    }

    fun importFrom(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            message = try {
                val text = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }
                importText(text)
            } catch (e: Exception) {
                "That file could not be read as a backup."
            }
        }
    }

    fun importText(text: String): String {
        val incoming = Json.parseBackup(text)
        val (merged, n) = mergePatients(patients, incoming)
        if (n > 0) persist(merged)
        return "Imported $n patient${if (n == 1) "" else "s"}" +
            if (incoming.size > n) " (${incoming.size - n} already up to date)." else "."
    }
}

/** Direction of change since the last visit. MIXED = one score better, another worse. */
enum class Trend {
    NONE, BETTER, WORSE, MIXED;
    companion object {
        fun of(deltas: List<Int>): Trend {
            val up = deltas.any { it > 0 }; val down = deltas.any { it < 0 }
            // mixed (one better, one worse) shows no badge for now
            return when { up && down -> NONE; up -> WORSE; down -> BETTER; else -> NONE }
        }
    }
}

/** How "bad" a score is, so a lower number is always better: neck reach is reversed, tone counts either way from normal. */
fun badness(key: String, v: Int): Int = when {
    key.startsWith("cerv") -> if (v == 0) 0 else 3 - v
    key.startsWith("tn_") -> kotlin.math.abs(v)
    else -> v
}
