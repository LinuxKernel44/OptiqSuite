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

/** The vivid palette shared by both apps. */
object OptiqColors {
    val Ink = Color(0xFF140B33)
    val Violet = Color(0xFF2A1470)
    val Mint = Color(0xFF2EF2D0)
    val OnMint = Color(0xFF08251F)
    val Sun = Color(0xFFFFD94D)
    val OnSun = Color(0xFF2A1600)
    val Coral = Color(0xFFFF5F7A)
    val Record = Color(0xFFFF3D5A)
    val Glass = Color(0x8C160A34)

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

private fun body(size: Int, weight: FontWeight = FontWeight.Medium) =
    TextStyle(fontFamily = InterFamily, fontSize = size.sp, fontWeight = weight, lineHeight = (size + 6).sp)

private fun head(size: Int) =
    TextStyle(fontFamily = SoraFamily, fontSize = size.sp, fontWeight = FontWeight.Bold, lineHeight = (size + 7).sp)

@Composable
fun OptiqTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = OptiqColors.Mint,
            onPrimary = OptiqColors.OnMint,
            secondary = OptiqColors.Sun,
            background = OptiqColors.Ink,
            onBackground = Color.White,
            surface = OptiqColors.Violet,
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
