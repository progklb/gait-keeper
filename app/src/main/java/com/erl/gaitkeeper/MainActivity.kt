package com.erl.gaitkeeper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.erl.gaitkeeper.ui.Celebration
import com.erl.gaitkeeper.ui.ConformationScreen
import com.erl.gaitkeeper.ui.Erl
import com.erl.gaitkeeper.ui.GaitKeeperTheme
import com.erl.gaitkeeper.ui.GaitScreen
import com.erl.gaitkeeper.ui.LocalGk
import com.erl.gaitkeeper.ui.PalpationScreen
import com.erl.gaitkeeper.ui.PatientsScreen
import com.erl.gaitkeeper.ui.ReportScreen
import com.erl.gaitkeeper.ui.RomScreen
import com.erl.gaitkeeper.ui.TreatmentScreen
import com.erl.gaitkeeper.ui.TrendsScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent { GaitKeeperTheme { App(vm) } }
    }
}

private val TAB_ICONS: Map<Tab, ImageVector> = mapOf(
    Tab.PATIENTS to Icons.Filled.Person, Tab.GAIT to Icons.Filled.PlayArrow, Tab.CONF to Icons.Filled.Face,
    Tab.PALP to Icons.Filled.Favorite, Tab.ROM to Icons.Filled.Refresh, Tab.TX to Icons.Filled.Build,
    Tab.TRENDS to Icons.Filled.DateRange, Tab.REPORT to Icons.Filled.Create,
)

@Composable
fun App(vm: AppViewModel) {
    BackHandler(enabled = vm.tab != Tab.PATIENTS) { vm.tab = Tab.PATIENTS }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            Column(Modifier.fillMaxSize()) {
                Header(vm)
                if (wide) {
                    Row(Modifier.weight(1f)) {
                        Rail(vm)
                        Body(vm, Modifier.weight(1f))
                    }
                } else {
                    Tabs(vm)
                    Body(vm, Modifier.weight(1f))
                }
            }
        }
        val msg = vm.celebration
        AnimatedVisibility(msg != null, enter = fadeIn(), exit = fadeOut()) {
            if (msg != null) Celebration(msg) { vm.celebration = null }
        }
    }
}

@Composable
private fun Header(vm: AppViewModel) {
    val gk = LocalGk.current
    val spin = remember { Animatable(-200f) }
    LaunchedEffect(Unit) { spin.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessVeryLow)) }
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(gk.header, Erl.TealMid)))
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.app_logo), "Gait Keeper logo",
                Modifier.size(56.dp).graphicsLayer { rotationZ = spin.value; scaleX = 1f + spin.value / -400f; scaleY = scaleX },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Gait Keeper", style = MaterialTheme.typography.titleLarge, color = gk.onHeader)
                Text("by Equine Rehab Lab", style = MaterialTheme.typography.labelMedium, color = gk.onHeader.copy(alpha = 0.9f))
                val p = vm.patient
                AnimatedContent(Triple(p?.id, vm.visitCount, vm.editIndex), label = "sub") { _ ->
                    Text(
                        if (p == null) "Equine physio assessment · no patient open"
                        else listOf(p.name, p.details).filter { it.isNotBlank() }.joinToString(" · ") + " · " + visitHeader(vm.visitCount, vm.editIndex != null),
                        style = MaterialTheme.typography.bodySmall, color = gk.onHeader.copy(alpha = 0.8f),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (p != null) VisitDateChip(vm)
            }
            AnimatedVisibility(vm.patient != null, enter = scaleIn(spring(dampingRatio = 0.5f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
                Button(
                    { vm.saveVisit() },
                    colors = ButtonDefaults.buttonColors(containerColor = gk.accent2, contentColor = androidx.compose.ui.graphics.Color.White),
                ) {
                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (vm.editIndex != null) "Save changes" else "Save visit")
                }
            }
        }
    }
}

/** The open visit's date; tap to change it when logging a visit late. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun VisitDateChip(vm: AppViewModel) {
    val gk = LocalGk.current
    val utc = java.time.ZoneOffset.UTC
    var picking by remember { androidx.compose.runtime.mutableStateOf(false) }
    Row(
        Modifier.padding(top = 6.dp).clip(CircleShape).background(gk.onHeader.copy(alpha = 0.16f))
            .clickable(onClickLabel = "Change visit date") { picking = true }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.DateRange, null, Modifier.size(16.dp), tint = gk.onHeader)
        Spacer(Modifier.width(6.dp))
        Text(
            "Visit date: " + (if (vm.visitDate == java.time.LocalDate.now()) "today, " else "") + vm.cur.d,
            style = MaterialTheme.typography.labelLarge, color = gk.onHeader,
        )
    }
    if (picking) {
        val state = androidx.compose.material3.rememberDatePickerState(
            initialSelectedDateMillis = vm.visitDate.atStartOfDay(utc).toInstant().toEpochMilli(),
            selectableDates = object : androidx.compose.material3.SelectableDates {
                private val today = java.time.LocalDate.now()
                override fun isSelectableDate(utcTimeMillis: Long) =
                    !java.time.Instant.ofEpochMilli(utcTimeMillis).atZone(utc).toLocalDate().isAfter(today)
                override fun isSelectableYear(year: Int) = year <= today.year
            },
        )
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                Button({
                    state.selectedDateMillis?.let { vm.changeVisitDate(java.time.Instant.ofEpochMilli(it).atZone(utc).toLocalDate()) }
                    picking = false
                }) { Text("Set date") }
            },
            dismissButton = { androidx.compose.material3.TextButton({ picking = false }) { Text("Cancel") } },
        ) {
            androidx.compose.material3.DatePicker(
                state, showModeToggle = false,
                title = { Text("When was this visit?", Modifier.padding(start = 24.dp, top = 16.dp)) },
            )
        }
    }
}

@Composable
private fun Rail(vm: AppViewModel) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
        Spacer(Modifier.padding(top = 8.dp))
        Tab.entries.forEach { t ->
            NavigationRailItem(
                selected = vm.tab == t,
                onClick = { vm.tab = t },
                enabled = t == Tab.PATIENTS || vm.patient != null,
                icon = {
                    Box {
                        Icon(TAB_ICONS.getValue(t), null)
                        if (t in vm.touched) TickBadge(Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-6).dp))
                    }
                },
                label = { Text(t.label, maxLines = 1) },
                colors = NavigationRailItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
            )
        }
    }
}

/** Small copper tick showing a section has been filled in today. */
@Composable
private fun TickBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.size(16.dp).clip(CircleShape).background(LocalGk.current.accent2),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.Check, "done today", Modifier.size(12.dp), tint = Color.White) }
}

@Composable
private fun Tabs(vm: AppViewModel) {
    val idx = Tab.entries.indexOf(vm.tab)
    ScrollableTabRow(
        selectedTabIndex = idx, edgePadding = 8.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        indicator = { pos ->
            TabRowDefaults.PrimaryIndicator(Modifier.tabIndicatorOffset(pos[idx]), width = 36.dp, color = LocalGk.current.accent2)
        },
    ) {
        Tab.entries.forEach { t ->
            val enabled = t == Tab.PATIENTS || vm.patient != null
            Tab(
                selected = vm.tab == t, onClick = { vm.tab = t },
                enabled = enabled,
                text = { Text(if (t in vm.touched) "${t.label} ✓" else t.label) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.85f else 0.35f),
            )
        }
    }
}

@Composable
private fun Body(vm: AppViewModel, modifier: Modifier) {
    Box(modifier.fillMaxSize()) {
        // faint full-body horse from the docs, as a watermark on the patient list
        AnimatedVisibility(vm.tab == Tab.PATIENTS, Modifier.align(Alignment.BottomEnd), enter = fadeIn(tween(800)), exit = fadeOut()) {
            Image(
                painterResource(R.drawable.full_body), null,
                Modifier.fillMaxWidth(0.9f).padding(bottom = 8.dp),
                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary.copy(alpha = 0.07f)),
            )
        }
        AnimatedContent(
            vm.tab,
            transitionSpec = {
                val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(tween(260)) { it / 6 * dir } + fadeIn(tween(260))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it / 6 * dir } + fadeOut(tween(200)))
            },
            label = "tabs",
        ) { tab ->
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 1100.dp).fillMaxWidth().padding(12.dp)) {
                    when (tab) {
                        Tab.PATIENTS -> PatientsScreen(vm)
                        Tab.GAIT -> GaitScreen(vm)
                        Tab.CONF -> ConformationScreen(vm)
                        Tab.PALP -> PalpationScreen(vm)
                        Tab.ROM -> RomScreen(vm)
                        Tab.TX -> TreatmentScreen(vm)
                        Tab.TRENDS -> TrendsScreen(vm)
                        Tab.REPORT -> ReportScreen(vm)
                    }
                    Spacer(Modifier.padding(bottom = 32.dp))
                }
            }
        }
    }
}

/** Header text: only saved visits are counted; the open one is "not saved yet" until Save visit. */
fun visitHeader(saved: Int, editing: Boolean) =
    (if (saved == 0) "No visits saved" else "$saved visit${if (saved == 1) "" else "s"} saved") +
        if (editing) " · editing a saved visit" else " · new visit not saved yet"
