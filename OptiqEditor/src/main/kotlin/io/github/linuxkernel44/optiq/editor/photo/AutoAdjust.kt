package io.github.linuxkernel44.optiq.editor.photo

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** What the scene calls for, as far as it changes what "correct" means. */
enum class Mood { NEUTRAL, NIGHT, WARM_LIGHT }

/**
 * Corrective slider values measured from a photo. They undo what is technically off and leave
 * what is deliberate: a night stays dark and a sunset stays warm.
 */
object AutoAdjust {

    /** [pixels] are the unedited photo as ARGB. Only the tone and color sliders are set. */
    fun measure(pixels: IntArray, mood: Mood = Mood.NEUTRAL): Adjustments {
        if (pixels.isEmpty()) return Adjustments()
        val luma = FloatArray(pixels.size)
        var red = 0.0
        var green = 0.0
        var blue = 0.0
        var grays = 0
        var chroma = 0.0
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16 and 0xFF) / 255f
            val g = (p shr 8 and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            luma[i] = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val high = max(r, max(g, b))
            val saturation = if (high == 0f) 0f else (high - min(r, min(g, b))) / high
            chroma += saturation
            // Near-gray midtones show the color of the light. Colorful and clipped areas do not.
            if (saturation < 0.3f && luma[i] in 0.2f..0.85f) {
                red += linear(r)
                green += linear(g)
                blue += linear(b)
                grays++
            }
        }
        luma.sort()
        fun percentile(share: Float) = luma[((luma.size - 1) * share).roundToInt()]
        val median = percentile(0.5f)
        val top = percentile(0.99f)

        // Exposure: bring the middle tone towards where a well exposed picture has it, gently,
        // and never so far that the highlights burn out.
        val target = if (mood == Mood.NIGHT) 0.2f else 0.45f
        var stops = 0.7f * log2(linear(target) / max(linear(median), 0.002f))
        val room = log2(0.97f / max(linear(top), 0.002f)) + 0.3f
        // A night that is lifted a full stop no longer looks like one.
        val most = if (mood == Mood.NIGHT) 0.5f else 1.5f
        stops = stops.coerceIn(-1.5f, max(0f, min(most, room)))
        if (abs(stops) < 0.2f) stops = 0f
        val gain = 2f.pow(stops)

        // Contrast, from the range the picture will cover after the exposure change.
        val dark = encoded(linear(percentile(0.02f)) * gain)
        val light = encoded(linear(percentile(0.98f)) * gain)
        val contrast = ((0.75f - (light - dark)) * 100f).coerceIn(0f, 35f)

        val burnt = luma.count { it > 0.96f } / luma.size.toFloat()
        val crushed = luma.count { it < 0.06f } / luma.size.toFloat()
        val highlights = -min(50f, max(0f, burnt - 0.01f) * 500f)
        val shadows = if (mood == Mood.NIGHT) 0f else min(45f, max(0f, crushed - 0.05f) * 200f)

        var temperature = 0f
        var tint = 0f
        if (grays > pixels.size / 20) {
            val r = (red / grays).toFloat()
            val g = (green / grays).toFloat()
            val b = (blue / grays).toFloat()
            // The values that would make those grays neutral in the renderer, applied in part.
            temperature = (b - r) / (0.30f * (r + b)) * 60f
            val cooled = (r + b) / 2f
            tint = (g - cooled) / (0.22f * g + 0.12f * cooled) * 60f
            if (mood != Mood.NEUTRAL && temperature < 0f) temperature *= 0.25f
        }

        val colorful = chroma / pixels.size
        // A black and white picture is left alone.
        val saturation = if (colorful > 0.04 && colorful < 0.18) 12f else 0f

        fun tidy(value: Float, limit: Float) = value.coerceIn(-limit, limit).roundToInt().let { if (abs(it) < 4) 0f else it.toFloat() }
        return Adjustments(
            exposure = (stops * 50f).roundToInt().toFloat(),
            contrast = tidy(contrast, 35f),
            highlights = tidy(highlights, 50f),
            shadows = tidy(shadows, 45f),
            temperature = tidy(temperature, 50f),
            tint = tidy(tint, 40f),
            saturation = saturation,
        )
    }

    private fun linear(value: Float): Float = if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)

    private fun encoded(value: Float): Float {
        val clipped = value.coerceIn(0f, 1f)
        return if (clipped <= 0.0031308f) clipped * 12.92f else 1.055f * clipped.pow(1f / 2.4f) - 0.055f
    }
}
