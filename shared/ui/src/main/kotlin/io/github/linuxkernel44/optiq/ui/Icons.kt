package io.github.linuxkernel44.optiq.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Stroke icons drawn for Optiq Suite on a 24 dp grid. */
object OptiqIcons {
    private fun stroke(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    val FlashOn = stroke("flashOn", "M13 3L5 14h6l-1 7l8-11h-6z")
    val FlashOff = stroke("flashOff", "M13 3L9.5 8M7 11.500L5 14h6l-1 7l4-5.500M15.500 10H18l-2 2.800M4 4l16 16")
    val FlashAuto = stroke("flashAuto", "M10 3L3 14h5l-1 7l7-10H9z M14 21l3.500-9L21 21M15.200 18h4.600")
    val Grid = stroke("grid", "M4 4h16v16H4zM9.300 4v16M14.700 4v16M4 9.300h16M4 14.700h16")
    val Level = stroke("level", "M2 12h5M17 12h5M12 9a3 3 0 1 0 0.010 0")
    val Timer = stroke("timer", "M12 7a7 7 0 1 0 0.010 0M12 11v3l2 1M9 3h6")
    val Flip = stroke("flip", "M4 9a8 8 0 0 1 14-3l2 2M20 4v4h-4M20 15a8 8 0 0 1-14 3l-2-2M4 20v-4h4")
    val Sliders = stroke("sliders", "M4 7h9M17 7h3M4 17h3M11 17h9M15 5v4M9 15v4")
    val Info = stroke("info", "M12 3a9 9 0 1 0 0.010 0M12 11v6M12 7.500v0.200")
    val Back = stroke("back", "M15 5l-7 7l7 7")
    val Undo = stroke("undo", "M9 6L4 11l5 5M4 11h10a6 6 0 0 1 6 6v1")
    val Redo = stroke("redo", "M15 6l5 5l-5 5M20 11H10a6 6 0 0 0-6 6v1")
    val Compare = stroke("compare", "M12 3v18M9 6H4v12h5M15 6h5v12h-5")
    val RotateRight = stroke("rotate", "M5 12a7 7 0 1 0 2.500-5.400M7 2.500v4.300h4.300")
    val Mirror = stroke("mirror", "M12 3v18M9 7L3 17h6zM15 7l6 10h-6z")
    val Palette = stroke("eye", "M2 12s4-7 10-7s10 7 10 7s-4 7-10 7s-10-7-10-7zM12 9a3 3 0 1 0 0.010 0")
    val Share = stroke("share", "M12 3v12M8 7l4-4l4 4M5 12v8h14v-8")
    val Photo = stroke("photo", "M4 5h16v14H4zM4 16l5-5l4 4l3-3l4 4M15 8.500v0.200")
    val Video = stroke("video", "M3 6h13v12H3zM16 10l5-3v10l-5-3")
    val Play = stroke("play", "M8 5l11 7l-11 7z")
    val Pause = stroke("pause", "M8 5v14M16 5v14")
    val Sound = stroke("sound", "M4 9v6h4l5 4V5L8 9zM16 9a4 4 0 0 1 0 6M18.500 6.500a8 8 0 0 1 0 11")
    val Sparkle = stroke("sparkle", "M11 4l1.800 5.200L18 11l-5.200 1.800L11 18l-1.800-5.200L4 11l5.200-1.800zM18.500 3v4M16.500 5h4")
    val Mic = stroke("mic", "M12 4a3 3 0 0 0-3 3v4a3 3 0 0 0 6 0V7a3 3 0 0 0-3-3zM6 11a6 6 0 0 0 12 0M12 17v4M8 21h8")
    val Stop = stroke("stop", "M7 7h10v10H7z")
    val Send = stroke("send", "M5 12h13M13 6l6 6l-6 6")
    val Camera = stroke("camera", "M4 8h3l2-3h6l2 3h3v11H4zM12 10a3.500 3.500 0 1 0 0.010 0")
    val Chevron = stroke("chevron", "M9 5l7 7l-7 7")
    val More = stroke("more", "M5 11a1 1 0 1 0 0.010 0M12 11a1 1 0 1 0 0.010 0M19 11a1 1 0 1 0 0.010 0")
    val Download = stroke("download", "M12 4v11M7 11l5 5l5-5M5 20h14")
    val Scope = stroke("scope", "M3 20h18M4 16l3-7l3 4l4-10l3 8l3-3")
    val Muted = stroke("muted", "M4 9v6h4l5 4V5L8 9zM17 9l5 6M22 9l-5 6")
}
