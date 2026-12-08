package com.erl.gaitkeeper

import com.erl.gaitkeeper.data.Patient

/** Random cheer shown when a visit report is saved. `{n}` becomes the horse's name. */
object Celebrations {
    val messages = listOf(
        "Another horse healed!",
        "Hoof-ray! Report saved.",
        "Neigh-ce work!",
        "{n} says thank you!",
        "That’s one happy horse!",
        "Stable and saved!",
        "Mane event complete!",
        "Giddy-up – on to the next one!",
        "Carrots all round for {n}!",
        "Straight from the horse’s mouth: saved!",
        "You’re a mane-iac for good work!",
        "Trot on, superstar!",
        "Hold your horses… it’s saved!",
        "Another stride in the right direction!",
        "{n} is feeling fetlock-tastic!",
        "Whinny-win!",
    )

    val emojis = listOf("🐴", "🐎", "🥕", "⭐", "💚", "✨", "🏆", "🍎")

    fun pick(p: Patient?): String {
        val name = p?.name?.substringBefore(" (")?.ifBlank { null } ?: "Your patient"
        return messages.random().replace("{n}", name)
    }
}
