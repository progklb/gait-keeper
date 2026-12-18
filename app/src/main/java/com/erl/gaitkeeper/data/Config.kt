package com.erl.gaitkeeper.data

/**
 * Species configuration ported from the prototype's arrays (REG, EPAX, HYP, TS, RJ, CF,
 * JOINTS, GR and the finding lists). Keys are the storage contract: never rename them,
 * or existing backups stop lining up.
 *
 * Coordinates are in the prototype's SVG viewBox units (lateral 400x230, dorsal/ventral
 * 300x560, tendon 370x668) and were placed by eye on the owner's artwork.
 */
object Cfg {
    // ---- finding lists ----
    val TAGS = listOf("heat", "swelling", "spasm", "trigger point", "taut band", "hypertoned", "hypotoned", "cut/wound")
    val TAIL_TAGS = listOf("heat", "swelling", "hypotoned", "cut/wound")
    /** Gait findings tied to the leg picked (dishing and hock wobble are added for fore / hind legs). */
    val LIMB_OBS = listOf("head nod", "hip hike", "short stride", "toe drag", "wide hoof placement")

    /** General gait findings: about the whole horse, ticked without picking a leg. */
    val GENERAL_OBS = listOf("drifting", "plaiting", "high head carriage", "low head carriage", "holds back rigid")
    val OBS = LIMB_OBS + GENERAL_OBS

    /** Gait findings that can be ticked without picking a limb; every other one needs a limb first. */
    val NO_LIMB_OBS = GENERAL_OBS.toSet()
    val OBSR = listOf("resists", "hollows back", "drags hoof", "uneven steps")
    /** Findings on the spine-from-above levels (ROM page) that have no list of their own. */
    const val SPINE_PAIN = "pain/discomfort"
    val DTAGS = listOf("heat", "swelling", "thickening", SPINE_PAIN)
    val TCF = listOf("painful on mobilisation", "asymmetry higher", "asymmetry cranial displacement", "asymmetry caudal displacement")
    val SIF = listOf("clunk", "pain on compression testing", "heat", "swelling")
    val TTAGS = listOf("heat", "swelling", "thickening", "pain on stretch", "cut/wound")
    val ENDF = listOf("soft", "firm", "painful", "crepitus")
    /** Back movements (thoracic lift, lateral flexion, pelvic flexion) use their own findings instead of end-feel. */
    val BACK_MOVES = setOf("thlift", "latflex", "pelflex")
    val BACK_F = listOf("resistant", "painful", "crepitus")
    val ENDF_ALL = ENDF + "resistant"
    fun endf(jointKey: String) = if (jointKey in BACK_MOVES) BACK_F else ENDF
    val FT = listOf("upright pastern", "long sloping pastern", "short pastern")
    /** Hoof conformation findings: ticked from the hoof markers on the palpation maps (stored as cf_fetF/cf_fetH keys). */
    val HOOF_FT = listOf("toe-in", "toe-out", "under-run heels", "long toe", "sheared heel", "wall flare", "boxy",
        "positive to hoof-testers", "heel sensitivity")
    val MODS = listOf("PEMF", "Tape", "Manual Therapy", "Cupping", "Shockwave", "Laser", "TENS", "Equissage")
    val CERV = listOf("", "to shoulder", "to girth", "to flank")
    val LIMB_KEYS = listOf("LF", "RF", "LH", "RH")
    val SCALE_NAMES = listOf("None", "Mild", "Moderate", "Marked")
    /** Muscle tone grades: -1 low, 0 normal, +1..+4 raised. +4 (added Dec 2026) = extreme tension. Stored as the value, not an index. */
    const val TONE_MAX = 4
    val TONE_NAMES = listOf("Mild", "Moderate", "Marked", "Extreme")

    // ---- gait rows ----
    data class GaitRow(val key: String, val label: String, val obs: List<String>? = null)
    val GR = listOf(
        GaitRow("walk", "Walk in hand (straight)"),
        GaitRow("trotS", "Trot in hand (straight)"),
        GaitRow("lungeL", "Circle – left rein"),
        GaitRow("lungeR", "Circle – right rein"),
        GaitRow("rein", "Rein back", OBSR),
        GaitRow("ridden", "Ridden (if seen)"),
    )

    // ---- lateral palpation ----
    data class Region(val key: String, val label: String, val x: Float, val y: Float)
    val REG = listOf(
        Region("mandible", "Masseter", 361f, 60f),
        Region("uneck", "Upper neck", 346f, 24f), Region("mneck", "Mid neck", 322f, 34f),
        Region("lneck", "Lower neck", 301f, 49f), Region("newreg", "Distal Sling", 281f, 77f),
        Region("shoulder", "Triceps", 248f, 92f), Region("lats", "Latissimus", 229f, 63f),
        Region("withers", "Proximal Sling", 270f, 32f), Region("thoracic", "Caudal Trapezius", 232f, 36f),
        Region("thor3", "Thoracic epaxials", 196f, 36f), Region("lumbar", "Lumbar Epaxials", 160f, 34f),
        Region("hipflex", "Hip flexors", 130f, 72f), Region("gluteal", "Gluteals", 120f, 38f),
        Region("tail", "Tail", 62f, 66f), Region("hamstring", "Proximal hamstrings", 98f, 70f),
        Region("hamstringD", "Distal hamstrings", 128f, 114f),
        // underside muscles (were on the ventral map); h_add keeps its old key so earlier scores carry over
        Region("h_pecD", "Descending pectorals", 292f, 116f), Region("h_pecA", "Ascending pectorals", 236f, 120f),
        Region("h_abd", "Abdominals", 185f, 81f), Region("h_add", "Adductors", 98f, 120f),
    )

    /** Lateral regions that get a free-text box for naming the exact muscles (physio report only). */
    val NOTE_REGIONS = setOf("uneck", "mneck", "lneck", "withers", "newreg", "thor3", "lumbar", "gluteal",
        "hamstring", "hamstringD", "h_add", "hipflex", "h_abd")

    /** Palpation score keys that no longer have a place on any map (old ventral map, TMJ now on ROM). */
    val RETIRED_VENTRAL = listOf("pec", "rec", "obl", "ilp").flatMap { id -> listOf("L", "R").map { "p_h_${id}_$it" } } +
        listOf("p_tmj_L", "p_tmj_R")

    /** Hoof markers on the palpation maps; id matches the conformation point that stores the findings. */
    data class Hoof(val id: String, val label: String, val x: Float, val y: Float)
    val HOOVES = listOf(Hoof("fetF", "Fore hoof", 201f, 216f), Hoof("fetH", "Hind hoof", 175f, 217f))

    /** Joints palpated on the lateral maps: findings only, stored as ticks under pj_<key>_<side>. */
    data class PalpJoint(val key: String, val label: String, val x: Float, val y: Float, val tags: List<String>)
    private fun jointTags(vararg own: String) =
        listOf("effusion", "reactive to palpation", "heat", "soft tissue swelling") + own + listOf("bony enlargement", "crepitus", "cut/wound")
    val PJ = listOf(
        PalpJoint("carpus", "Carpus", 234f, 171f, jointTags("carpal sheath effusion")),
        PalpJoint("fetF", "Fore fetlock", 216f, 192f, jointTags("windgalls", "annular ligament thickening")),
        PalpJoint("stifle", "Stifle", 152f, 109f, jointTags("patellar ligament thickening", "patella catching")),
        PalpJoint("hock", "Hock", 136f, 161f, jointTags("thoroughpin", "capped hock", "curb")),
        PalpJoint("fetH", "Hind fetlock", 158f, 190f, jointTags("windgalls", "annular ligament thickening")),
    )

    // ---- dorsal (EPAX) and ventral (HYP) maps ----
    data class Spinal(
        val id: String, val short: String, val long: String, val bilateral: Boolean,
        val tags: List<String>? = null, val y: Float, val offset: Float,
    ) {
        val sides get() = if (bilateral) listOf("L", "R") else listOf("C")
    }
    val EPAX = listOf(
        Spinal("c12", "C1-C2/Poll", "C1-C2 / Poll", true, null, 112f, 15f),
        Spinal("c34", "C3-4", "C3-4", true, null, 148f, 15f),
        Spinal("c56", "C5-6", "C5-6", true, null, 184f, 15f),
        Spinal("wi", "Withers", "Withers (T2–T8)", false, null, 235f, 0f),
        Spinal("t1", "T9–13", "Mid-thoracic (T9–T13)", false, null, 280f, 0f),
        Spinal("t2", "T14–18", "Caudal thoracic (T14–T18)", false, null, 325f, 0f),
        Spinal("lu", "L1-3", "Lumbar L1-3", false, null, 358f, 0f),
        Spinal("lu2", "L4-6", "Lumbar L4-6", false, null, 388f, 0f),
        Spinal("tc", "Tuber coxae", "Tuber coxae (point of hip)", true, TCF, 426f, 40f),
        Spinal("ts", "Tuber sacrale", "Tuber sacrale", true, TCF, 459f, 22f),
        Spinal("si", "SI joint", "Sacroiliac (SI) joint", false, SIF, 494f, 0f),
    )
    val HYP = listOf(
        Spinal("pec", "Pectorals", "Pectorals", true, null, 245f, 26f),
        Spinal("rec", "Rectus abd.", "Rectus abdominis", true, null, 290f, 17f),
        Spinal("obl", "Obliques", "Oblique abdominals", true, null, 335f, 44f),
        Spinal("ilp", "Iliopsoas", "Iliopsoas", true, null, 375f, 22f),
        Spinal("add", "Adductors", "Adductors", true, null, 420f, 22f),
    )

    // ---- tendons ----
    data class Limb(val key: String, val label: String)
    val LIMBS = listOf(Limb("LF", "Left fore"), Limb("RF", "Right fore"), Limb("LH", "Left hind"), Limb("RH", "Right hind"))
    data class Structure(val key: String, val label: String, val x: Float, val y: Float, val short: String = key)
    val TS = listOf(
        Structure("DDFT", "Deep digital flexor tendon (DDFT)", 158f, 587f),
        Structure("SDFT", "Superficial digital flexor tendon (SDFT)", 243f, 200f),
        Structure("SL", "Suspensory ligament (SL)", 228f, 409f),
        Structure("EXT", "Extensor tendon (common / long digital)", 170f, 290f, "extensor tendon"),
    )
    /** Where along a tendon the finding is: stored as tags on the structure's key. */
    val TLOC = listOf("proximal", "middle", "distal")
    /** Where options for one structure: the suspensory also has its branches. */
    fun tloc(key: String) = if (key == "SL") TLOC + "branches" else TLOC

    // ---- ROM ----
    data class Joint(val key: String, val label: String, val x: Float, val y: Float)
    val RJ = listOf(
        Joint("cerv", "Neck - lateral flexion", 320f, 44f), Joint("tmj", "TMJ", 372f, 36f), Joint("jaw", "Jaw mobility", 368f, 66f),
        Joint("latflex", "Lateral Tx-Lx Flexion", 180f, 46f), Joint("shoulder", "Shoulder", 260f, 92f),
        Joint("carpus", "Carpus", 234f, 171f), Joint("fetF", "Fetlock - fore", 211f, 201f),
        Joint("hip", "Hip", 119f, 78f), Joint("stifle", "Stifle", 144f, 115f),
        Joint("hock", "Hock", 136f, 161f), Joint("fetH", "Fetlock - hind", 172f, 202f),
        // level with lateral Tx-Lx flexion, same spacing in front and behind
        Joint("thlift", "Thoracic lift", 222f, 46f), Joint("pelflex", "Pelvic flexion", 125f, 46f),
    )
    /** ROM items graded once for the horse, not per side (shown on both maps, stored as key + "C"). */
    val RJ_MID = setOf("thlift", "pelflex")
    fun romKey(key: String, side: String) = key + if (key in RJ_MID) "C" else side
    data class ReportJoint(val key: String, val label: String)
    val JOINTS = listOf(
        ReportJoint("fetF", "Fetlock – fore"), ReportJoint("fetH", "Fetlock – hind"),
        ReportJoint("carpus", "Carpus"), ReportJoint("shoulder", "Shoulder"), ReportJoint("hip", "Hip"),
        ReportJoint("stifle", "Stifle"), ReportJoint("hock", "Hock"),
        ReportJoint("latflex", "Lateral Tx-Lx flexion"), ReportJoint("jaw", "Jaw mobility"), ReportJoint("tmj", "TMJ"),
    )

    // ---- conformation ----
    data class ConfPoint(val id: String, val label: String, val x: Float, val y: Float, val tags: List<String>) {
        val bilateral get() = id in CF_MID
    }
    val CF_MID = setOf("neck", "wit", "back", "loin", "croup")
    val CF = listOf(
        ConfPoint("neck", "Neck / neck set", 320f, 44f, listOf("high set", "low set", "ewe neck", "thick throatlatch", "short neck", "long neck")),
        ConfPoint("wit", "Withers", 270f, 32f, listOf("low withers", "high prominent withers", "flat withers")),
        ConfPoint("back", "Back", 196f, 36f, listOf("long back", "short back", "roach back", "sway back")),
        ConfPoint("loin", "Loin / coupling", 160f, 34f, listOf("long loin", "weak coupling", "roach loin")),
        ConfPoint("croup", "Croup / hindquarter", 120f, 44f, listOf("steep croup", "flat croup", "sloping croup", "narrow hindquarters", "hindquarter asymmetry")),
        ConfPoint("sh", "Shoulder", 262f, 92f, listOf("upright shoulder", "sloping shoulder", "short shoulder")),
        ConfPoint("carp", "Carpus", 234f, 171f, listOf("offset (bench) knee", "calf knee (back at the knee)", "over at the knee", "carpal valgus", "carpal varus")),
        ConfPoint("fetF", "Fore fetlock / pastern", 211f, 201f, FT),
        ConfPoint("stif", "Stifle", 144f, 115f, listOf("straight hind limb", "upright stifle")),
        ConfPoint("hock", "Hock", 136f, 161f, listOf("sickle hock", "straight hock", "cow hock", "post-legged", "small hock", "bowed hock")),
        ConfPoint("fetH", "Hind fetlock / pastern", 172f, 202f, FT),
    )

    fun sideName(s: String) = if (s == "L") "Left" else "Right"
}
