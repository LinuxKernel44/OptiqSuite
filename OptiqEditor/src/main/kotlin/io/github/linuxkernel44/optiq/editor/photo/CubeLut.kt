package io.github.linuxkernel44.optiq.editor.photo

/** A 3D lookup table from a .cube file. [data] holds RGB triples with red changing fastest. */
class CubeLut(val size: Int, val data: FloatArray, val domainMin: FloatArray, val domainMax: FloatArray) {

    companion object {
        const val MAX_SIZE = 65

        /** Throws [IllegalArgumentException] with a readable reason when the text is not a 3D LUT. */
        fun parse(lines: Sequence<String>): CubeLut {
            var size = 0
            var data = FloatArray(0)
            var count = 0
            val min = floatArrayOf(0f, 0f, 0f)
            val max = floatArrayOf(1f, 1f, 1f)
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val words = line.split(SPACES)
                when (words[0]) {
                    "TITLE" -> Unit
                    "LUT_1D_SIZE" -> throw IllegalArgumentException("This is a 1D LUT; only 3D LUTs are supported")
                    "LUT_3D_SIZE" -> {
                        size = words.getOrNull(1)?.toIntOrNull() ?: 0
                        require(size in 2..MAX_SIZE) { "The LUT size must be between 2 and $MAX_SIZE" }
                        data = FloatArray(size * size * size * 3)
                    }
                    "DOMAIN_MIN" -> triple(words, 1, min)
                    "DOMAIN_MAX" -> triple(words, 1, max)
                    else -> {
                        // Other keywords are allowed by the format and carry nothing needed here.
                        if (words[0].first().isLetter()) continue
                        require(size > 0) { "The LUT has data before its size" }
                        require(words.size >= 3 && count + 3 <= data.size) { "The LUT data does not match its size" }
                        repeat(3) { data[count++] = requireNotNull(words[it].toFloatOrNull()) { "The LUT has an unreadable value" } }
                    }
                }
            }
            require(size > 0 && count == data.size) { "The LUT data is incomplete" }
            require((0..2).all { max[it] > min[it] }) { "The LUT domain is empty" }
            return CubeLut(size, data, min, max)
        }

        private fun triple(words: List<String>, from: Int, into: FloatArray) {
            repeat(3) { into[it] = requireNotNull(words.getOrNull(from + it)?.toFloatOrNull()) { "The LUT domain is unreadable" } }
        }

        private val SPACES = Regex("\\s+")
    }
}
