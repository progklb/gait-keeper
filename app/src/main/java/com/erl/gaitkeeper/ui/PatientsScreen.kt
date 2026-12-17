package com.erl.gaitkeeper.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.erl.gaitkeeper.AppViewModel
import com.erl.gaitkeeper.data.Patient
import com.erl.gaitkeeper.data.visitDay
import com.erl.gaitkeeper.data.recheckLabel
import com.erl.gaitkeeper.logic.Progress
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.erl.gaitkeeper.logic.Reports
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import java.io.File

private val SEXES = listOf("mare" to "Mare", "gelding" to "Gelding", "stallion" to "Stallion", "" to "Not set")

@Composable
fun PatientsScreen(vm: AppViewModel) {
    AnimatedVisibility(vm.message.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        NoteBanner(vm.message)
    }
    BoxWithConstraints {
        if (maxWidth >= 760.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1.2f)) { DueRecheck(vm); SavedPatients(vm) }
                Column(Modifier.weight(1f)) { NewPatient(vm); BackupCard(vm) }
            }
        } else {
            Column { DueRecheck(vm); SavedPatients(vm); NewPatient(vm); BackupCard(vm) }
        }
    }
}

@Composable
private fun PatientFields(
    name: String, onName: (String) -> Unit, owner: String, onOwner: (String) -> Unit,
    age: String, onAge: (String) -> Unit, breed: String, onBreed: (String) -> Unit,
    disc: String, onDisc: (String) -> Unit, sex: String, onSex: (String) -> Unit,
) {
    OutlinedTextField(name, onName, Modifier.fillMaxWidth(), label = { Text("Horse name *") }, singleLine = true)
    OutlinedTextField(owner, onOwner, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Owner") }, singleLine = true)
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(age, onAge, Modifier.weight(1f), label = { Text("Age") }, singleLine = true)
        OutlinedTextField(breed, onBreed, Modifier.weight(2f), label = { Text("Breed") }, singleLine = true)
    }
    OutlinedTextField(disc, onDisc, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Discipline") }, singleLine = true)
    Muted("Sex (sets she / he in the owner summary)", Modifier.padding(top = 10.dp, bottom = 6.dp))
    Toggle(SEXES, sex, onSex)
}

@Composable
private fun NewPatient(vm: AppViewModel) {
    var name by rememberSaveable { mutableStateOf("") }
    var owner by rememberSaveable { mutableStateOf("") }
    var age by rememberSaveable { mutableStateOf("") }
    var breed by rememberSaveable { mutableStateOf("") }
    var disc by rememberSaveable { mutableStateOf("") }
    var sex by rememberSaveable { mutableStateOf("") }
    SectionCard("New patient") {
        PatientFields(name, { name = it }, owner, { owner = it }, age, { age = it }, breed, { breed = it }, disc, { disc = it }, sex, { sex = it })
        Button(
            {
                if (vm.createPatient(name, owner, age, breed, disc, sex)) {
                    name = ""; owner = ""; age = ""; breed = ""; disc = ""; sex = ""
                }
            },
            Modifier.padding(top = 14.dp).fillMaxWidth().height(50.dp),
        ) { Text("Create and start assessment") }
    }
}

/** Horses whose re-check is overdue or due in the next two weeks. Hidden when there are none. */
@Composable
private fun DueRecheck(vm: AppViewModel) {
    val due = Progress.dueSoon(vm.patients)
    if (due.isEmpty()) return
    val gk = LocalGk.current
    SectionCard("Due for re-check", "Horses you asked to see again in the next two weeks.") {
        due.forEachIndexed { i, (p, d) ->
            if (i > 0) HorizontalDivider(color = gk.line)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall)
                    val date = recheckLabel(p.visits.last().rc)
                    val whenTxt = when {
                        d < 0 -> "Overdue by ${-d} day${if (d == -1L) "" else "s"} ($date)"
                        d == 0L -> "Due today"
                        d == 1L -> "Due tomorrow ($date)"
                        else -> "Due in $d days ($date)"
                    }
                    Text(
                        whenTxt + if (p.owner.isNotBlank()) " · ${p.owner}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (d < 0) gk.accent2 else gk.muted, fontWeight = if (d <= 0) FontWeight.SemiBold else null,
                    )
                }
                TextButton({ vm.openPatient(p.id) }) { Text("New visit") }
            }
        }
    }
}

@Composable
private fun SavedPatients(vm: AppViewModel) {
    var editing by remember { mutableStateOf<Patient?>(null) }
    var query by remember { mutableStateOf("") }
    val all = vm.patients.sortedByDescending { it.upd }
    val list = all.filter { Progress.matches(it, query) }
    SectionCard(
        "Saved patients",
        if (!vm.loaded) "Loading saved patients…" else "Saved on this device only and works without signal. Export a backup regularly.",
    ) {
        if (all.isNotEmpty()) {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 4.dp), singleLine = true,
                placeholder = { Text("Search by horse, owner, breed or discipline") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) TextButton({ query = "" }) { Text("Clear") } },
            )
            if (list.isEmpty()) Muted("No patients match “${query.trim()}”.", Modifier.padding(vertical = 8.dp))
        }
        if (vm.loaded && all.isEmpty()) EmptyStable()
        list.forEachIndexed { i, p ->
            if (i > 0) HorizontalDivider(color = LocalGk.current.line)
            PatientRow(vm, p) { editing = p }
        }
        TextButton({ vm.openDemo() }, Modifier.padding(top = 6.dp)) { Text("Open demo patient (Bella)") }
    }
    editing?.let { p -> EditPatientDialog(p, onDismiss = { editing = null }) { n, o, a, b, d, s ->
        vm.updatePatientDetails(p.id, n, o, a, b, d, s); editing = null
    } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatientRow(vm: AppViewModel, p: Patient, onEdit: () -> Unit) {
    val n = p.visits.size
    val confirming = vm.confirmDelete == p.id
    var open by remember(p.id) { mutableStateOf(false) }  // collapsed again whenever the list is shown afresh
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        // tapping the horse's name and details shows a quick physio summary of the last visit
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = n > 0) { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, style = MaterialTheme.typography.titleMedium)
            val streak = Progress.mendStreak(p.visits)
            if (streak > 0) {
                Text(
                    "On the mend" + if (streak > 1) " · $streak visits in a row" else "",
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(start = 10.dp).clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        val sub = listOf(p.details, if (p.owner.isNotBlank()) "Owner: ${p.owner}" else "").filter { it.isNotEmpty() }.joinToString(" · ")
        if (sub.isNotEmpty()) Muted(sub)
        Muted("$n visit${if (n == 1) "" else "s"}${if (n > 0) " · last ${p.visits.last().d}" else ""}")
        if (n > 0) Text(
            if (open) "Hide last visit summary ▴" else "Last visit summary ▾",
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )
        }
        AnimatedVisibility(open && n > 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            LastVisitSummary(p)
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // a visit already saved today is most likely being added to, so that comes first
            val last = p.visits.lastOrNull()
            val savedToday = last != null && visitDay(last) == java.time.LocalDate.now()
            if (savedToday) Button({ vm.editLastVisit(p.id) }) { Text("Edit recent visit (${last!!.d})") }
            if (savedToday) OutlinedButton({ vm.openPatient(p.id) }) { Text("New visit") }
            else Button({ vm.openPatient(p.id) }) { Text("New visit") }
            if (last != null && !savedToday) OutlinedButton({ vm.editLastVisit(p.id) }) { Text("Edit recent visit (${last.d})") }
            OutlinedButton(onEdit) { Text("Edit details") }
            AnimatedContent(confirming, transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) }, label = "del") { c ->
                if (c) Button({ vm.requestDelete(p.id) }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Tap again to delete") }
                else OutlinedButton({ vm.requestDelete(p.id) }) { Text("Delete") }
            }
        }
    }
}

/** Physio summary of the most recent visit: recent updates, key findings, treatment and plan. */
@Composable
private fun LastVisitSummary(p: Patient) {
    val sections = remember(p.visits) { Reports.lastVisitSummary(p) }
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Last visit · ${p.visits.last().d}", fontWeight = FontWeight.SemiBold)
        sections.forEach { (title, lines) ->
            Column {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                lines.forEach { Text("• $it", fontSize = 14.sp) }
            }
        }
    }
}

/** Shown when there are no patients yet: the logo's dotted mane, bobbing gently. */
@Composable
private fun EmptyStable() {
    val t = rememberInfiniteTransition(label = "empty")
    val bob by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "bob")
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🐴", fontSize = 48.sp, modifier = Modifier.graphicsLayer { translationY = bob })
        GallopDots(Modifier.padding(top = 6.dp))
        Text("No saved patients yet", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        Muted("Create one to start your first assessment.", Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun EditPatientDialog(p: Patient, onDismiss: () -> Unit, onSave: (String, String, String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var owner by remember { mutableStateOf(p.owner) }
    var age by remember { mutableStateOf(p.age) }
    var breed by remember { mutableStateOf(p.breed) }
    var disc by remember { mutableStateOf(p.disc) }
    var sex by remember { mutableStateOf(p.sex) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${p.name}") },
        text = { Column { PatientFields(name, { name = it }, owner, { owner = it }, age, { age = it }, breed, { breed = it }, disc, { disc = it }, sex, { sex = it }) } },
        confirmButton = { Button({ onSave(name, owner, age, breed, disc, sex) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BackupStatus(vm: AppViewModel) {
    val gk = LocalGk.current
    val at = vm.lastBackupAt
    val days = if (at == 0L) -1L else (System.currentTimeMillis() - at) / (24L * 3600 * 1000)
    val whenText = when {
        days < 0 -> "No backup yet"
        days == 0L -> "Last backup: today"
        days == 1L -> "Last backup: yesterday"
        else -> "Last backup: $days days ago"
    }
    val n = vm.changesSinceBackup
    val extra = if (n > 0) " · $n change${if (n == 1) "" else "s"} since then" else " · up to date"
    val warn = vm.backupOverdue || (at == 0L && vm.patients.any { !it.demo })
    Text(
        whenText + if (at == 0L && n == 0) "" else extra,
        style = MaterialTheme.typography.labelLarge,
        color = if (warn) gk.accent2 else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupCard(vm: AppViewModel) {
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportTo(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri)
    }
    SectionCard(
        "Backup & move devices",
        "Your data lives on this device. Export a backup after each field day and save it to Google Drive or email it to yourself. " +
            "If the tablet is lost or replaced, install Gait Keeper on the new one and tap Import backup: every patient and visit comes back.",
    ) {
        BackupStatus(vm)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ exportLauncher.launch(vm.backupFileName()) }) { Text("Export backup") }
            OutlinedButton({
                val dir = File(context.cacheDir, "shared").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val f = File(dir, vm.backupFileName()).apply { writeText(vm.backupJson()) }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "Send backup"))
                vm.markBackedUp()
            }) { Text("Send to device") }
            OutlinedButton({ importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Import backup") }
        }
        Muted("The backup is plain text with owner names and health notes. Store it somewhere private.", Modifier.padding(top = 8.dp))
    }
}
