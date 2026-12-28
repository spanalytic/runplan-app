package dev.runplan.wear

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text

internal val Amber = Color(0xFFE2A93B)
internal val Signal = Color(0xFF2457F5)
/** "Ease off": the app's blue, light enough to read on black. */
internal val Blue = Color(0xFF6E92FF)
internal val Good = Color(0xFF4FBF95)
/** Buttons and cards on the black background. */
internal val Panel = Color(0xFF1F2937)
internal val Soft = Color(0xFFA9B4C2)
internal val Red = Color(0xFFFF8A73)

private val Condensed = FontFamily(
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

internal fun style(size: Int, weight: FontWeight = FontWeight.SemiBold) =
    TextStyle(fontFamily = Condensed, fontWeight = weight, fontSize = size.sp, lineHeight = (size + 2).sp, fontFeatureSettings = "tnum", textAlign = TextAlign.Center)

internal fun zoneColor(code: String): Color = when (code) {
    "E" -> Color(0xFF43A86F)
    "M", "HM" -> Color(0xFF3C7DD9)
    "T" -> Color(0xFFD99A1C)
    "I", "H" -> Color(0xFFE2512E)
    "R" -> Color(0xFFA447C9)
    "G" -> Signal
    else -> Color(0xFFC3CAD3)
}

/** The main thing to press on a screen. */
@Composable
internal fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Signal, ink: Color = Color.White, height: Dp = 48.dp, size: Int = 19, pad: Dp = 18.dp) {
    Box(
        modifier.height(height).clip(CircleShape).background(color).clickable(role = Role.Button, onClick = onClick).padding(horizontal = pad),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = style(size, FontWeight.Bold), color = ink, maxLines = 1) }
}

@Composable
internal fun RoundIcon(@DrawableRes icon: Int, label: String, onClick: () -> Unit, color: Color = Panel, ink: Color = Color.White, size: Dp = 48.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(color).clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), contentDescription = label, tint = ink, modifier = Modifier.size(size * 0.52f)) }
}

/** A line in a list you can tap: a coloured edge, a title and what's in it. */
@Composable
internal fun ListButton(title: String, about: String, edge: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(Panel)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 5.dp, height = 28.dp).clip(CircleShape).background(edge))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = style(17).copy(textAlign = TextAlign.Start), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(about, style = style(14).copy(textAlign = TextAlign.Start), color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
