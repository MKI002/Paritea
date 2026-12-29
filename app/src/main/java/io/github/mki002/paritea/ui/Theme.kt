package io.github.mki002.paritea.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.mki002.paritea.R

/** Colours of Unraid's own Black and White themes. */
@Immutable
data class Palette(
    val dark: Boolean,
    val bg: Color, val card: Color, val ink: Color, val mute: Color, val line: Color, val track: Color,
    val orange: Color, val green: Color, val red: Color, val idle: Color,
)

val Black = Palette(
    true, Color(0xFF1D1B1B), Color(0xFF262626), Color(0xFFF2F2F2), Color(0xFFABABAB), Color(0xFF3A3838), Color(0xFF404040),
    Color(0xFFFF8C2F), Color(0xFF3FD03F), Color(0xFFFF6B5E), Color(0xFF808080),
)
val White = Palette(
    false, Color(0xFFF2F2F2), Color(0xFFFFFFFF), Color(0xFF1D1B1B), Color(0xFF5E5E5E), Color(0xFFDEDEDE), Color(0xFFE3E3E3),
    Color(0xFFB84A00), Color(0xFF2F7A0A), Color(0xFFC81E1E), Color(0xFF8E8E8E),
)

val Brand = Brush.horizontalGradient(listOf(Color(0xFFE22828), Color(0xFFFF8C2F)))
val BarBrush = Brush.horizontalGradient(listOf(Color(0xFFD61F1F), Color(0xFFCC4E00)))
private val UseGreen = Brush.horizontalGradient(listOf(Color(0xFF127A05), Color(0xFF17BF0B)))
private val UseOrange = Brush.horizontalGradient(listOf(Color(0xFFCE7C10), Color(0xFFF0940A)))
private val UseRed = Brush.horizontalGradient(listOf(Color(0xFF941C00), Color(0xFFDE1100)))

fun usage(percent: Int, warning: Int = 85, critical: Int = 90): Brush =
    if (critical > 0 && percent >= critical) UseRed else if (warning > 0 && percent >= warning) UseOrange else UseGreen

@OptIn(ExperimentalTextApi::class)
private fun face(res: Int, w: Int) =
    Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val OpenSans = FontFamily(face(R.font.open_sans, 400), face(R.font.open_sans, 600), face(R.font.open_sans, 700))
val Mono = FontFamily(face(R.font.jetbrains_mono, 400))

val LocalPalette = staticCompositionLocalOf { Black }
val Body = TextStyle(fontFamily = OpenSans, fontSize = 15.sp, lineHeight = 21.sp, fontFeatureSettings = "tnum")

val pal: Palette @Composable get() = LocalPalette.current

@Composable
fun Themed(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "black" -> true; "white" -> false; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalPalette provides if (dark) Black else White, content = content)
}
