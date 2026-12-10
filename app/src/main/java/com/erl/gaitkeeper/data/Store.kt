package com.erl.gaitkeeper.data

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * Durable local store: every patient (with all visits embedded) in one JSON file in the
 * app's private files folder. That folder sits behind the device lock and Android's
 * file-based encryption, and is excluded from cloud backup (see the manifest).
 * Writes go to a temp file first and are then renamed, so a crash never leaves half a file.
 */
class PatientStore(private val dir: File) {
    private val file get() = File(dir, "patients.json")

    fun load(): List<Patient> = try {
        if (file.exists()) Json.patientsFromArray(JSONArray(file.readText())) else emptyList()
    } catch (e: Exception) {
        // Keep the unreadable file for recovery rather than overwriting it.
        file.copyTo(File(dir, "patients.corrupt-${System.currentTimeMillis()}.json"), overwrite = true)
        emptyList()
    }

    fun saveAll(ps: List<Patient>) {
        val tmp = File(dir, "patients.json.tmp")
        tmp.writeText(Json.patientsToArray(ps.filter { !it.demo }).toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}

/** Practice name and contact details for the PDF header, remembered on this device. */
data class Brand(val name: String = "", val contact: String = "")

class BrandStore(context: Context) {
    private val prefs = context.getSharedPreferences("eq_brand_v1", Context.MODE_PRIVATE)
    fun load() = Brand(prefs.getString("n", "") ?: "", prefs.getString("c", "") ?: "")
    fun save(b: Brand) = prefs.edit().putString("n", b.name).putString("c", b.contact).apply()
}

/**
 * The plan library: ready-made home exercises and advice that can be ticked into a visit's plan.
 * Starts with common items; the user can add their own or remove any. Kept on this device.
 */
class PlanStore(context: Context) {
    private val prefs = context.getSharedPreferences("eq_plans_v1", Context.MODE_PRIVATE)
    /**
     * The saved list (with old names updated), plus any built-in item added in a later version
     * that the user hasn't removed. Removed built-ins are remembered so they don't come back.
     */
    fun load(): List<String> {
        val saved = prefs.getString("items", null)?.let { s ->
            try { JSONArray(s).let { a -> (0 until a.length()).map { RENAMED[a.getString(it)] ?: a.getString(it) } } } catch (e: Exception) { null }
        } ?: return DEFAULTS
        val removed = prefs.getStringSet("removed", emptySet()).orEmpty()
        return saved.distinct() + DEFAULTS.filter { it !in saved && it !in removed }
    }
    fun markRemoved(item: String) {
        prefs.edit().putStringSet("removed", prefs.getStringSet("removed", emptySet()).orEmpty() + item).apply()
    }
    fun save(items: List<String>) = prefs.edit().putString("items", JSONArray(items).toString()).apply()

    companion object {
        /** Earlier default names, renamed now that how long / how often are set per visit. */
        private val RENAMED = mapOf("Hand walking 10–15 min daily" to "Hand walk", "Carrot stretches daily" to "Carrot stretches",
            "Raised pole work" to "Raised walk poles",
            "Lunge walk and trot, both reins" to "Long line",
            "Rest for a few days, then light work" to "Rest",
            "Cold hose after work" to "Cold hose",
        )

        /** Quick picks for how long and how often; any text can also be typed. */
        val HOW_LONG = listOf("5 min", "10 min", "15 min", "20 min", "30 min", "1 week", "2 weeks")
        val REPS = listOf("3", "5", "8", "10", "15", "20")
        val SETS = listOf("1", "2", "3", "4")
        val HOW_OFTEN = listOf("daily", "twice daily", "every other day", "3× a week", "before work", "after work")

        /** Exercises that take reps and sets; other items only take how long / how often. */
        val WITH_REPS = setOf("Carrot stretches", "Raised walk poles", "Tummy lift", "Shoulder circles", "Hind leg circles")

        /** Advice items with no dose boxes at all. */
        val NO_DOSE = setOf("Check saddle fit", "Farrier review", "Vet check advised")

        /** Items that only take "How long", with their own quick picks. */
        val LONG_ONLY = mapOf("Rest" to listOf("1 day", "3 days", "1 week"), "Reduce workload" to listOf("3 days", "1 week", "2 weeks"))

        val DEFAULTS = listOf(
            "Hand walk", "Carrot stretches", "Raised walk poles", "Tummy lift", "Shoulder circles", "Hind leg circles", "Balance pads", "In-hand hill work",
            "Long line", "Light hacking only", "Reduce workload", "Rest",
            "Return to normal work", "Cold hose", "Check saddle fit", "Farrier review", "Vet check advised",
        )
    }
}

/** "Bella", the prototype's demo patient with four invented visits. Never stored. */
object Demo {
    private fun mk(a: IntArray, d: String, m: List<String>, pc: Map<String, String>): Visit {
        val k = listOf("trotS", "lungeL", "lungeR", "walk", "p_thoracic_L", "p_thoracic_R", "p_lumbar_L", "p_lumbar_R", "cervL", "cervR", "hockL", "hockR")
        val s = k.mapIndexed { i, key -> key to a[i] }.toMap().toMutableMap()
        s["p_gluteal_L"] = a[4] - 1
        s["p_croup_L"] = a[6] - 1
        s["p_neck_L"] = if (a[8] == 1) 2 else 1
        return Visit(d = d, s = s, m = m, pc = pc)
    }

    val visits = listOf(
        mk(intArrayOf(3, 3, 2, 1, 3, 2, 3, 2, 1, 2, 1, 2), "12 Oct", listOf("Manual Therapy", "Laser"), mapOf("lungeL" to "trot", "lungeR" to "trot")),
        mk(intArrayOf(3, 2, 2, 1, 3, 2, 2, 2, 1, 2, 1, 2), "26 Oct", listOf("Manual Therapy", "Shockwave", "Laser"), mapOf("lungeL" to "trot", "lungeR" to "trot")),
        mk(intArrayOf(2, 2, 2, 1, 2, 2, 2, 1, 2, 2, 2, 2), "9 Nov", listOf("Shockwave", "Equissage", "Manual Therapy"), mapOf("lungeL" to "trot", "lungeR" to "walk")),
        mk(intArrayOf(2, 2, 1, 0, 2, 1, 2, 1, 2, 2, 2, 2), "23 Nov", listOf("Manual Therapy", "Tape", "PEMF"), mapOf("lungeL" to "trot", "lungeR" to "trot")),
    )

    val patient = Patient(
        id = "demo", name = "Bella (demo)", breed = "TB mare", age = "11 y", disc = "Dressage",
        sex = "mare", visits = visits, demo = true,
    )
}
