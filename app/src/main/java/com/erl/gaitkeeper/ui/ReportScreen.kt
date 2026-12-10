package com.erl.gaitkeeper.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.erl.gaitkeeper.AppViewModel
import android.graphics.BitmapFactory
import com.erl.gaitkeeper.R
import com.erl.gaitkeeper.logic.PalpMap
import com.erl.gaitkeeper.logic.PdfReport
import com.erl.gaitkeeper.logic.Reports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Regenerated from the scores whenever the visit changes; edits stay while you are here.
    var report by remember(vm.revision, vm.patient) { mutableStateOf(Reports.clinical(vm.ctx)) }
    var summary by remember(vm.revision, vm.patient) { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(PdfReport.Kind.CLINICAL) }
    val patient = vm.patient ?: return
    val lateralArt = remember { BitmapFactory.decodeResource(context.resources, R.drawable.map_lateral) }

    fun pdfName(kind: PdfReport.Kind) =
        (if (kind == PdfReport.Kind.CLINICAL) "report" else "owner-summary") + "-" +
            patient.name.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').lowercase() + "-" + java.time.LocalDate.now() + ".pdf"

    fun textFor(kind: PdfReport.Kind) =
        if (kind == PdfReport.Kind.CLINICAL) report else summary ?: Reports.ownerSummary(vm.ctx).also { summary = it }

    fun writePdf(kind: PdfReport.Kind, out: OutputStream) = PdfReport.write(
        out, kind, textFor(kind), patient, "${vm.cur.d} ${vm.visitDate.year}", vm.brand,
        if (kind == PdfReport.Kind.CLINICAL) PdfReport.chartsFor(vm.saved, vm.cur) else null,
        PalpMap(lateralArt, vm.cur),
    )

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val kind = pending
        scope.launch {
            status = try {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!!.use { writePdf(kind, it) } }
                "PDF saved."
            } catch (e: Exception) { "Could not save the PDF." }
        }
    }

    fun share(kind: PdfReport.Kind) {
        scope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "shared").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                    File(dir, pdfName(kind)).also { file -> file.outputStream().use { writePdf(kind, it) } }
                }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Share PDF"))
            } catch (e: Exception) { status = "Could not create the PDF." }
        }
    }

    SectionCard("Auto-generated report", "Built from your scores and compared to the last visit. Fully editable.") {
        OutlinedTextField(
            report, { report = it }, Modifier.fillMaxWidth().heightIn(min = 280.dp),
            textStyle = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
        )
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ copy(context, "Clinical report", report); status = "Report copied." }) { Text("Copy text") }
            Button(
                { summary = Reports.ownerSummary(vm.ctx) },
                colors = ButtonDefaults.buttonColors(containerColor = LocalGk.current.accent2),
            ) { Text("Summarise for owner") }
        }
        if (status.isNotEmpty()) Muted(status, Modifier.padding(top = 6.dp))
    }

    AnimatedVisibility(summary != null, enter = fadeIn() + expandVertically()) {
        SectionCard("Owner summary", "Plain-language version built from today’s scores. Editable. Never includes conformation or machine settings.") {
            OutlinedTextField(
                summary.orEmpty(), { summary = it }, Modifier.fillMaxWidth().heightIn(min = 260.dp),
                textStyle = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
            )
            Button({ copy(context, "Owner summary", summary.orEmpty()); status = "Summary copied." }, Modifier.padding(top = 10.dp)) { Text("Copy summary") }
        }
    }

    SectionCard("PDF", "A clean A4 layout with your practice details. Both include the left and right palpation maps; the clinical PDF adds the trend charts.") {
        PdfRow("Clinical report", { pending = PdfReport.Kind.CLINICAL; saveLauncher.launch(pdfName(PdfReport.Kind.CLINICAL)) }, { share(PdfReport.Kind.CLINICAL) })
        PdfRow("Owner summary", { pending = PdfReport.Kind.OWNER; saveLauncher.launch(pdfName(PdfReport.Kind.OWNER)) }, { share(PdfReport.Kind.OWNER) })
    }

    SectionCard("Practice details", "Shown at the top of every PDF. Remembered on this device.") {
        OutlinedTextField(vm.brand.name, { vm.updateBrand(vm.brand.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text("Practice name") }, singleLine = true)
        OutlinedTextField(vm.brand.contact, { vm.updateBrand(vm.brand.copy(contact = it)) }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Contact details / registration no.") })
    }
}

@Composable
private fun PdfRow(label: String, onSave: () -> Unit, onShare: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        OutlinedButton(onSave) { Text("Save") }
        Button(onShare, Modifier.padding(start = 8.dp)) { Text("Share") }
    }
}

fun copy(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
