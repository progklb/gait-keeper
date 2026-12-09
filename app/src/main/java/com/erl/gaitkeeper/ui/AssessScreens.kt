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
    val folded = remember(vm.patient?.id, vm.cur.d) { mutableStateMapOf<String, Boolean>() }
    SectionCard(
        "Gait – AAEP lameness 0–5",
        "For each way of going: pick the leg, grade it, then tick what you see. Tap a heading to fold or open it.",
        trailing = { TextButton({ guide = !guide }) { Text(if (guide) "Hide grades" else "What do the grades mean?") } },
    ) {
        AnimatedVisibility(guide, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { GradeList() }
    }
    // Start folded unless last visit noted lameness or a finding on that row; a new patient opens on walk only.
    val first = vm.saved.isEmpty()
    Cfg.GR.forEach { g ->
        val isFolded = folded[g.key] ?: if (first) g.key != "walk" else !gaitNoted(vm.prev, g.key)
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
                    if (was != null) WasNote(was, Modifier.padding(start = 10.dp))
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
                StepLabel("Findings", if (needsLimb && !hasLimb) "Plaiting, dishing, head carriage and holds back rigid don’t need a leg." else null)
                ChipFlow(
                    gaitFindings(cur, g.key), { cur.on("${g.key}|$it") }, { vm.toggleTag("${g.key}|$it") },
                    { !needsLimb || hasLimb || it in Cfg.NO_LIMB_OBS || cur.on("${g.key}|$it") },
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
                        StepLabel("Findings")
                        ChipFlow(
                            extraFindings(g.key, e.l), { e.f[it] == true }, { vm.toggleExtraFinding(g.key, i, it) },
                            { g.key == "rein" || e.l.isNotEmpty() || it in Cfg.NO_LIMB_OBS || e.f[it] == true },
                        )
                    }
                }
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
    val cur = vm.cur
    val side = vm.confSide
    val fl = side == "L"
    fun key(id: String) = "cf_" + id + if (id in Cfg.CF_MID) "" else side
    val sel = Cfg.CF.firstOrNull { it.id == vm.confSel } ?: Cfg.CF[0]
    MapDetail(
        map = {
            SectionCard("Conformation", "Tap a point, then tick what you see. Each marker shows how many findings are ticked.", trailing = {
                Toggle(listOf("L" to "Left", "R" to "Right"), side, { vm.confSide = it })
            }) {
                BodyMap(
                    R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, fl,
                    Cfg.CF.map { r ->
                        val n = r.tags.count { cur.on(key(r.id) + "|" + it) }
                        MapMarker(r.id, if (fl) 400 - r.x else r.x, r.y, minOf(3, n), "$n", r.id == sel.id)
                    },
                    { vm.confSel = it }, "Conformation lateral map",
                )
            }
        },
        detail = {
            SectionCard(if (sel.bilateral) "${sel.label} (both sides)" else "${Cfg.sideName(side)} ${sel.label}") {
                ChipFlow(sel.tags, { cur.on(key(sel.id) + "|" + it) }, { vm.toggleTag(key(sel.id) + "|" + it) })
            }
            SectionCard("Conformation notes") {
                OutlinedTextField(
                    cur.cn, { vm.setConfNotes(it) }, Modifier.fillMaxWidth().height(140.dp),
                    placeholder = { Text("Overall balance, symmetry, hoof shape, muscling or anything else") },
                )
                Muted("Conformation is not included in the owner summary.", Modifier.padding(top = 8.dp))
            }
        },
    )
}

// ============================================================== Palpation

@Composable
fun PalpationScreen(vm: AppViewModel) {
    // trial switcher so the alternative layouts can be compared on the device
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        Text("Layout to try:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 10.dp))
        Toggle(
            listOf("current" to "Current", "A" to "A · Both sides", "B" to "B · Muscle list", "C" to "C · Step through"),
            vm.palpLayout, { vm.palpLayout = it },
        )
    }
    val muscleViews = if (vm.palpLayout == "B")
        listOf(PalpView.LATERAL.name to "Muscles", PalpView.TENDONS.name to "Tendons & ligaments")
    else listOf(PalpView.LATERAL.name to "Lateral", PalpView.VENTRAL.name to "Ventral", PalpView.TENDONS.name to "Tendons & ligaments")
    val view = if (vm.palpLayout == "B" && vm.palpView == PalpView.VENTRAL) PalpView.LATERAL else vm.palpView
    Toggle(muscleViews, view.name, { vm.palpView = PalpView.valueOf(it) }, Modifier.padding(bottom = 12.dp))
    when (view) {
        PalpView.LATERAL -> when (vm.palpLayout) {
            "A" -> BothSidesPalpation(vm)
            "B" -> MuscleListPalpation(vm)
            "C" -> StepThroughPalpation(vm)
            else -> LateralPalpation(vm)
        }
        PalpView.VENTRAL -> SpinalMap(vm, dorsal = false)
        PalpView.TENDONS -> TendonMap(vm)
    }
}

// ---------------------------------------------------------- alternative palpation layouts (trial)

private fun lateralMarkers(vm: AppViewModel, gk: GkColors, side: String, open: String?) = Cfg.REG.map { r ->
    val k = "p_${r.key}_$side"
    val v = vm.cur.s[k] ?: 0
    val fl = side == "L"
    MapMarker(r.key, if (fl) 400 - r.x else r.x, r.y, v, "$v", r.key == open, vm.changed(k) || vm.changed(toneKey(k)), toneColor(gk, vm.cur.s[toneKey(k)]))
}

private fun lateralTags(key: String) = if (key == "tail") Cfg.TAIL_TAGS else Cfg.TAGS

/** A: left and right maps side by side, so both sides are visible at once without a toggle. */
@Composable
private fun BothSidesPalpation(vm: AppViewModel) {
    val gk = LocalGk.current
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }  // side to region key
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
            Spacer(Modifier.height(10.dp))
            RecordedCard(vm, listOf("L", "R").flatMap { sd -> Cfg.REG.map { r -> "p_${r.key}_$sd" to "${Cfg.sideName(sd)} ${r.label}" } }) { k ->
                open = k.takeLast(1) to k.removePrefix("p_").dropLast(2)
            }
        }
    }
    open?.let { (sd, key) ->
        val r = Cfg.REG.first { it.key == key }
        MuscleDialog(vm, "${Cfg.sideName(sd)} ${r.label}", "p_${r.key}_$sd", lateralTags(r.key)) { open = null }
    }
}

/** B: no map. Every muscle as a row with a Left and Right button showing its grades; tap to grade. */
@Composable
private fun MuscleListPalpation(vm: AppViewModel) {
    val cur = vm.cur
    var open by remember { mutableStateOf<Triple<String, String, List<String>>?>(null) }  // key, title, tags
    @Composable
    fun Cell(k: String, title: String, tags: List<String>, modifier: Modifier) {
        val v = cur.s[k] ?: 0
        val t = cur.s[toneKey(k)]
        val n = cur.t.count { (x, on) -> on && x.startsWith("$k|") }
        val graded = v > 0 || (t != null && t != 0) || n > 0
        val text = if (!graded) "–" else listOfNotNull(
            "T$v", when (t) { null, 0 -> null; -1 -> "low"; else -> "+$t" }, if (n > 0) "$n finding${if (n > 1) "s" else ""}" else null,
        ).joinToString(" · ")
        Box(
            modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).background(toneColor(LocalGk.current, t))
                .border(1.dp, if (vm.changed(k) || vm.changed(toneKey(k))) LocalGk.current.accent2 else LocalGk.current.line, RoundedCornerShape(10.dp))
                .clickable { open = Triple(k, title, tags) },
            contentAlignment = Alignment.Center,
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }
    @Composable
    fun Header() = Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Spacer(Modifier.weight(1.4f))
        Text("Left", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.width(8.dp))
        Text("Right", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    SectionCard("Body muscles", "Tap Left or Right to grade. Box colour = tone, T = tenderness.") {
        Header()
        Cfg.REG.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, Modifier.weight(1.4f), style = MaterialTheme.typography.bodyMedium)
                Cell("p_${r.key}_L", "Left ${r.label}", lateralTags(r.key), Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Cell("p_${r.key}_R", "Right ${r.label}", lateralTags(r.key), Modifier.weight(1f))
            }
        }
    }
    SectionCard("Underside", "Chest, belly and inner thigh.") {
        Header()
        Cfg.HYP.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(r.long, Modifier.weight(1.4f), style = MaterialTheme.typography.bodyMedium)
                if (r.bilateral) {
                    Cell("p_h_${r.id}_L", "Left ${r.long}", r.tags ?: Cfg.TAGS, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Cell("p_h_${r.id}_R", "Right ${r.long}", r.tags ?: Cfg.TAGS, Modifier.weight(1f))
                } else Cell("p_h_${r.id}_C", r.long, r.tags ?: Cfg.TAGS, Modifier.weight(2f).padding(start = 0.dp))
            }
        }
    }
    ToneLegend(showChanged = vm.saved.isNotEmpty())
    open?.let { (k, title, tags) -> MuscleDialog(vm, title, k, tags) { open = null } }
}

/** C: map on the left, grading panel on the right, with Previous / Next to work head to tail. */
@Composable
private fun StepThroughPalpation(vm: AppViewModel) {
    val gk = LocalGk.current
    val side = vm.palpSide
    val idx = Cfg.REG.indexOfFirst { it.key == vm.palpSel }.coerceAtLeast(0)
    val r = Cfg.REG[idx]
    val k = "p_${r.key}_$side"
    fun go(step: Int) {
        val n = idx + step
        when {
            n >= Cfg.REG.size && side == "L" -> { vm.palpSide = "R"; vm.palpSel = Cfg.REG.first().key }
            n < 0 && side == "R" -> { vm.palpSide = "L"; vm.palpSel = Cfg.REG.last().key }
            else -> vm.palpSel = Cfg.REG[n.coerceIn(0, Cfg.REG.size - 1)].key
        }
    }
    MapDetail(
        map = {
            SectionCard("Lateral body map", "Work head to tail with Next, or tap any muscle.",
                trailing = { Toggle(listOf("L" to "Left", "R" to "Right"), side, { vm.palpSide = it }) }) {
                BodyMap(R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, side == "L",
                    lateralMarkers(vm, gk, side, r.key), { vm.palpSel = it }, "Horse body map")
                ToneLegend(showChanged = vm.saved.isNotEmpty())
            }
        },
        detail = {
            SectionCard("${Cfg.sideName(side)} ${r.label}", "Muscle ${idx + 1} of ${Cfg.REG.size}, ${Cfg.sideName(side).lowercase()} side") {
                MuscleGrades(vm, k, lateralTags(r.key))
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.OutlinedButton({ go(-1) }, enabled = !(idx == 0 && side == "L")) { Text("← Previous") }
                    Spacer(Modifier.weight(1f))
                    val last = idx == Cfg.REG.size - 1
                    androidx.compose.material3.Button({ go(1) }, enabled = !(last && side == "R")) {
                        Text(if (last && side == "L") "Right side →" else "Next →")
                    }
                }
            }
        },
    )
}

@Composable
private fun LateralPalpation(vm: AppViewModel) {
    val cur = vm.cur
    val side = vm.palpSide
    val fl = side == "L"
    var open by remember { mutableStateOf<String?>(null) }  // region key whose popup is showing
    MapDetail(
        map = {
            SectionCard(
                "Lateral body map", "Tap a muscle to grade tenderness and tone.",
                trailing = { Toggle(listOf("L" to "Left", "R" to "Right"), side, { vm.palpSide = it }) },
            ) {
                BodyMap(
                    R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, fl,
                    Cfg.REG.map { r ->
                        val k = "p_${r.key}_$side"
                        val v = cur.s[k] ?: 0
                        MapMarker(r.key, if (fl) 400 - r.x else r.x, r.y, v, "$v", r.key == open, vm.changed(k) || vm.changed(toneKey(k)), toneColor(LocalGk.current, cur.s[toneKey(k)]))
                    },
                    { vm.palpSel = it; open = it }, "Horse body map",
                )
                ToneLegend(showChanged = vm.saved.isNotEmpty())
            }
        },
        detail = {
            RecordedCard(vm, Cfg.REG.map { r -> "p_${r.key}_$side" to "${Cfg.sideName(side)} ${r.label}" }) { k ->
                open = k.removePrefix("p_").removeSuffix("_$side")
            }
        },
    )
    open?.let { key ->
        val r = Cfg.REG.first { it.key == key }
        MuscleDialog(vm, "${Cfg.sideName(side)} ${r.label}", "p_${r.key}_$side", if (r.key == "tail") Cfg.TAIL_TAGS else Cfg.TAGS) { open = null }
    }
}

/** Score key for a muscle's tone grade: -1 low, 0 normal, 1–3 increased. */
fun toneKey(k: String) = "tn_$k"

/** Marker colour for a tone grade: low = lilac, normal / not graded = pale, +1..+3 = yellow → red. */
private fun toneColor(gk: GkColors, t: Int?): androidx.compose.ui.graphics.Color {
    return when {
        t == null || t == 0 -> gk.score[0]
        t < 0 -> TONE_LOW
        else -> gk.score[t.coerceIn(1, 3)]
    }
}

private val TONE_LOW = androidx.compose.ui.graphics.Color(0xFFB8B0E0)

/** Key for the muscle maps: colour = tone, number = tenderness. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneLegend(showChanged: Boolean) {
    val gk = LocalGk.current
    Column(Modifier.padding(top = 8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Colour = tone:", fontSize = 12.sp, color = gk.muted, fontWeight = FontWeight.SemiBold)
            listOf(TONE_LOW to "Low", gk.score[0] to "Normal", gk.score[1] to "+1 Mild", gk.score[2] to "+2 Moderate", gk.score[3] to "+3 Marked").forEach { (c, n) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(c).border(1.dp, gk.line, RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(4.dp))
                    Text(n, fontSize = 12.sp, color = gk.muted)
                }
            }
            if (showChanged) Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(gk.accent2, 8)
                Spacer(Modifier.width(4.dp))
                Text("changed since last visit", fontSize = 12.sp, color = gk.muted)
            }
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
        ScoreRow(cur.s[tk], 3, { vm.toggleScore(tk, it) }, min = -1, labels = listOf("Low", "Normal", "+1", "+2", "+3"))
    }
    Muted("+1 to +3 = raised tone (mild, moderate, marked).")
    // tone now has its own grade, so the old hyper/hypotoned chips only show if already ticked
    val shown = tags.filter { it !in setOf("hypertoned", "hypotoned") || cur.on("$k|$it") }
    LabeledRow("Findings") { ChipFlow(shown, { cur.on("$k|$it") }, { vm.toggleTag("$k|$it") }) }
}

/** Popup for one muscle: tenderness 0–3, tone, and findings. Opens only when a muscle is tapped. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MuscleDialog(vm: AppViewModel, title: String, k: String, tags: List<String>, onDismiss: () -> Unit) {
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
private fun RecordedCard(vm: AppViewModel, items: List<Pair<String, String>>, onOpen: (String) -> Unit) {
    val cur = vm.cur
    val rows = items.filter { (k, _) -> (cur.s[k] ?: 0) > 0 || (cur.s[toneKey(k)] ?: 0) != 0 || cur.t.any { (t, on) -> on && t.startsWith("$k|") } }
    SectionCard("Recorded on this view", if (rows.isEmpty()) "Nothing yet. Tap a muscle on the map to grade it." else "Tap a line to change it.") {
        rows.forEachIndexed { i, (k, label) ->
            if (i > 0) HorizontalDivider(color = LocalGk.current.line)
            val parts = listOfNotNull(
                (cur.s[k] ?: 0).takeIf { it > 0 }?.let { "tender $it/3" },
                when (val t = cur.s[toneKey(k)]) { null, 0 -> null; -1 -> "low tone"; else -> "tone +$t" },
                cur.t.filter { (t, on) -> on && t.startsWith("$k|") }.keys.map { it.substringAfter("|") }.takeIf { it.isNotEmpty() }?.joinToString(", "),
            )
            Column(Modifier.fillMaxWidth().clickable { onOpen(k) }.padding(vertical = 8.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Muted(parts.joinToString(" · "))
            }
        }
    }
}

@Composable
fun SpinalMap(vm: AppViewModel, dorsal: Boolean) {
    val cur = vm.cur
    val set = if (dorsal) Cfg.EPAX else Cfg.HYP
    val pre = if (dorsal) "p_e_" else "p_h_"
    val selKey = (if (dorsal) vm.dorsalSel else vm.ventralSel).let { sk ->
        if (set.any { sk.startsWith(pre + it.id + "_") }) sk else pre + set[0].id + if (set[0].bilateral) "_L" else "_C"
    }
    fun select(k: String) { if (dorsal) vm.dorsalSel = k else vm.ventralSel = k }
    val xs = if (dorsal) mapOf("L" to -1, "R" to 1, "C" to 0) else mapOf("L" to 1, "R" to -1, "C" to 0)
    val iw = if (dorsal) 127f else 99f
    val markers = mutableListOf<MapMarker>()
    val labels = mutableListOf<MapLabel>()
    set.forEach { r ->
        labels += MapLabel(228f, r.y + 3, r.short, 9f)
        r.sides.forEach { sd ->
            val k = pre + r.id + "_" + sd
            val v = cur.s[k] ?: 0
            val cx = 150f + r.offset * xs.getValue(sd)
            markers += MapMarker(k, cx, r.y, v, "$v", k == selKey, vm.changed(k))
            if (r.bilateral) labels += MapLabel(cx, r.y - 15, sd, 8f, center = true, muted = true)
        }
    }
    labels += MapLabel(4f, 554f, if (dorsal) "Dorsal view - head at top" else "Ventral view - head at top, left on your right", 9f, muted = true)
    val r = set.first { selKey.startsWith(pre + it.id + "_") }
    val sd = selKey.takeLast(1)
    var open by remember { mutableStateOf<String?>(null) }
    val gkc = LocalGk.current
    if (!dorsal) {
        // ventral muscles: tap opens a popup with tenderness and tone
        markers.replaceAll { m -> m.copy(selected = m.id == open, changed = m.changed || vm.changed(toneKey(m.id)), fill = toneColor(gkc, cur.s[toneKey(m.id)])) }
        MapDetail(
            map = {
                SectionCard("Ventral map", "Tap a muscle to grade tenderness and tone.") {
                    BodyMap(
                        R.drawable.map_ventral, 300f, 560f, 150f - iw / 2, 0f, iw, 560f, false, markers,
                        { k -> select(k); open = k }, "Ventral body map",
                        modifier = Modifier.fillMaxWidth(), maxHeight = 620.dp, labels = labels,
                    )
                    ToneLegend(showChanged = vm.saved.isNotEmpty())
                }
            },
            detail = {
                RecordedCard(vm, set.flatMap { rr -> rr.sides.map { s2 -> pre + rr.id + "_" + s2 to (if (s2 == "C") "" else Cfg.sideName(s2) + " ") + rr.long } }) { open = it }
            },
        )
        open?.let { k ->
            val rr = set.first { k.startsWith(pre + it.id + "_") }
            val s2 = k.takeLast(1)
            MuscleDialog(vm, (if (s2 == "C") "" else Cfg.sideName(s2) + " ") + rr.long, k, rr.tags ?: Cfg.TAGS) { open = null }
        }
        return
    }
    MapDetail(
        map = {
            SectionCard(if (dorsal) "Dorsal map" else "Ventral map") {
                BodyMap(
                    if (dorsal) R.drawable.map_dorsal else R.drawable.map_ventral, 300f, 560f,
                    150f - iw / 2, 0f, iw, 560f, false, markers, ::select,
                    if (dorsal) "Dorsal body map" else "Ventral body map",
                    modifier = Modifier.fillMaxWidth(), maxHeight = 620.dp, labels = labels,
                )
                ScoreLegend(showChanged = vm.saved.isNotEmpty())
            }
        },
        detail = {
            SectionCard((if (sd == "C") "" else Cfg.sideName(sd) + " ") + r.long,
                if (dorsal) "Response to mobilisation: 0 = moves freely, 3 = marked resistance or pain" else null) {
                LabeledRow(if (dorsal) "Mobilisation response 0–3" else "Tenderness 0–3") {
                    ScoreRow(cur.s[selKey], 3, { vm.toggleScore(selKey, it) })
                }
                LabeledRow("Findings") {
                    ChipFlow(r.tags ?: if (dorsal) Cfg.DTAGS else Cfg.TAGS, { cur.on("$selKey|$it") }, { vm.toggleTag("$selKey|$it") })
                }
            }
        },
    )
}

@Composable
private fun TendonMap(vm: AppViewModel) {
    val cur = vm.cur
    val limb = vm.tendonLimb
    val mirror = limb.startsWith("R")
    val sel = Cfg.TS.first { it.key == vm.tendonSel }
    fun k(s: String) = "p_t_${limb}_$s"
    val markers = Cfg.TS.map { s ->
        val v = cur.s[k(s.key)] ?: 0
        MapMarker(s.key, if (mirror) 280 - s.x else s.x, s.y, v, "$v", s.key == sel.key, vm.changed(k(s.key)))
    }
    val lines = Cfg.TS.map { s -> MapLine(if (mirror) 280 - s.x else s.x, s.y, 292f, s.y) }
    val labels = Cfg.TS.map { s -> MapLabel(298f, s.y + 4, s.key, 11f, bold = true) }
    MapDetail(
        map = {
            SectionCard("Tendons & ligaments", "Each limb is its own assessment. Pick a limb, then tap a structure on the picture.") {
                Toggle(Cfg.LIMBS.map { it.key to it.key }, limb, { vm.tendonLimb = it }, Modifier.padding(bottom = 8.dp))
                BodyMap(
                    R.drawable.map_tendon, 370f, 668f, 0f, 0f, 280f, 668f, mirror, markers,
                    { vm.tendonSel = it }, "Tendon and ligament map",
                    modifier = Modifier.fillMaxWidth(), maxHeight = 600.dp, labels = labels, lines = lines,
                )
                ScoreLegend(showChanged = vm.saved.isNotEmpty())
            }
        },
        detail = {
            val kk = k(sel.key)
            SectionCard("${Cfg.LIMBS.first { it.key == limb }.label} · ${sel.label}") {
                LabeledRow("Pain on palpation 0–3") { ScoreRow(cur.s[kk], 3, { vm.setScore(kk, it) }) }
                LabeledRow("Findings") { ChipFlow(Cfg.TTAGS, { cur.on("$kk|$it") }, { vm.toggleTag("$kk|$it") }) }
                Muted("These scores and findings are saved for this limb only.")
            }
        },
    )
}

// ============================================================== ROM

@Composable
fun RomScreen(vm: AppViewModel) {
    Toggle(
        listOf(RomView.LATERAL.name to "Lateral", RomView.DORSAL.name to "Dorsal"),
        vm.romView.name, { vm.romView = RomView.valueOf(it) }, Modifier.padding(bottom = 12.dp),
    )
    if (vm.romView == RomView.DORSAL) { SpinalMap(vm, dorsal = true); return }
    val cur = vm.cur
    val rs = vm.romSide
    val fl = rs == "L"
    val sel = Cfg.RJ.firstOrNull { it.key == vm.romSel } ?: Cfg.RJ[1]
    val k = sel.key + rs
    MapDetail(
        map = {
            SectionCard("ROM – lateral", trailing = { Toggle(listOf("L" to "Left", "R" to "Right"), rs, { vm.romSide = it }) }) {
                BodyMap(
                    R.drawable.map_lateral, 400f, 230f, 0f, 0f, 400f, 230f, fl,
                    Cfg.RJ.map { r ->
                        val v = cur.s[r.key + rs] ?: 0
                        val neck = r.key == "cerv"
                        // neck: 1 = reaches shoulder (most restricted) .. 3 = flank (best)
                        val level = if (neck) (if (v != 0) 4 - v else 0) else v
                        val label = if (neck) (if (v != 0) "SGF"[(v - 1).coerceIn(0, 2)].toString() else "0") else "$v"
                        MapMarker(r.key, if (fl) 400 - r.x else r.x, r.y, level, label, r.key == sel.key, vm.changed(r.key + rs))
                    },
                    { vm.romSel = it }, "ROM lateral map",
                    labels = listOf(MapLabel(8f, 14f, "${Cfg.sideName(rs)} side · tap a joint", 11f)),
                )
                ScoreLegend(showChanged = vm.saved.isNotEmpty())
            }
        },
        detail = {
            SectionCard("${Cfg.sideName(rs)} ${sel.label}") {
                if (sel.key == "cerv") {
                    LabeledRow("Nose reaches…") {
                        ScoreRow(cur.s[k], 3, { vm.toggleScore(k, it) }, min = 1, labels = Cfg.CERV.drop(1))
                    }
                } else {
                    LabeledRow("Mobilisation response 0–3") { ScoreRow(cur.s[k], 3, { vm.toggleScore(k, it) }) }
                    LabeledRow("End-feel") { ChipFlow(Cfg.ENDF, { cur.on("$k|$it") }, { vm.toggleTag("$k|$it") }) }
                }
                Muted("0 = moves freely, 3 = marked resistance or pain. Neck: S = shoulder, G = girth, F = flank.")
            }
        },
    )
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

/** Copper "● was N" marker for a score that differs from the last visit. */
@Composable
fun WasNote(was: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Dot(LocalGk.current.accent2, 8)
        Text(" was $was last visit", style = MaterialTheme.typography.labelSmall, color = LocalGk.current.accent2)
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
            ChipFlow(vm.planLibrary, { it in cur.pl }, { vm.togglePlan(it) })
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
            runCatching { java.time.temporal.ChronoUnit.WEEKS.between(java.time.LocalDate.now(), java.time.LocalDate.parse(it)).toInt() }.getOrNull()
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
