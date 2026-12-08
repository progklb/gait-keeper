package com.erl.gaitkeeper.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.erl.gaitkeeper.Celebrations
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** The six dots along the mane in the ERL logo, rippling like a horse's footfalls. */
@Composable
fun GallopDots(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val t by rememberInfiniteTransition(label = "dots").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "dotsT",
    )
    Canvas(modifier.size(84.dp, 26.dp)) {
        val n = 6
        for (i in 0 until n) {
            val phase = (t - i / n.toFloat()) * 2 * PI
            val lift = ((sin(phase) + 1) / 2).toFloat()
            val x = size.width * (i + 0.5f) / n
            // the logo's dots sit on a gentle arc
            val arc = (1 - sin(PI * (i + 0.5) / n)).toFloat() * size.height * 0.35f
            drawCircle(color.copy(alpha = 0.45f + 0.55f * lift), radius = size.height * (0.13f + 0.05f * lift), center = Offset(x, size.height * 0.62f + arc - lift * size.height * 0.3f))
        }
    }
}

private data class Particle(
    val emoji: String, val x: Float, val delay: Float, val speed: Float,
    val drift: Float, val spin: Float, val size: Float, val wobble: Float,
)

/**
 * Full-screen cheer shown after a visit is saved: emoji confetti (horses, carrots, stars)
 * tumbling down behind a springy message card. Dismisses itself, or on tap.
 */
@Composable
fun Celebration(message: String, onDone: () -> Unit) {
    val particles = remember(message) {
        List(46) {
            Particle(
                Celebrations.emojis.random(), Random.nextFloat(), Random.nextFloat() * 0.35f,
                0.75f + Random.nextFloat() * 0.6f, (Random.nextFloat() - 0.5f) * 0.25f,
                (Random.nextFloat() - 0.5f) * 720f, 20f + Random.nextFloat() * 18f, Random.nextFloat() * 6.28f,
            )
        }
    }
    val fall = remember(message) { Animatable(0f) }
    val pop = remember(message) { Animatable(0f) }
    val fade = remember(message) { Animatable(1f) }
    LaunchedEffect(message) {
        launch { fall.animateTo(1f, tween(3000, easing = LinearEasing)) }
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
        delay(2200)
        fade.animateTo(0f, tween(350))
        onDone()
    }
    val measurer = rememberTextMeasurer()
    val bounce by rememberInfiniteTransition(label = "horse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "hb",
    )
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = fade.value }
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(remember { MutableInteractionSource() }, null) { onDone() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            particles.forEach { p ->
                val life = ((fall.value - p.delay) / (1f - p.delay)).coerceIn(0f, 1f)
                if (life <= 0f) return@forEach
                val y = -60f + life * p.speed * (size.height + 120f)
                val x = (p.x + p.drift * life) * size.width + sin(p.wobble + life * 10f) * 18f
                val layout = measurer.measure(p.emoji, TextStyle(fontSize = p.size.sp))
                rotate(p.spin * life, pivot = Offset(x, y)) {
                    drawText(layout, topLeft = Offset(x - layout.size.width / 2f, y - layout.size.height / 2f))
                }
            }
        }
        Column(
            Modifier
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value; rotationZ = (1 - pop.value) * -12f }
                .widthIn(max = 420.dp)
                .padding(24.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("🐎", fontSize = 64.sp, modifier = Modifier.graphicsLayer { translationY = -bounce * 18f; rotationZ = (bounce - 0.5f) * 8f })
            Text(
                message, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp),
            )
            Text("Visit saved · ready for the next horse", style = MaterialTheme.typography.bodyMedium, color = LocalGk.current.muted, modifier = Modifier.padding(top = 6.dp))
            GallopDots(Modifier.padding(top = 10.dp).height(22.dp), LocalGk.current.accent2)
        }
    }
}

/** A gentle sweeping sheen used behind the header logo. */
@Composable
fun rememberSheen(): Float {
    val v by rememberInfiniteTransition(label = "sheen").animateFloat(
        -0.3f, 1.3f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "sheenF",
    )
    return v
}

@Suppress("unused")
private val labelStyle = TextStyle(fontWeight = FontWeight.Bold)
