package io.github.linuxkernel44.optiq.editor.photo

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
