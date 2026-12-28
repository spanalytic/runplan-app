package dev.runplan.app.ui.theme

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.runplan.core.PaceStatus
import dev.runplan.core.Zone
import dev.runplan.shared.res.Res
import dev.runplan.shared.res.barlow_condensed_bold
import dev.runplan.shared.res.barlow_condensed_semibold
import dev.runplan.shared.res.barlow_medium
import dev.runplan.shared.res.barlow_regular
import dev.runplan.shared.res.barlow_semibold
import org.jetbrains.compose.resources.Font

object Palette {
    val Paper = Color(0xFFF2F4F6)
    val Surface = Color(0xFFFFFFFF)
    val Ink = Color(0xFF16202E)
    val Slate = Color(0xFF5B6675)
    val Line = Color(0xFFD9DEE4)
    val Signal = Color(0xFF2457F5)
    val Amber = Color(0xFFE2A93B)
    val Good = Color(0xFF3F9C7A)

    /** Light fills behind chips and empty blocks, and the text that goes on them. */
    val Soft = Color(0xFFE6EAEF)
    val GoodSoft = Color(0xFFE3F3EC)
    val GoodText = Color(0xFF1F6B4E)
    val WarnSoft = Color(0xFFFBEBD0)
    val WarnText = Color(0xFF8A5A00)
    val BlueSoft = Color(0xFFE8EEFF)
    val BlueText = Color(0xFF1A3FB8)

    /** The run screen's dial, on its dark background: lit parts and their words. */
    val DialSlow = Color(0xFFE2A93B)
    val DialOn = Color(0xFF4FBF95)
    val DialFast = Color(0xFF6E92FF)

    /**
     * Zone colours, validated for colour-blind separation and normal-vision distance
     * (dataviz validator, light surface). M and HM share a hue: a plan uses one or the other.
     */
    fun zone(z: Zone?): Color = when (z) {
        Zone.E -> Color(0xFF43A86F)
        Zone.M, Zone.HM -> Color(0xFF3C7DD9)
        Zone.T -> Color(0xFFD99A1C)
        Zone.I -> Color(0xFFE2512E)
        Zone.R -> Color(0xFFA447C9)
        Zone.G -> Signal
        null -> Color(0xFFC3CAD3)
    }

    /** By stored zone code; "H" (hill effort) shows as hard. */
    fun zone(code: String): Color = if (code == "H") zone(Zone.I) else zone(Zone.entries.firstOrNull { it.code == code })

    /** Relative intensity used for bar heights in the workout shape. */
    fun height(z: Zone?): Float = when (z) {
        Zone.E -> 0.38f
        Zone.M -> 0.58f
        Zone.HM -> 0.66f
        Zone.T -> 0.74f
        Zone.G -> 0.8f
        Zone.I -> 0.9f
        Zone.R -> 1f
        null -> 0.22f
    }

    /** Background of the run screen: dark, tinted amber when too slow and blue when too fast, so it shows at a glance. */
    fun field(s: PaceStatus): Color = when (s) {
        PaceStatus.SLOW -> Color(0xFF4A3510)
        PaceStatus.FAST -> Color(0xFF16307F)
        PaceStatus.IN_BAND, PaceStatus.NONE -> Ink
    }
}

/** The big numbers and headings. */
val Condensed: FontFamily
    @Composable get() = FontFamily(
        Font(Res.font.barlow_condensed_semibold, FontWeight.SemiBold),
        Font(Res.font.barlow_condensed_bold, FontWeight.Bold),
    )

val Body: FontFamily
    @Composable get() = FontFamily(
        Font(Res.font.barlow_regular, FontWeight.Normal),
        Font(Res.font.barlow_medium, FontWeight.Medium),
        Font(Res.font.barlow_semibold, FontWeight.SemiBold),
    )

/** Tabular figures so paces and clocks don't jitter as digits change. */
private const val TNUM = "tnum"

private fun typography(condensed: FontFamily, body: FontFamily) = Typography(
    displayLarge = TextStyle(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 96.sp, lineHeight = 92.sp, fontFeatureSettings = TNUM),
    displayMedium = TextStyle(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 56.sp, fontFeatureSettings = TNUM),
    displaySmall = TextStyle(fontFamily = condensed, fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 42.sp, fontFeatureSettings = TNUM),
    headlineMedium = TextStyle(fontFamily = condensed, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontFamily = condensed, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = body, fontSize = 17.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontFamily = body, fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = body, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp, fontFeatureSettings = TNUM),
    labelSmall = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 14.sp, fontFeatureSettings = TNUM),
)

private val colors = lightColorScheme(
    primary = Palette.Signal,
    onPrimary = Color.White,
    secondary = Palette.Ink,
    onSecondary = Color.White,
    background = Palette.Paper,
    onBackground = Palette.Ink,
    surface = Palette.Surface,
    onSurface = Palette.Ink,
    surfaceVariant = Palette.Paper,
    onSurfaceVariant = Palette.Slate,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.Surface,
    surfaceContainerLow = Palette.Paper,
    outline = Palette.Line,
    outlineVariant = Palette.Line,
    error = Color(0xFFC2402A),
)

/** Outlined buttons: blue words, like the text buttons. */
@Composable
fun outlined(): ButtonColors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Signal)

@Composable
fun RunPlanTheme(content: @Composable () -> Unit) {
    val condensed = Condensed
    val body = Body
    MaterialTheme(colorScheme = colors, typography = remember(condensed, body) { typography(condensed, body) }, content = content)
}
