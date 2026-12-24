package io.github.linuxkernel44.optiq.editor.photo

data class CurvePoint(val x: Float, val y: Float)

/** Tone curves over 0..1: one for all channels and one for each. */
data class Curves(
    val master: List<CurvePoint> = Curve.IDENTITY,
    val red: List<CurvePoint> = Curve.IDENTITY,
    val green: List<CurvePoint> = Curve.IDENTITY,
    val blue: List<CurvePoint> = Curve.IDENTITY,
)

/** The eight color ranges of the mixer, with the hue each one is centered on. */
enum class ColorBand(val title: String, val hue: Float) {
    RED("Red", 0f), ORANGE("Orange", 30f), YELLOW("Yellow", 60f), GREEN("Green", 120f),
    AQUA("Aqua", 180f), BLUE("Blue", 240f), PURPLE("Purple", 270f), MAGENTA("Magenta", 300f),
}

data class Hsl(val hue: Float = 0f, val saturation: Float = 0f, val luminance: Float = 0f)

/** A color wheel: [hue] in degrees, [amount] 0..100, [luminance] -100..100. */
data class Wheel(val hue: Float = 0f, val amount: Float = 0f, val luminance: Float = 0f)

data class Grade(val shadows: Wheel = Wheel(), val midtones: Wheel = Wheel(), val highlights: Wheel = Wheel())

/** A complete, non-destructive description of an edit. Sliders run from -100 to 100. */
data class Adjustments(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val vignette: Float = 0f,
    val curves: Curves = Curves(),
    /** One entry per [ColorBand]. */
    val mixer: List<Hsl> = List(ColorBand.entries.size) { Hsl() },
    val grade: Grade = Grade(),
    /** File name of an imported 3D LUT, and how much of it is mixed in. */
    val lut: String? = null,
    val lutAmount: Float = 100f,
    /** Clockwise quarter turns, applied before [mirrored]. */
    val quarterTurns: Int = 0,
    val mirrored: Boolean = false,
) {
    /** Rotates what is on screen clockwise, whether or not it is mirrored. */
    fun rotated() = copy(quarterTurns = (quarterTurns + if (mirrored) 3 else 1) % 4)

    fun flipped() = copy(mirrored = !mirrored)

    /** The same framing without any tonal change, used to compare with the original. */
    fun geometryOnly() = Adjustments(quarterTurns = quarterTurns, mirrored = mirrored)

    fun outputSize(width: Int, height: Int): Pair<Int, Int> =
        if (quarterTurns % 2 == 0) width to height else height to width
}

/** Undo and redo. A slider drag counts as one step, recorded when it is released. */
class History<T>(initial: T) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()

    var committed: T = initial
        private set

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun commit(value: T) {
        if (value == committed) return
        past.addLast(committed)
        if (past.size > LIMIT) past.removeFirst()
        committed = value
        future.clear()
    }

    /** Replaces the current step, so that a refinement is undone together with what it refines. */
    fun amend(value: T) {
        committed = value
        future.clear()
    }

    fun undo(): T {
        if (canUndo) {
            future.addLast(committed)
            committed = past.removeLast()
        }
        return committed
    }

    fun redo(): T {
        if (canRedo) {
            past.addLast(committed)
            committed = future.removeLast()
        }
        return committed
    }

    private companion object {
        const val LIMIT = 100
    }
}
