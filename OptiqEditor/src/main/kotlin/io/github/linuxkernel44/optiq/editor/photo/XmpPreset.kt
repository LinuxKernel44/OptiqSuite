package io.github.linuxkernel44.optiq.editor.photo

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

/** Reads and writes the Camera Raw settings (crs) used by Lightroom presets. */
object XmpPreset {
    private const val CRS = "http://ns.adobe.com/camera-raw-settings/1.0/"
    private const val RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    private const val MAX_BYTES = 2_000_000

    /** [adjustments] with the preset applied, and the names of its settings that have no equivalent here. */
    class Result(val adjustments: Adjustments, val ignored: List<String>)

    fun apply(bytes: ByteArray, onto: Adjustments): Result {
        require(bytes.size <= MAX_BYTES) { "This file is too large to be a preset" }
        // A preset never needs a DTD, and refusing one rules out entity tricks.
        require(!String(bytes, Charsets.ISO_8859_1).contains("<!DOCTYPE")) { "This file is not a preset" }
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = runCatching { factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)) }
            .getOrElse { throw IllegalArgumentException("This file is not a preset") }

        val values = mutableMapOf<String, String>()
        val curves = mutableMapOf<String, List<CurvePoint>>()
        val descriptions = document.getElementsByTagNameNS(RDF, "Description")
        for (i in 0 until descriptions.length) {
            val description = descriptions.item(i) as Element
            val attributes = description.attributes
            for (j in 0 until attributes.length) {
                val attribute = attributes.item(j)
                if (attribute.namespaceURI == CRS) values[attribute.localName] = attribute.nodeValue
            }
            var child: Node? = description.firstChild
            while (child != null) {
                if (child is Element && child.namespaceURI == CRS) {
                    val name = child.localName
                    if (name.startsWith("ToneCurvePV2012")) curves[name] = points(child)
                    else if (child.getElementsByTagNameNS(RDF, "li").length == 0) values[name] = child.textContent.trim()
                }
                child = child.nextSibling
            }
        }
        require(values.isNotEmpty() || curves.isNotEmpty()) { "This file holds no Lightroom settings" }

        val used = mutableSetOf<String>()
        fun number(name: String): Float? = values[name]?.trim()?.removePrefix("+")?.toFloatOrNull()?.also { used += name }
        fun slider(name: String, fallback: Float) = number(name)?.coerceIn(-100f, 100f) ?: fallback

        fun curve(name: String, fallback: List<CurvePoint>) = curves[name]?.takeIf { it.size >= 2 } ?: fallback
        fun wheel(current: Wheel, hue: String, amount: String, luminance: String) = Wheel(
            number(hue)?.coerceIn(0f, 360f) ?: current.hue,
            number(amount)?.coerceIn(0f, 100f) ?: current.amount,
            slider(luminance, current.luminance),
        )

        val adjustments = onto.copy(
            exposure = number("Exposure2012")?.let { (it * STOPS).coerceIn(-100f, 100f) } ?: onto.exposure,
            contrast = slider("Contrast2012", onto.contrast),
            highlights = slider("Highlights2012", onto.highlights),
            shadows = slider("Shadows2012", onto.shadows),
            temperature = slider("IncrementalTemperature", onto.temperature),
            tint = slider("IncrementalTint", onto.tint),
            saturation = slider("Saturation", onto.saturation),
            // Lightroom darkens the corners with negative amounts, this editor with positive ones.
            vignette = number("PostCropVignetteAmount")?.let { -it.coerceIn(-100f, 100f) } ?: onto.vignette,
            curves = Curves(
                curve("ToneCurvePV2012", onto.curves.master),
                curve("ToneCurvePV2012Red", onto.curves.red),
                curve("ToneCurvePV2012Green", onto.curves.green),
                curve("ToneCurvePV2012Blue", onto.curves.blue),
            ),
            mixer = ColorBand.entries.map { band ->
                val current = onto.mixer[band.ordinal]
                Hsl(
                    slider("HueAdjustment${band.title}", current.hue),
                    slider("SaturationAdjustment${band.title}", current.saturation),
                    slider("LuminanceAdjustment${band.title}", current.luminance),
                )
            },
            grade = Grade(
                wheel(onto.grade.shadows, "SplitToningShadowHue", "SplitToningShadowSaturation", "ColorGradeShadowLum"),
                wheel(onto.grade.midtones, "ColorGradeMidtoneHue", "ColorGradeMidtoneSat", "ColorGradeMidtoneLum"),
                wheel(onto.grade.highlights, "SplitToningHighlightHue", "SplitToningHighlightSaturation", "ColorGradeHighlightLum"),
            ),
        )
        // Only settings that would have changed something are worth mentioning.
        val ignored = values.filter { (name, value) ->
            name !in used && name in NOT_SUPPORTED && value.removePrefix("+").toFloatOrNull()?.let { it != NOT_SUPPORTED[name] } == true
        }.keys.sorted()
        return Result(adjustments, ignored)
    }

    fun write(a: Adjustments, name: String): String {
        val settings = StringBuilder()
        fun add(key: String, value: Float) = settings.append("\n    crs:$key=\"${value.roundToInt()}\"")
        settings.append("\n    crs:Exposure2012=\"${String.format(Locale.US, "%.2f", a.exposure / STOPS)}\"")
        add("Contrast2012", a.contrast)
        add("Highlights2012", a.highlights)
        add("Shadows2012", a.shadows)
        add("IncrementalTemperature", a.temperature)
        add("IncrementalTint", a.tint)
        add("Saturation", a.saturation)
        add("PostCropVignetteAmount", -a.vignette)
        for (band in ColorBand.entries) {
            val hsl = a.mixer[band.ordinal]
            add("HueAdjustment${band.title}", hsl.hue)
            add("SaturationAdjustment${band.title}", hsl.saturation)
            add("LuminanceAdjustment${band.title}", hsl.luminance)
        }
        add("SplitToningShadowHue", a.grade.shadows.hue)
        add("SplitToningShadowSaturation", a.grade.shadows.amount)
        add("ColorGradeShadowLum", a.grade.shadows.luminance)
        add("ColorGradeMidtoneHue", a.grade.midtones.hue)
        add("ColorGradeMidtoneSat", a.grade.midtones.amount)
        add("ColorGradeMidtoneLum", a.grade.midtones.luminance)
        add("SplitToningHighlightHue", a.grade.highlights.hue)
        add("SplitToningHighlightSaturation", a.grade.highlights.amount)
        add("ColorGradeHighlightLum", a.grade.highlights.luminance)

        fun curve(key: String, points: List<CurvePoint>) = buildString {
            append("\n   <crs:$key><rdf:Seq>")
            points.forEach { append("<rdf:li>${(it.x * 255).roundToInt()}, ${(it.y * 255).roundToInt()}</rdf:li>") }
            append("</rdf:Seq></crs:$key>")
        }
        val title = name.replace("&", "&amp;").replace("<", "&lt;")
        return """<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="$RDF">
  <rdf:Description rdf:about=""
    xmlns:crs="$CRS"
    crs:PresetType="Normal"
    crs:ProcessVersion="11.0"
    crs:HasSettings="True"$settings>
   <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">$title</rdf:li></rdf:Alt></crs:Name>${curve("ToneCurvePV2012", a.curves.master)}${curve("ToneCurvePV2012Red", a.curves.red)}${curve("ToneCurvePV2012Green", a.curves.green)}${curve("ToneCurvePV2012Blue", a.curves.blue)}
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
"""
    }

    private fun points(element: Element): List<CurvePoint> {
        val items = element.getElementsByTagNameNS(RDF, "li")
        return (0 until items.length).mapNotNull { index ->
            val parts = items.item(index).textContent.split(",").mapNotNull { it.trim().toFloatOrNull() }
            if (parts.size == 2) CurvePoint((parts[0] / 255f).coerceIn(0f, 1f), (parts[1] / 255f).coerceIn(0f, 1f)) else null
        }.sortedBy { it.x }.distinctBy { it.x }.take(64)
    }

    /** Exposure slider units per stop. */
    private const val STOPS = 50f

    /** Common settings without an equivalent, each with the value that means "off". */
    private val NOT_SUPPORTED = mapOf(
        "Whites2012" to 0f, "Blacks2012" to 0f, "Clarity2012" to 0f, "Texture" to 0f, "Dehaze" to 0f,
        "Vibrance" to 0f, "Sharpness" to 0f, "LuminanceSmoothing" to 0f, "GrainAmount" to 0f,
        "ParametricShadows" to 0f, "ParametricDarks" to 0f, "ParametricLights" to 0f, "ParametricHighlights" to 0f,
    )
}
