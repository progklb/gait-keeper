package com.erl.gaitkeeper.logic

import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.data.Patient
import com.erl.gaitkeeper.data.Visit
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Simple progress measures shared by the Patients page and the owner summary. */
object Progress {
    private val gaitKeys = Cfg.GR.map { it.key }.toSet()

    /** One number per visit: gait grades plus every palpation score. Lower is better. */
    fun total(v: Visit): Int = v.s.entries.sumOf { (k, n) -> if (k in gaitKeys || k.startsWith("p_")) n else 0 }

    /** How many visits in a row (counting back from the latest) scored lower than the one before. */
    fun mendStreak(visits: List<Visit>): Int {
        var n = 0
        for (i in visits.size - 1 downTo 1) {
            if (total(visits[i]) < total(visits[i - 1])) n++ else break
        }
        return n
    }

    /** The re-check date set at the latest visit, if any. */
    fun recheckDate(p: Patient): LocalDate? =
        p.visits.lastOrNull()?.rc?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Patients whose re-check is overdue or due within [days] days, soonest first, with days until due (negative = overdue). */
    fun dueSoon(ps: List<Patient>, today: LocalDate = LocalDate.now(), days: Int = 14): List<Pair<Patient, Long>> =
        ps.mapNotNull { p -> recheckDate(p)?.let { p to ChronoUnit.DAYS.between(today, it) } }
            .filter { it.second <= days }
            .sortedBy { it.second }

    fun matches(p: Patient, q: String): Boolean {
        val t = q.trim()
        return t.isEmpty() || listOf(p.name, p.owner, p.breed, p.disc).any { it.contains(t, ignoreCase = true) }
    }
}
