package io.github.linuxkernel44.optiq.editor.photo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

/** Writes an edit as text, one setting per line. Unknown lines are ignored when reading. */
object EditCodec {

    fun encode(a: Adjustments): String = buildList {
        add("exposure=${a.exposure}")
        add("contrast=${a.contrast}")
        add("highlights=${a.highlights}")
        add("shadows=${a.shadows}")
        add("temperature=${a.temperature}")
        add("tint=${a.tint}")
        add("saturation=${a.saturation}")
        add("vignette=${a.vignette}")
        add("curve.master=${points(a.curves.master)}")
        add("curve.red=${points(a.curves.red)}")
        add("curve.green=${points(a.curves.green)}")
        add("curve.blue=${points(a.curves.blue)}")
        add("mixer=${a.mixer.joinToString(";") { "${it.hue},${it.saturation},${it.luminance}" }}")
        add("grade=${listOf(a.grade.shadows, a.grade.midtones, a.grade.highlights).joinToString(";") { "${it.hue},${it.amount},${it.luminance}" }}")
        a.lut?.let { add("lut=$it") }
        add("lutAmount=${a.lutAmount}")
        add("quarterTurns=${a.quarterTurns}")
        add("mirrored=${a.mirrored}")
    }.joinToString("\n")

    /** Null when the text is damaged. */
    fun decode(text: String): Adjustments? = runCatching {
        val values = text.lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val none = Adjustments()
        fun number(name: String, otherwise: Float) = values[name]?.toFloat() ?: otherwise
        fun curve(name: String) = values["curve.$name"]?.let { line ->
            line.split(';').map { point -> point.split(',').let { CurvePoint(it[0].toFloat(), it[1].toFloat()) } }
        } ?: Curve.IDENTITY
        fun triples(name: String) = values[name]?.split(';')?.map { part -> part.split(',').map { it.toFloat() } }
        val mixer = triples("mixer")?.map { Hsl(it[0], it[1], it[2]) }?.takeIf { it.size == ColorBand.entries.size }
        val grade = triples("grade")?.map { Wheel(it[0], it[1], it[2]) }?.takeIf { it.size == 3 }
        Adjustments(
            exposure = number("exposure", 0f),
            contrast = number("contrast", 0f),
            highlights = number("highlights", 0f),
            shadows = number("shadows", 0f),
            temperature = number("temperature", 0f),
            tint = number("tint", 0f),
            saturation = number("saturation", 0f),
            vignette = number("vignette", 0f),
            curves = Curves(curve("master"), curve("red"), curve("green"), curve("blue")),
            mixer = mixer ?: none.mixer,
            grade = grade?.let { Grade(it[0], it[1], it[2]) } ?: none.grade,
            lut = values["lut"],
            lutAmount = number("lutAmount", 100f),
            quarterTurns = values["quarterTurns"]?.toInt()?.mod(4) ?: 0,
            mirrored = values["mirrored"] == "true",
        )
    }.getOrNull()

    private fun points(curve: List<CurvePoint>) = curve.joinToString(";") { "${it.x},${it.y}" }
}

/** The edit of each photo, kept by this app between visits. The photos are never changed. */
class Edits(private val context: Context) {
    private val prefs = context.getSharedPreferences("edits", Context.MODE_PRIVATE)

    /** Name and size identify a file however it was opened: library, camera or another app. */
    fun key(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) "${it.getString(0)}|${it.getLong(1)}" else null
        }
    }.getOrNull() ?: uri.toString()

    fun load(key: String): Adjustments? = prefs.getString(key, null)?.let(EditCodec::decode)

    fun save(key: String, adjustments: Adjustments) {
        prefs.edit().apply {
            if (adjustments == Adjustments()) remove(key) else putString(key, EditCodec.encode(adjustments))
        }.apply()
    }
}
