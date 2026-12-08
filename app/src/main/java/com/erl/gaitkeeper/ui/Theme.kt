package com.erl.gaitkeeper.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.erl.gaitkeeper.logic.SeriesColor

/**
 * Palette built from the ERL logo's deep teal (#002C39) with a complementary warm copper,
 * a soft sea-glass, a sand neutral and a violet for the third chart line.
 */
object Erl {
    val Teal = Color(0xFF002C39)
    val TealMid = Color(0xFF0F5868)
    val TealSoft = Color(0xFF3F8C99)
    val SeaGlass = Color(0xFF8FD1C8)
    val Copper = Color(0xFFD9763F)
    val CopperSoft = Color(0xFFF2B48C)
    val Sand = Color(0xFFF7F4EE)
    val Violet = Color(0xFF7A6FB0)
    val Night = Color(0xFF0A1B21)
}

@Immutable
data class GkColors(
    val score: List<Color>,
    val accent2: Color,
    val chart: Map<SeriesColor, Color>,
    val header: Color,
    val onHeader: Color,
    val muted: Color,
    val line: Color,
    val note: Color,
)

private val LightGk = GkColors(
    score = listOf(Color(0xFFE2ECEA), Color(0xFFF3DC8C), Color(0xFFF0A65E), Color(0xFFD9584A)),
    accent2 = Erl.Copper,
    chart = mapOf(SeriesColor.PRIMARY to Erl.TealMid, SeriesColor.SECONDARY to Erl.Copper, SeriesColor.TERTIARY to Erl.Violet),
    header = Erl.Teal, onHeader = Color.White,
    muted = Color(0xFF5E6B6E), line = Color(0xFFDAD6CC), note = Color(0xFFE3F1EE),
)

private val DarkGk = GkColors(
    score = listOf(Color(0xFF2A3A3E), Color(0xFF8A7A2C), Color(0xFFB5702F), Color(0xFFA8433A)),
    accent2 = Color(0xFFEE9665),
    chart = mapOf(SeriesColor.PRIMARY to Erl.SeaGlass, SeriesColor.SECONDARY to Color(0xFFEE9665), SeriesColor.TERTIARY to Color(0xFFA99CE0)),
    header = Color(0xFF00222C), onHeader = Color.White,
    muted = Color(0xFF93A6AA), line = Color(0xFF2B3E44), note = Color(0xFF15333A),
)

/** Light palette forced for PDFs regardless of the device theme. */
val PdfGk = LightGk

val LocalGk = staticCompositionLocalOf { LightGk }

private val LightScheme = lightColorScheme(
    primary = Erl.TealMid, onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE7E6), onPrimaryContainer = Erl.Teal,
    secondary = Erl.Copper, onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE1CF), onSecondaryContainer = Color(0xFF4A2410),
    tertiary = Erl.Violet, onTertiary = Color.White,
    background = Erl.Sand, onBackground = Color(0xFF15262B),
    surface = Color.White, onSurface = Color(0xFF15262B),
    surfaceVariant = Color(0xFFEFEBE3), onSurfaceVariant = Color(0xFF4E5C5F),
    outline = Color(0xFFCFCABE), outlineVariant = Color(0xFFE2DED4),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF6CC4C9), onPrimary = Erl.Teal,
    primaryContainer = Erl.TealMid, onPrimaryContainer = Color(0xFFCFE7E6),
    secondary = Color(0xFFEE9665), onSecondary = Color(0xFF3A1A08),
    secondaryContainer = Color(0xFF6B3517), onSecondaryContainer = Color(0xFFFFDBC8),
    tertiary = Color(0xFFA99CE0),
    background = Erl.Night, onBackground = Color(0xFFE6EEEF),
    surface = Color(0xFF11262D), onSurface = Color(0xFFE6EEEF),
    surfaceVariant = Color(0xFF1B3239), onSurfaceVariant = Color(0xFFB2C3C6),
    outline = Color(0xFF3C545B), outlineVariant = Color(0xFF2B3E44),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
)

@Composable
fun GaitKeeperTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGk provides if (dark) DarkGk else LightGk) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
