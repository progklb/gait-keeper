package com.erl.gaitkeeper.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.erl.gaitkeeper.data.Cfg

@Composable
fun SectionCard(
    title: String? = null,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth().padding(bottom = 12.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, LocalGk.current.line),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null || trailing != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    trailing?.invoke()
                }
            }
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalGk.current.muted, modifier = Modifier.padding(top = 2.dp))
            }
            if (title != null || subtitle != null) Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = LocalGk.current.muted, modifier = modifier)

@Composable
fun NoteBanner(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(12.dp))
            .background(LocalGk.current.note).padding(horizontal = 14.dp, vertical = 10.dp),
    ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
}

/** A springy, pressable pill. Selected pills fill with [onColor]. */
@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onColor: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    minWidth: Int = 44,
    small: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(if (selected) onColor else MaterialTheme.colorScheme.surface, label = "pillBg")
    val fg by animateColorAsState(if (selected) (if (onColor.luminance() > 0.45f) Color(0xFF10232A) else Color.White) else MaterialTheme.colorScheme.onSurface, label = "pillFg")
    val scale by animateFloatAsState(
        when { pressed -> 0.9f; selected -> 1.04f; else -> 1f },
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium), label = "pillScale",
    )
    Box(
        modifier
            .scale(scale)
            .defaultMinSize(minWidth = minWidth.dp, minHeight = if (small) 36.dp else 44.dp)
            .clip(RoundedCornerShape(if (small) 18.dp else 12.dp))
            .background(bg.copy(alpha = if (enabled) 1f else 0.4f))
            .border(1.dp, if (selected) onColor else LocalGk.current.line, RoundedCornerShape(if (small) 18.dp else 12.dp))
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (small) 12.dp else 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = fg.copy(alpha = if (enabled) 1f else 0.3f),
            fontSize = if (small) 13.sp else 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/** 0..max score selector. Tapping the selected value clears it. */
@Composable
fun ScoreRow(selected: Int?, max: Int, onPick: (Int) -> Unit, min: Int = 0, labels: List<String>? = null, isEnabled: (Int) -> Boolean = { true }) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in min..max) Pill(labels?.getOrNull(i - min) ?: "$i", selected == i, { onPick(i) }, enabled = isEnabled(i))
    }
}

/** Finding chips (warm colour when ticked). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(items: List<String>, isOn: (String) -> Boolean, onToggle: (String) -> Unit, isEnabled: (String) -> Boolean = { true }) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { t ->
            Pill(t, isOn(t), { onToggle(t) }, onColor = LocalGk.current.accent2, enabled = isEnabled(t), small = true, minWidth = 0)
        }
    }
}

/** Segmented single-choice toggle (Left/Right, view pickers). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Toggle(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (k, label) -> Pill(label, selected == k, { onSelect(k) }) }
    }
}

@Composable
fun LabeledRow(label: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScoreLegend(names: List<String> = Cfg.SCALE_NAMES, showChanged: Boolean = false) {
    val gk = LocalGk.current
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        names.forEachIndexed { i, n ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(gk.score[i]).border(1.dp, gk.line, RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(4.dp))
                Text("$i $n", fontSize = 12.sp, color = gk.muted)
            }
        }
        if (showChanged) TrendKey()
    }
}

@Composable
fun Dot(color: Color, size: Int = 10) = Box(Modifier.size(size.dp).clip(CircleShape).background(color))

/** Key for the better / worse badges on the maps. */
@Composable
fun TrendKey() {
    val gk = LocalGk.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        TrendBadge(com.erl.gaitkeeper.Trend.BETTER)
        Text(" better than last visit   ", fontSize = 12.sp, color = gk.muted)
        TrendBadge(com.erl.gaitkeeper.Trend.WORSE)
        Text(" worse than last visit", fontSize = 12.sp, color = gk.muted)
    }
}

@Composable
fun TrendBadge(t: com.erl.gaitkeeper.Trend, size: Int = 14) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(trendColor(t, LocalGk.current.accent2)), contentAlignment = Alignment.Center) {
        Text(trendGlyph(t), fontSize = (size * 0.7).sp, color = Color.White, fontWeight = FontWeight.Bold, lineHeight = (size * 0.7).sp)
    }
}

/** Star a finding as a key finding: starred findings lead the owner summary and head the physio report. */
@Composable
fun KeyToggle(on: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.padding(top = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Pill(if (on) "★ Key finding" else "☆ Key finding", on, onToggle, onColor = KEY_GOLD, small = true, minWidth = 0)
        Text(
            if (on) "  Leads the owner summary." else "  Star it to lead the owner summary.",
            style = MaterialTheme.typography.bodySmall, color = LocalGk.current.muted,
        )
    }
}

/** Colour of key-finding stars. */
val KEY_GOLD = Color(0xFFC9932B)
