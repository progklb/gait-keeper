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
