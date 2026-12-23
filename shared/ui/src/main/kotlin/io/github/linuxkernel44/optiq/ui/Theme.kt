package io.github.linuxkernel44.optiq.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Black and graphite, so that only the pictures carry color, with one accent for what is set. */
object OptiqColors {
    val Black = Color(0xFF000000)
    /** Panels that hold controls. */
    val Surface = Color(0xFF111113)

    /** Buttons and fields that sit on a panel. */
    val Raised = Color(0xFF222226)
    val Hairline = Color(0x1FFFFFFF)
    val Muted = Color(0xFF8E8E96)
    val Accent = Color(0xFFFFC53D)
    val OnAccent = Color(0xFF1C1300)
    val Record = Color(0xFFFF453A)
    val Glass = Color(0xB32A2A2D)

    /** Neutral surround and chrome used while judging color. */
    val NeutralSurround = Color(0xFF6B6B6B)
    val NeutralPanel = Color(0xFF262626)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variableFamily(resource: Int) = FontFamily(
    listOf(400, 500, 600, 700).map { weight ->
        Font(
            resource,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
        )
    },
)

val SoraFamily = variableFamily(R.font.sora)
val InterFamily = variableFamily(R.font.inter)

/** Figures all take the same width, so that a changing value does not shift what is around it. */
private fun body(size: Int, weight: FontWeight = FontWeight.Medium) =
    TextStyle(fontFamily = InterFamily, fontSize = size.sp, fontWeight = weight, lineHeight = (size + 6).sp, fontFeatureSettings = "tnum")

private fun head(size: Int) =
    TextStyle(fontFamily = SoraFamily, fontSize = size.sp, fontWeight = FontWeight.Bold, lineHeight = (size + 7).sp)

@Composable
fun OptiqTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = OptiqColors.Accent,
            onPrimary = OptiqColors.OnAccent,
            secondary = Color.White,
            background = OptiqColors.Black,
            onBackground = Color.White,
            surface = OptiqColors.Surface,
            onSurface = Color.White,
        ),
        typography = Typography(
            headlineMedium = head(28),
            titleLarge = head(19),
            titleMedium = head(15),
            bodyLarge = body(15),
            bodyMedium = body(13),
            bodySmall = body(12),
            labelLarge = body(13, FontWeight.SemiBold),
            labelMedium = body(12, FontWeight.SemiBold),
            labelSmall = body(11, FontWeight.SemiBold),
        ),
        content = content,
    )
}
