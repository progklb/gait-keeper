package com.erl.gaitkeeper.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import com.erl.gaitkeeper.AppViewModel
import com.erl.gaitkeeper.PalpView
import com.erl.gaitkeeper.R
import com.erl.gaitkeeper.RomView
import com.erl.gaitkeeper.data.Cfg
import com.erl.gaitkeeper.data.recheckLabel
import com.erl.gaitkeeper.data.PlanStore
import com.erl.gaitkeeper.logic.extraFindings
import com.erl.gaitkeeper.logic.gaitFindings

/** Map beside its detail card on wide screens, stacked on phones. */
@Composable
fun MapDetail(map: @Composable () -> Unit, detail: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 720.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1.25f)) { map() }
                Column(Modifier.weight(1f)) { detail() }
            }
        } else {
            Column { map(); detail() }
        }
    }
}

// ============================================================== Gait

private val LIMB_NAMES = mapOf("LF" to "Left fore", "RF" to "Right fore", "LH" to "Left hind", "RH" to "Right hind")

/**
 * Gait: one card per way of going. Each card runs leg → grade → findings, and folds away to a
 * one-line summary once it's done (tapping "0 Sound" folds it straight away).
 */
@Composable
fun GaitScreen(vm: AppViewModel) {
    var guide by remember { mutableStateOf(false) }
    // which cards are folded, reset for each patient / visit
    val folded = remember(vm.session) { mutableStateMapOf<String, Boolean>() }
    SectionCard(
        "Gait – AAEP lameness 0–5",
        "For each way of going: pick the leg, grade it, then tick what you see. Tap a heading to fold or open it.",
        trailing = { TextButton({ guide = !guide }) { Text(if (guide) "Hide grades" else "What do the grades mean?") } },
    ) {
        AnimatedVisibility(guide, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { GradeList() }
    }
    // Start folded unless last visit noted lameness or a finding on that row; a new patient opens on walk only.
    // Reopening a saved visit opens the rows recorded on that visit.
    val start = remember(vm.session) { if (vm.editIndex != null) vm.cur else vm.prev }
    val first = vm.saved.isEmpty() && vm.editIndex == null
    Cfg.GR.forEach { g ->
        val isFolded = folded[g.key] ?: if (first) g.key != "walk" else !gaitNoted(start, g.key)
        GaitRowCard(vm, g, isFolded) { folded[g.key] = it }
    }
}

/** One-line summary for a folded gait card, e.g. "2/5 LF · head nod, toe drag". */
private fun gaitSummary(cur: com.erl.gaitkeeper.data.Visit, key: String): String {
    val grade = cur.s[key]
    val limbs = Cfg.LIMB_KEYS.filter { cur.on("$key|$it") }
    val obs = gaitFindingsAll(key).filter { cur.on("$key|$it") }
    val extra = cur.x[key].orEmpty().count { it.l.isNotEmpty() }
    val head = when {
        grade == null -> "Not graded"
        grade == 0 && limbs.isEmpty() -> "Sound"
        else -> "$grade/5" + if (limbs.isNotEmpty()) " " + limbs.joinToString("/") else ""
    }
    return listOfNotNull(
        head, obs.takeIf { it.isNotEmpty() }?.joinToString(", "),
        if (extra > 0) "+$extra more limb${if (extra > 1) "s" else ""}" else null,
    ).joinToString(" · ")
}

/** True when [v] recorded lameness (grade 1–5), a leg or any finding on this gait row. */
private fun gaitNoted(v: com.erl.gaitkeeper.data.Visit, key: String): Boolean =
    (v.s[key] ?: 0) > 0 || v.t.any { (k, on) -> on && k.startsWith("$key|") } ||
        v.x[key].orEmpty().any { e -> e.l.isNotEmpty() || (e.s ?: 0) > 0 || e.f.any { it.value } }

private fun gaitFindingsAll(key: String) = (Cfg.GR.first { it.key == key }.obs ?: Cfg.OBS) + listOf("dishing", "hock wobble")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GaitRowCard(vm: AppViewModel, g: Cfg.GaitRow, isFolded: Boolean, setFolded: (Boolean) -> Unit) {
    val cur = vm.cur
    val gk = LocalGk.current
    val hasLimb = Cfg.LIMB_KEYS.any { cur.on("${g.key}|$it") }
    val needsLimb = g.key != "rein"
    val was = if (vm.changed(g.key)) vm.prev.s[g.key] ?: 0 else null
    val summary = gaitSummary(cur, g.key)
    SectionCard {
        // heading: title, change note and summary; tap to fold / open
        Row(
            Modifier.fillMaxWidth().clickable { setFolded(!isFolded) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.label, style = MaterialTheme.typography.titleMedium)
                    if (cur.isKey(g.key)) Text("  ★ Key finding", style = MaterialTheme.typography.labelLarge, color = KEY_GOLD)
                    if (was != null) WasNote(was, cur.s[g.key] ?: 0, Modifier.padding(start = 10.dp))
                }
                Text(
                    summary, style = MaterialTheme.typography.bodySmall,
                    color = if (summary == "Not graded") gk.muted else MaterialTheme.colorScheme.primary,
                    fontWeight = if (summary == "Not graded") null else FontWeight.SemiBold,
                )
            }
            Text(if (isFolded) "Open ▾" else "Fold ▴", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        AnimatedVisibility(!isFolded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 10.dp)) {
                if (g.key.startsWith("lunge")) {
                    StepLabel("Pace")
                    Toggle(listOf("walk" to "Walk", "trot" to "Trot"), cur.pc[g.key].orEmpty(), { vm.togglePace(g.key, it) })
                }
                StepLabel("Leg", if (hasLimb) "Use “+ Add another leg” below if more than one." else "Pick a leg to grade 1–5" + if (needsLimb) " and tick findings." else ".")
                val chosen = Cfg.LIMB_KEYS.firstOrNull { cur.on("${g.key}|$it") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Cfg.LIMB_KEYS.forEach { l ->
                        Pill(
                            LIMB_NAMES[l] ?: l, cur.on("${g.key}|$l"), { vm.toggleTag("${g.key}|$l") },
                            onColor = gk.accent2, enabled = chosen == null || chosen == l, small = true, minWidth = 0,
                        )
                    }
                }
                StepLabel("Grade")
                ScoreRow(
                    cur.s[g.key], 5,
                    { v ->
                        val wasSound = cur.s[g.key] == 0
                        vm.toggleScore(g.key, v)
                        if (v == 0 && !wasSound && !hasLimb) setFolded(true)
                    },
                    labels = listOf("0 Sound", "1", "2", "3", "4", "5"),
                    isEnabled = { it == 0 || hasLimb },
                )
                if (needsLimb) {
                    StepLabel("General findings", "No leg needed.")
                    ChipFlow(Cfg.GENERAL_OBS, { cur.on("${g.key}|$it") }, { vm.toggleTag("${g.key}|$it") })
                    AnimatedVisibility(cur.on("${g.key}|drifting")) {
                        Column {
                            StepLabel("Drifting the hindquarter to")
                            Toggle(listOf("left" to "Left", "right" to "Right"), cur.pc["${g.key}|drift"].orEmpty(), { vm.togglePace("${g.key}|drift", it) })
                        }
                    }
                }
                StepLabel(if (needsLimb) "Leg findings" else "Findings", if (needsLimb && !hasLimb) "Pick a leg first." else null)
                ChipFlow(
                    gaitFindings(cur, g.key), { cur.on("${g.key}|$it") }, { vm.toggleTag("${g.key}|$it") },
                    { !needsLimb || hasLimb || cur.on("${g.key}|$it") },
                )

                cur.x[g.key].orEmpty().forEachIndexed { i, e ->
                    Column(
                        Modifier.padding(top = 14.dp)
                            .drawBehind { drawRect(gk.accent2, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }
                            .padding(start = 13.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Another leg", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton({ vm.removeExtra(g.key, i) }) { Text("Remove", color = gk.accent2) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Cfg.LIMB_KEYS.forEach { l ->
                                Pill(LIMB_NAMES[l] ?: l, e.l == l, { vm.setExtraLimb(g.key, i, l) }, onColor = gk.accent2, small = true, minWidth = 0)
                            }
                        }
                        StepLabel("Grade")
                        ScoreRow(e.s, 5, { vm.setExtraScore(g.key, i, it) }, labels = listOf("0 Sound", "1", "2", "3", "4", "5"), isEnabled = { it == 0 || e.l.isNotEmpty() })
                        StepLabel(if (g.key == "rein") "Findings" else "Leg findings")
                        ChipFlow(
                            // general findings ticked here on older visits stay visible so they can be unticked
                            extraFindings(g.key, e.l) + Cfg.GENERAL_OBS.filter { e.f[it] == true && g.key != "rein" },
                            { e.f[it] == true }, { vm.toggleExtraFinding(g.key, i, it) },
                            { g.key == "rein" || e.l.isNotEmpty() || it in Cfg.NO_LIMB_OBS || e.f[it] == true },
                        )
                    }
                }
                KeyToggle(cur.isKey(g.key), { vm.toggleKey(g.key) })
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ vm.addExtra(g.key) }) { Text("+ Add another leg") }
                    Spacer(Modifier.weight(1f))
                    TextButton({ setFolded(true) }) { Text("Done ▴") }
                }
            }
        }
    }
}

@Composable
private fun StepLabel(title: String, hint: String? = null) {
    Row(Modifier.padding(top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        if (hint != null) Text("  $hint", style = MaterialTheme.typography.bodySmall, color = LocalGk.current.muted)
    }
}

private val AAEP_GRADES = listOf(
    "Sound. No lameness seen under any circumstances.",
    "Hard to see and not consistent, whatever the conditions (ridden, circling, slopes, hard ground).",
    "Hard to see at walk or trot in a straight line, but consistent in certain conditions (ridden, circling, slopes, hard ground).",
    "Consistently seen at trot under all conditions.",
    "Obvious at walk.",
    "Bears minimal weight when moving or standing, or cannot move at all.",
)

@Composable
private fun GradeList() {
    val gk = LocalGk.current
    Column(Modifier.padding(top = 4.dp)) {
        AAEP_GRADES.forEachIndexed { grade, text ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.width(28.dp).background(gk.accent2.copy(alpha = 0.15f), MaterialTheme.shapes.small).padding(vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("$grade", style = MaterialTheme.typography.labelLarge, color = gk.accent2) }
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

// ============================================================== Conformation

@Composable
fun ConformationScreen(vm: AppViewModel) {
    // both sides on one page; tap a point to tick findings in a popup (midline points are shared by both maps)
    val cur = vm.cur
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }  // side to point id
    fun key(id: String, side: String) = "cf_" + id + if (id in Cfg.CF_MID) "" else side
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        val side: @Composable (String, Modifier) -> Unit = { sd, m ->
            SectionCard("${Cfg.sideName(sd)} side", "Tap a point. Each marker shows how many findings are ticked.", modifier = m) {
                BodyMap(
                    R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, sd == "L",
                    Cfg.CF.map { r ->
                        val n = r.tags.count { cur.on(key(r.id, sd) + "|" + it) }
                        MapMarker(r.id, if (sd == "L") 400 - r.x else r.x, r.y, minOf(3, n), "$n", open == sd to r.id)
                    },
                    { open = sd to it }, "${Cfg.sideName(sd)} side conformation map",
                )
            }
        }
        Column {
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { side("L", Modifier.weight(1f)); side("R", Modifier.weight(1f)) }
            else { side("L", Modifier); side("R", Modifier) }
            Muted("Neck, withers, back, loin and croup are shared by both sides.", Modifier.padding(top = 4.dp, bottom = 10.dp))
            SectionCard("Conformation notes") {
                OutlinedTextField(
                    cur.cn, { vm.setConfNotes(it) }, Modifier.fillMaxWidth().height(140.dp),
                    placeholder = { Text("Overall balance, symmetry, hoof shape, muscling or anything else") },
                )
                Muted("Conformation is not included in the owner summary. Hoof findings are on the Palpation page.", Modifier.padding(top = 8.dp))
            }
        }
    }
    open?.let { (sd, id) ->
        val r = Cfg.CF.first { it.id == id }
        val k = key(r.id, sd)
        androidx.compose.ui.window.Dialog(onDismissRequest = { open = null }) {
            androidx.compose.material3.Surface(
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp,
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(if (r.bilateral) "${r.label} (both sides)" else "${Cfg.sideName(sd)} ${r.label.lowercase()}", style = MaterialTheme.typography.titleLarge)
                    LabeledRow("Findings") { ChipFlow(r.tags, { cur.on("$k|$it") }, { vm.toggleTag("$k|$it") }) }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Spacer(Modifier.weight(1f))
                        androidx.compose.material3.Button({ open = null }) { Text("Done") }
                    }
                }
            }
        }
    }
}

// ============================================================== Palpation

@Composable
fun PalpationScreen(vm: AppViewModel) {
    SectionCard("Recent updates", "Anything that has happened since the last visit. Goes in both reports.") {
        OutlinedTextField(
            vm.cur.ru, { vm.setRecentUpdates(it) }, Modifier.fillMaxWidth(), minLines = 2,
            placeholder = { Text("e.g. slipped at a show, bitten by another horse") },
        )
        if (vm.prev.ru.isNotBlank()) Muted("Last visit (${vm.prev.d}): ${vm.prev.ru.trim()}", Modifier.padding(top = 8.dp))
    }
    BothSidesPalpation(vm)
}

private fun lateralMarkers(vm: AppViewModel, gk: GkColors, side: String, open: String?): List<MapMarker> {
    val fl = side == "L"
    val muscles = Cfg.REG.map { r ->
        val k = "p_${r.key}_$side"
        val v = vm.cur.s[k] ?: 0
        MapMarker(r.key, if (fl) 400 - r.x else r.x, r.y, v, "$v", r.key == open, vm.trend(k, toneKey(k)), toneColor(gk, vm.cur.s[toneKey(k)]), key = vm.cur.isKey(k))
    }
    // hoof markers: number = hoof findings ticked, plain fill (no tone)
    val hooves = Cfg.HOOVES.map { h ->
        val n = Cfg.HOOF_FT.count { vm.cur.on("cf_${h.id}$side|$it") }
        val was = Cfg.HOOF_FT.count { vm.prev.on("cf_${h.id}$side|$it") }
        val tr = if (vm.saved.isEmpty()) com.erl.gaitkeeper.Trend.NONE else com.erl.gaitkeeper.Trend.of(listOf(n - was))
        MapMarker("hoof_${h.id}", if (fl) 400 - h.x else h.x, h.y, 0, "$n", "hoof_${h.id}" == open, tr, fill = if (n > 0) HOOF_SET else gk.score[0])
    }
    // joint markers work the same way
    val joints = Cfg.PJ.map { j ->
        fun count(v: com.erl.gaitkeeper.data.Visit) = j.tags.count { v.on("pj_${j.key}_$side|$it") }
        val n = count(vm.cur)
        val tr = if (vm.saved.isEmpty()) com.erl.gaitkeeper.Trend.NONE else com.erl.gaitkeeper.Trend.of(listOf(n - count(vm.prev)))
        MapMarker("joint_${j.key}", if (fl) 400 - j.x else j.x, j.y, 0, "$n", "joint_${j.key}" == open, tr, fill = if (n > 0) HOOF_SET else gk.score[0], key = vm.cur.isKey("pj_${j.key}_$side"))
    }
    return muscles + joints + hooves
}

private fun lateralTags(key: String) = if (key == "tail") Cfg.TAIL_TAGS else Cfg.TAGS

/** Left and right muscle maps side by side, so both sides are visible at once without a toggle. */
@Composable
private fun BothSidesPalpation(vm: AppViewModel) {
    val gk = LocalGk.current
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }  // side to region key
    var openTendon by remember { mutableStateOf<String?>(null) }  // full key, e.g. p_t_LF_SDFT
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        val left: @Composable (Modifier) -> Unit = { m ->
            SectionCard("Left side", modifier = m) {
                BodyMap(R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, true,
                    lateralMarkers(vm, gk, "L", open?.takeIf { it.first == "L" }?.second), { open = "L" to it }, "Left side map")
            }
        }
        val right: @Composable (Modifier) -> Unit = { m ->
            SectionCard("Right side", modifier = m) {
                BodyMap(R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, false,
                    lateralMarkers(vm, gk, "R", open?.takeIf { it.first == "R" }?.second), { open = "R" to it }, "Right side map")
            }
        }
        Column {
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { left(Modifier.weight(1f)); right(Modifier.weight(1f)) }
            else { left(Modifier); right(Modifier) }
            ToneLegend(showChanged = vm.saved.isNotEmpty())
            Muted("Joint and hoof markers: number = findings ticked.", Modifier.padding(top = 2.dp, bottom = 10.dp))
            val items = listOf("L", "R").flatMap { sd ->
                Cfg.REG.map { r -> "p_${r.key}_$sd" to "${Cfg.sideName(sd)} ${r.label}" } +
                    Cfg.PJ.map { j -> "pj_${j.key}_$sd" to "${Cfg.sideName(sd)} ${j.label.lowercase()}" } +
                    Cfg.HOOVES.map { h -> "cf_${h.id}$sd" to "${Cfg.sideName(sd)} ${h.label.lowercase()}" }
            } + Cfg.LIMBS.flatMap { l -> Cfg.TS.map { t -> "p_t_${l.key}_${t.key}" to "${l.label} ${t.label}" } }
            val onOpen: (String) -> Unit = { k ->
                when {
                    k.startsWith("p_t_") -> openTendon = k
                    k.startsWith("pj_") -> open = k.takeLast(1) to "joint_" + k.removePrefix("pj_").dropLast(2)
                    k.startsWith("cf_") -> open = k.takeLast(1) to "hoof_" + k.removePrefix("cf_").dropLast(1)
                    else -> open = k.takeLast(1) to k.removePrefix("p_").dropLast(2)
                }
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TendonCard(vm, openTendon, { openTendon = it }, Modifier.weight(0.85f))
                RecordedCard(vm, items, onOpen, Modifier.weight(1.15f))
            } else {
                TendonCard(vm, openTendon, { openTendon = it }, Modifier)
                RecordedCard(vm, items, onOpen, Modifier)
            }
        }
    }
    openTendon?.let { TendonDialog(vm, it) { openTendon = null } }
    open?.let { (sd, key) ->
        if (key.startsWith("hoof_")) {
            val h = Cfg.HOOVES.first { "hoof_${it.id}" == key }
            FindingsDialog(vm, "${Cfg.sideName(sd)} ${h.label.lowercase()}", "cf_${h.id}$sd", "Hoof conformation", Cfg.HOOF_FT, "These appear under Conformation in the physio report.") { open = null }
        } else if (key.startsWith("joint_")) {
            val j = Cfg.PJ.first { "joint_${it.key}" == key }
            FindingsDialog(vm, "${Cfg.sideName(sd)} ${j.label.lowercase()}", "pj_${j.key}_$sd", "Findings", j.tags, starrable = true) { open = null }
        } else {
            val r = Cfg.REG.first { it.key == key }
            MuscleDialog(vm, "${Cfg.sideName(sd)} ${r.label}", "p_${r.key}_$sd", lateralTags(r.key), notes = r.key in Cfg.NOTE_REGIONS) { open = null }
        }
    }
}

/** Popup with findings to tick and no grade, for a hoof or a joint. */
@Composable
private fun FindingsDialog(vm: AppViewModel, title: String, k: String, row: String, tags: List<String>, note: String? = null, starrable: Boolean = false, onDismiss: () -> Unit) {
    val cur = vm.cur
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp,
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                LabeledRow(row) { ChipFlow(tags, { cur.on("$k|$it") }, { vm.toggleTag("$k|$it") }) }
                if (note != null) Muted(note)
                if (starrable) KeyToggle(cur.isKey(k), { vm.toggleKey(k) })
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.Button(onDismiss) { Text("Done") }
                }
            }
        }
    }
}

/** Score key for a muscle's tone grade: -1 low, 0 normal, 1–4 increased (4 = extreme tension). */
fun toneKey(k: String) = "tn_$k"

/** Marker colour for a tone grade: low = lilac, normal / not graded = pale, +1..+3 = yellow → red, +4 = deep crimson. */
private fun toneColor(gk: GkColors, t: Int?): androidx.compose.ui.graphics.Color {
    return when {
        t == null || t == 0 -> gk.score[0]
        t < 0 -> TONE_LOW
        t >= Cfg.TONE_MAX -> TONE_EXTREME
        else -> gk.score[t.coerceIn(1, 3)]
    }
}

private val HOOF_SET = androidx.compose.ui.graphics.Color(0xFF9ED6D0)
private val TONE_LOW = androidx.compose.ui.graphics.Color(0xFFB8B0E0)
private val TONE_EXTREME = androidx.compose.ui.graphics.Color(0xFF8E1B3A)

/** Key for the muscle maps: colour = tone, number = tenderness. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneLegend(showChanged: Boolean) {
    val gk = LocalGk.current
    Column(Modifier.padding(top = 8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Colour = tone:", fontSize = 12.sp, color = gk.muted, fontWeight = FontWeight.SemiBold)
            listOf(TONE_LOW to "Low", gk.score[0] to "Normal", gk.score[1] to "+1 Mild", gk.score[2] to "+2 Moderate", gk.score[3] to "+3 Marked", TONE_EXTREME to "+4 Extreme").forEach { (c, n) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(c).border(1.dp, gk.line, RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(4.dp))
                    Text(n, fontSize = 12.sp, color = gk.muted)
                }
            }
            if (showChanged) TrendKey()
        }
        Text("Number = tenderness (0–3).", fontSize = 12.sp, color = gk.muted, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Tenderness, tone and findings for one muscle (used in the popup and the step-through panel). */
@Composable
private fun MuscleGrades(vm: AppViewModel, k: String, tags: List<String>) {
    val cur = vm.cur
    val tk = toneKey(k)
    LabeledRow("Tenderness 0–3") { ScoreRow(cur.s[k], 3, { vm.toggleScore(k, it) }) }
    LabeledRow("Tone") {
        ScoreRow(cur.s[tk], Cfg.TONE_MAX, { vm.toggleScore(tk, it) }, min = -1, labels = listOf("Low", "Normal", "+1", "+2", "+3", "+4"))
    }
    Muted("+1 to +4 = raised tone (mild, moderate, marked, extreme tension).")
    // tone now has its own grade, so the old hyper/hypotoned chips only show if already ticked
    val shown = tags.filter { it !in setOf("hypertoned", "hypotoned") || cur.on("$k|$it") }
    LabeledRow("Findings") { ChipFlow(shown, { cur.on("$k|$it") }, { vm.toggleTag("$k|$it") }) }
    KeyToggle(cur.isKey(k), { vm.toggleKey(k) })
}

/** Popup for one muscle: tenderness 0–3, tone, and findings. Opens only when a muscle is tapped. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MuscleDialog(vm: AppViewModel, title: String, k: String, tags: List<String>, notes: Boolean = false, onDismiss: () -> Unit) {
    val cur = vm.cur
    val tk = toneKey(k)
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp,
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                MuscleGrades(vm, k, tags)
                if (notes) {
                    LabeledRow("Which muscles?") {
                        OutlinedTextField(
                            vm.cur.mn[k] ?: "", { vm.setMuscleNote(k, it) }, Modifier.fillMaxWidth(),
                            placeholder = { Text("How well do you remember myology?") }, singleLine = false, maxLines = 3,
                        )
                    }
                    Muted("Goes in the physio report only.")
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.Button(onDismiss) { Text("Done") }
                }
            }
        }
    }
}

/** Side panel listing what's been recorded on this view, so nothing needs to stay open. */
@Composable
private fun RecordedCard(vm: AppViewModel, items: List<Pair<String, String>>, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val cur = vm.cur
    val rows = items.filter { (k, _) -> cur.isKey(k) || (cur.s[k] ?: 0) > 0 || (cur.s[toneKey(k)] ?: 0) != 0 || cur.t.any { (t, on) -> on && t.startsWith("$k|") } || !cur.mn[k].isNullOrBlank() }
    SectionCard("Recorded today", if (rows.isEmpty()) "Nothing yet. Tap a muscle, joint, hoof or tendon." else "Tap a line to change it.", modifier = modifier) {
        rows.forEachIndexed { i, (k, label) ->
            if (i > 0) HorizontalDivider(color = LocalGk.current.line)
            val parts = listOfNotNull(
                (cur.s[k] ?: 0).takeIf { it > 0 }?.let { if (k.startsWith("p_t_")) "pain $it/3" else "tender $it/3" },
                when (val t = cur.s[toneKey(k)]) { null, 0 -> null; -1 -> "low tone"; else -> "tone +$t" },
                cur.t.filter { (t, on) -> on && t.startsWith("$k|") }.keys.map { it.substringAfter("|") }.takeIf { it.isNotEmpty() }?.joinToString(", "),
                cur.mn[k]?.trim()?.ifEmpty { null }?.let { "“$it”" },
            )
            Column(Modifier.fillMaxWidth().clickable { onOpen(k) }.padding(vertical = 8.dp)) {
                KeyTitle(label, cur.isKey(k))
                Muted(parts.joinToString(" · "))
            }
        }
    }
}

/** Tendons & ligaments for one limb at a time; tap a structure to grade it in a popup. */
@Composable
private fun TendonCard(vm: AppViewModel, open: String?, onOpen: (String) -> Unit, modifier: Modifier) {
    val cur = vm.cur
    val limb = vm.tendonLimb
    val mirror = limb.startsWith("R")
    fun k(s: String) = "p_t_${limb}_$s"
    val markers = Cfg.TS.map { s ->
        val v = cur.s[k(s.key)] ?: 0
        MapMarker(s.key, if (mirror) 280 - s.x else s.x, s.y, v, "$v", k(s.key) == open, key = cur.isKey(k(s.key)))
    }
    val lines = Cfg.TS.map { s -> MapLine(if (mirror) 280 - s.x else s.x, s.y, 292f, s.y) }
    val labels = Cfg.TS.map { s -> MapLabel(298f, s.y + 4, s.key, 11f, bold = true) }
    SectionCard("Tendons & ligaments", "Pick a limb, then tap a structure.", modifier = modifier) {
        Toggle(Cfg.LIMBS.map { it.key to it.key }, limb, { vm.tendonLimb = it }, Modifier.padding(bottom = 8.dp))
        BodyMap(
            R.drawable.map_tendon, 370f, 668f, 0f, 0f, 280f, 668f, mirror, markers,
            { onOpen(k(it)) }, "Tendon and ligament map",
            modifier = Modifier.fillMaxWidth(), maxHeight = 520.dp, labels = labels, lines = lines,
        )
        Muted("Number = pain on palpation (0–3).")
    }
}

@Composable
private fun TendonDialog(vm: AppViewModel, kk: String, onDismiss: () -> Unit) {
    val cur = vm.cur
    val limb = kk.removePrefix("p_t_").substringBefore("_")
    val s = Cfg.TS.first { kk.endsWith("_${it.key}") }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp,
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("${Cfg.LIMBS.first { it.key == limb }.label} · ${s.label}", style = MaterialTheme.typography.titleLarge)
                LabeledRow("Where") { ChipFlow(Cfg.tloc(s.key), { cur.on("$kk|$it") }, { vm.toggleTag("$kk|$it") }) }
                LabeledRow("Pain on palpation 0–3") { ScoreRow(cur.s[kk], 3, { vm.setScore(kk, it) }) }
                LabeledRow("Findings") { ChipFlow(Cfg.TTAGS, { cur.on("$kk|$it") }, { vm.toggleTag("$kk|$it") }) }
                KeyToggle(cur.isKey(kk), { vm.toggleKey(kk) })
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.Button(onDismiss) { Text("Done") }
                }
            }
        }
    }
}

// ============================================================== ROM

@Composable
fun RomScreen(vm: AppViewModel) {
    // one page: both lateral sides on top, the dorsal spine and today's list below; tap anything to grade it
    var open by remember { mutableStateOf<String?>(null) }  // score key, e.g. "hockL" or "p_e_c12_L"
    BoxWithConstraints {
        val wide = maxWidth >= 720.dp
        val side: @Composable (String, Modifier) -> Unit = { sd, m ->
            SectionCard("${Cfg.sideName(sd)} side", "Tap a joint.", modifier = m) {
                BodyMap(
                    R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, sd == "L",
                    romMarkers(vm, sd, open), { open = Cfg.romKey(it, sd) }, "${Cfg.sideName(sd)} side joints",
                )
            }
        }
        Column {
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { side("L", Modifier.weight(1f)); side("R", Modifier.weight(1f)) }
            else { side("L", Modifier); side("R", Modifier) }
            ScoreLegend(showChanged = vm.saved.isNotEmpty())
            Muted("0 = moves freely, 3 = marked resistance or pain. Neck marker: S = shoulder, G = girth, F = flank.", Modifier.padding(top = 2.dp, bottom = 10.dp))
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DorsalCard(vm, open, { open = it }, Modifier.weight(0.85f))
                RomRecorded(vm, { open = it }, Modifier.weight(1.15f))
            } else {
                DorsalCard(vm, open, { open = it }, Modifier)
                RomRecorded(vm, { open = it }, Modifier)
            }
        }
    }
    open?.let { RomDialog(vm, it) { open = null } }
}

private fun romMarkers(vm: AppViewModel, sd: String, open: String?) = Cfg.RJ.map { r ->
    val k = Cfg.romKey(r.key, sd)
    val v = vm.cur.s[k] ?: 0
    val neck = r.key == "cerv"
    // neck: 1 = reaches shoulder (most restricted) .. 3 = flank (best)
    val level = if (neck) (if (v != 0) 4 - v else 0) else v
    val label = if (neck) (if (v != 0) "SGF"[(v - 1).coerceIn(0, 2)].toString() else "–") else "$v"
    MapMarker(r.key, if (sd == "L") 400 - r.x else r.x, r.y, level, label, k == open, vm.trend(k), key = vm.cur.isKey(k))
}

@Composable
private fun DorsalCard(vm: AppViewModel, open: String?, onOpen: (String) -> Unit, modifier: Modifier) {
    val markers = mutableListOf<MapMarker>()
    val labels = mutableListOf<MapLabel>()
    val xs = mapOf("L" to -1, "R" to 1, "C" to 0)
    Cfg.EPAX.forEach { r ->
        labels += MapLabel(228f, r.y + 3, r.short, 9f)
        r.sides.forEach { sd ->
            val k = "p_e_${r.id}_$sd"
            val cx = 150f + r.offset * xs.getValue(sd)
            markers += MapMarker(k, cx, r.y, vm.cur.s[k] ?: 0, "${vm.cur.s[k] ?: 0}", k == open, vm.trend(k), key = vm.cur.isKey(k))
            if (r.bilateral) labels += MapLabel(cx, r.y - 15, sd, 8f, center = true, muted = true)
        }
    }
    SectionCard("Spine from above", "Head at the top. Tap a level to grade mobilisation.", modifier = modifier) {
        BodyMap(
            R.drawable.map_dorsal, 300f, 560f, 150f - 127f / 2, 0f, 127f, 560f, false, markers, onOpen,
            "Dorsal spine map", modifier = Modifier.fillMaxWidth(), maxHeight = 520.dp, labels = labels,
        )
    }
}

/** Everything graded on this page today, so nothing is hidden behind a side toggle. */
@Composable
private fun RomRecorded(vm: AppViewModel, onOpen: (String) -> Unit, modifier: Modifier) {
    val cur = vm.cur
    val rows = mutableListOf<Triple<String, String, String>>()  // key, title, summary
    listOf("L", "R").forEach { sd ->
        Cfg.RJ.forEach { r ->
            if (r.key in Cfg.RJ_MID && sd == "R") return@forEach
            val k = Cfg.romKey(r.key, sd)
            val v = cur.s[k] ?: 0
            val ef = Cfg.ENDF_ALL.filter { cur.on("$k|$it") }
            val text = if (r.key == "cerv") (if (v != 0) "nose reaches ${Cfg.CERV[v.coerceIn(1, 3)].removePrefix("to ")}" else "")
            else listOfNotNull(if (v > 0) "$v/3" else null, ef.takeIf { it.isNotEmpty() }?.joinToString(", ")).joinToString(" · ")
            if (text.isNotEmpty() || cur.isKey(k)) rows += Triple(k, if (r.key in Cfg.RJ_MID) r.label else "${Cfg.sideName(sd)} ${r.label}", text)
        }
    }
    Cfg.EPAX.forEach { r ->
        r.sides.forEach { sd ->
            val k = "p_e_${r.id}_$sd"
            val v = cur.s[k] ?: 0
            val t = (r.tags ?: Cfg.DTAGS).filter { cur.on("$k|$it") }
            val text = listOfNotNull(if (v > 0) "$v/3" else null, t.takeIf { it.isNotEmpty() }?.joinToString(", ")).joinToString(" · ")
            if (text.isNotEmpty() || cur.isKey(k)) rows += Triple(k, (if (sd == "C") "" else Cfg.sideName(sd) + " ") + r.long, text)
        }
    }
    SectionCard("Recorded today", if (rows.isEmpty()) "Nothing yet. Tap a joint or spinal level to grade it." else "Tap a line to change it.", modifier = modifier) {
        rows.forEachIndexed { i, (k, title, text) ->
            if (i > 0) HorizontalDivider(color = LocalGk.current.line)
            Column(Modifier.fillMaxWidth().clickable { onOpen(k) }.padding(vertical = 8.dp)) {
                KeyTitle(title, cur.isKey(k))
                Muted(text)
            }
        }
    }
}

/** Popup for one joint or spinal level. */
@Composable
private fun RomDialog(vm: AppViewModel, k: String, onDismiss: () -> Unit) {
    val cur = vm.cur
    val spinal = k.startsWith("p_e_")
    val title: String
    val body: @Composable () -> Unit
    if (spinal) {
        val sd = k.takeLast(1)
        val r = Cfg.EPAX.first { k == "p_e_${it.id}_$sd" }
        title = (if (sd == "C") "" else Cfg.sideName(sd) + " ") + r.long
        body = {
            LabeledRow("Mobilisation response 0–3") { ScoreRow(cur.s[k], 3, { vm.toggleScore(k, it) }) }
            LabeledRow("Findings") { ChipFlow(r.tags ?: Cfg.DTAGS, { cur.on("$k|$it") }, { vm.toggleTag("$k|$it") }) }
            Muted("0 = moves freely, 3 = marked resistance or pain.")
            KeyToggle(cur.isKey(k), { vm.toggleKey(k) })
        }
    } else {
        val sd = k.takeLast(1)
        val r = Cfg.RJ.first { it.key == k.dropLast(1) }
        title = if (sd == "C") "${r.label} (both sides)" else "${Cfg.sideName(sd)} ${r.label}"
        body = {
            if (r.key == "cerv") {
                LabeledRow("Nose reaches…") { ScoreRow(cur.s[k], 3, { vm.toggleScore(k, it) }, min = 1, labels = Cfg.CERV.drop(1)) }
            } else {
                LabeledRow("Mobilisation response 0–3") { ScoreRow(cur.s[k], 3, { vm.toggleScore(k, it) }) }
                // back movements: resistant / painful / crepitus; older soft or firm ticks stay visible so they can be cleared
                val opts = Cfg.endf(r.key) + Cfg.ENDF_ALL.filter { it !in Cfg.endf(r.key) && cur.on("$k|$it") }
                LabeledRow(if (r.key in Cfg.BACK_MOVES) "Findings" else "End-feel") { ChipFlow(opts, { cur.on("$k|$it") }, { vm.toggleTag("$k|$it") }) }
                Muted("0 = moves freely, 3 = marked resistance or pain.")
            }
            KeyToggle(cur.isKey(k), { vm.toggleKey(k) })
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp,
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                body()
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Spacer(Modifier.weight(1f))
                    androidx.compose.material3.Button(onDismiss) { Text("Done") }
                }
            }
        }
    }
}

/** Reps, sets, how long and how often for one ticked plan item: type anything, or tap a quick pick. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanDose(vm: AppViewModel, item: String) {
    val cur = vm.cur
    val gk = LocalGk.current
    // copper bar on the left, drawn behind (intrinsic sizing can't measure BoxWithConstraints)
    Row(Modifier.padding(top = 12.dp).drawBehind { drawRect(gk.accent2, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }) {
        Column(Modifier.padding(start = 13.dp)) {
            Text(item, style = MaterialTheme.typography.titleSmall)
            BoxWithConstraints {
                val wide = maxWidth >= 600.dp
                val longOnly = PlanStore.LONG_ONLY[item]
                val long: @Composable (Modifier) -> Unit = { m ->
                    DoseField("How long", cur.pt[item].orEmpty(), longOnly ?: PlanStore.HOW_LONG, { vm.setPlanLong(item, it) }, m)
                }
                val often: @Composable (Modifier) -> Unit = { m ->
                    DoseField("How often", cur.po[item].orEmpty(), PlanStore.HOW_OFTEN, { vm.setPlanOften(item, it) }, m)
                }
                val reps: @Composable (Modifier) -> Unit = { m ->
                    DoseField("Reps", cur.pr[item].orEmpty(), PlanStore.REPS, { vm.setPlanReps(item, it) }, m)
                }
                val sets: @Composable (Modifier) -> Unit = { m ->
                    DoseField("Sets", cur.ps[item].orEmpty(), PlanStore.SETS, { vm.setPlanSets(item, it) }, m)
                }
                val withReps = item in PlanStore.WITH_REPS
                if (longOnly != null) long(Modifier.fillMaxWidth(if (wide) 0.5f else 1f))
                else if (wide) Column {
                    if (withReps) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { reps(Modifier.weight(1f)); sets(Modifier.weight(1f)) }
                    Row(Modifier.padding(top = if (withReps) 8.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { long(Modifier.weight(1f)); often(Modifier.weight(1f)) }
                } else Column {
                    if (withReps) { reps(Modifier); sets(Modifier.padding(top = 8.dp)) }
                    long(Modifier.padding(top = if (withReps) 8.dp else 0.dp)); often(Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoseField(label: String, value: String, picks: List<String>, onChange: (String) -> Unit, modifier: Modifier) {
    Column(modifier.padding(top = 6.dp)) {
        OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) })
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            picks.forEach { p -> Pill(p, value == p, { onChange(if (value == p) "" else p) }, small = true, minWidth = 0) }
        }
    }
}

/** "↑ better, was N" (green) or "↓ worse, was N" (red) for a gait grade that changed since the last visit. */
@Composable
fun WasNote(was: Int, now: Int, modifier: Modifier = Modifier) {
    val t = com.erl.gaitkeeper.Trend.of(listOf(now - was))
    val col = trendColor(t, LocalGk.current.accent2)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TrendBadge(t)
        Text(" ${if (t == com.erl.gaitkeeper.Trend.BETTER) "better" else "worse"}, was $was last visit", style = MaterialTheme.typography.labelSmall, color = col)
    }
}

// ============================================================== Treatment

@Composable
fun TreatmentScreen(vm: AppViewModel) {
    val cur = vm.cur
    SectionCard("Treatment today", "Tick every modality used this visit.") {
        ChipFlow(Cfg.MODS, { it in cur.m }, { vm.toggleModality(it) })
        Spacer(Modifier.height(14.dp))
        Text("Notes", style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(
            cur.n, { vm.setTreatmentNotes(it) }, Modifier.fillMaxWidth().height(170.dp).padding(top = 6.dp),
            placeholder = { Text("Modality settings (e.g. laser dose, PEMF programme and time, shockwave pulses and pressure), the horse's response, and anything else useful about the treatment") },
        )
        AnimatedVisibility(cur.m.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            NoteBanner("${cur.m.size} modalit${if (cur.m.size == 1) "y" else "ies"} ticked: ${cur.m.joinToString(", ")}", Modifier.padding(top = 10.dp))
        }
        Muted("Ticked modalities feed the Trends tab, the clinical report and the owner summary. Notes appear in the clinical report only.", Modifier.padding(top = 8.dp))
    }
    PlanCard(vm)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanCard(vm: AppViewModel) {
    val cur = vm.cur
    var newItem by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    SectionCard(
        "Plan and re-check", "Tap the home exercises and advice for this horse, then set how long and how often, plus reps and sets for stretches and exercises (leave any blank). They go into both reports.",
        trailing = { TextButton({ editing = !editing }) { Text(if (editing) "Done" else "Edit list") } },
    ) {
        if (editing) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.planLibrary.forEach { p -> Pill("✕  $p", false, { vm.removePlanItem(p) }, small = true, minWidth = 0) }
            }
            Muted("Tap an item to remove it from your list. Past reports are not affected.", Modifier.padding(top = 6.dp))
        } else {
            // carried-over items since removed from the list still show, so they can be unticked
            ChipFlow(vm.planLibrary + (cur.pl - vm.planLibrary.toSet()), { it in cur.pl }, { vm.togglePlan(it) })
            cur.pl.filter { it !in PlanStore.NO_DOSE }.forEach { item -> PlanDose(vm, item) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
            OutlinedTextField(
                newItem, { newItem = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Add your own, e.g. Hamstring stretches") },
            )
            TextButton({ vm.addPlanItem(newItem); newItem = "" }, enabled = newItem.isNotBlank()) { Text("Add") }
        }
        Spacer(Modifier.height(14.dp))
        Text("Re-check in", style = MaterialTheme.typography.labelLarge)
        val weeksNow = cur.rc.takeIf { it.isNotBlank() }?.let {
            runCatching { java.time.temporal.ChronoUnit.WEEKS.between(vm.visitDate, java.time.LocalDate.parse(it)).toInt() }.getOrNull()
        }
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 2, 3, 4, 6, 8).forEach { w ->
                Pill(if (w == 1) "1 week" else "$w weeks", weeksNow == w, { vm.setRecheckWeeks(if (weeksNow == w) 0 else w) })
            }
        }
        val label = recheckLabel(cur.rc)
        Muted(if (label.isEmpty()) "No re-check date set." else "Re-check on $label. The horse will show on the Patients page when it’s due.", Modifier.padding(top = 8.dp))
    }
}

/** A "Recorded today" line title, with a gold star when it's a key finding. */
@Composable
private fun KeyTitle(title: String, key: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (key) Text("★ ", style = MaterialTheme.typography.titleSmall, color = KEY_GOLD)
        Text(title, style = MaterialTheme.typography.titleSmall)
    }
}
