package io.github.linuxkernel44.optiq.editor.photo

/** The sliders the model can move, under the names it knows them by. */
enum class AiSlider(
    val key: String,
    /** How far a little, clearly and a lot move the slider. */
    private val steps: IntArray,
    val read: (Adjustments) -> Float,
    val write: (Adjustments, Float) -> Adjustments,
) {
    EXPOSURE("exposure", intArrayOf(12, 25, 45), { it.exposure }, { a, v -> a.copy(exposure = v) }),
    CONTRAST("contrast", intArrayOf(15, 30, 50), { it.contrast }, { a, v -> a.copy(contrast = v) }),
    HIGHLIGHTS("highlights", intArrayOf(25, 45, 70), { it.highlights }, { a, v -> a.copy(highlights = v) }),
    SHADOWS("shadows", intArrayOf(20, 40, 65), { it.shadows }, { a, v -> a.copy(shadows = v) }),
    TEMPERATURE("temperature", intArrayOf(15, 30, 50), { it.temperature }, { a, v -> a.copy(temperature = v) }),
    TINT("tint", intArrayOf(12, 25, 40), { it.tint }, { a, v -> a.copy(tint = v) }),
    SATURATION("saturation", intArrayOf(18, 35, 55), { it.saturation }, { a, v -> a.copy(saturation = v) }),
    VIGNETTE("vignette", intArrayOf(20, 40, 65), { it.vignette }, { a, v -> a.copy(vignette = v) });

    /** [amount] is -3..3 without 0. */
    fun move(adjustments: Adjustments, amount: Int): Adjustments {
        val from = read(adjustments)
        // "A lot less color" means black and white.
        if (this == SATURATION && amount == -3) return write(adjustments, -100f)
        val step = steps[(kotlin.math.abs(amount) - 1).coerceIn(0, 2)] * if (amount < 0) -1 else 1
        // Removing a vignette ends at none: going further would light up the corners.
        val floor = if (this == VIGNETTE) minOf(from, 0f) else -100f
        return write(adjustments, (from + step).coerceIn(floor, 100f))
    }
}

data class AiMove(val slider: AiSlider, val amount: Int)

data class AiAnswer(val moves: List<AiMove>, val reply: String) {
    fun applyTo(adjustments: Adjustments) = moves.fold(adjustments) { edited, move -> move.slider.move(edited, move.amount) }
}

/** What the model is asked and how its answer is read. */
object AiEdit {
    val SYSTEM = """
        You turn a request about a photo into slider moves. Sliders: exposure (brighter/darker), contrast (punchy/flat), highlights (bright areas), shadows (dark areas; up = more detail in the dark), temperature (up = warmer, down = cooler), tint (up = magenta, down = green), saturation (up = more colorful, down = muted or black and white), vignette (up = darker corners). Move only the sliders the request calls for. Amounts: 1 = a little, 2 = clearly, 3 = a lot; negative numbers move down. Answer in JSON. If the request asks for no change to the photo, moves is empty. Examples:
        request: cooler and more punchy
        {"moves":[{"slider":"temperature","amount":-2},{"slider":"contrast","amount":2}],"reply":"Cooler, with more punch."}
        request: too bright
        {"moves":[{"slider":"exposure","amount":-2}],"reply":"Darkened a bit."}
        request: faded vintage
        {"moves":[{"slider":"contrast","amount":-2},{"slider":"saturation","amount":-1},{"slider":"temperature","amount":1},{"slider":"shadows","amount":2}],"reply":"Softer, muted and slightly warm."}
        request: too green
        {"moves":[{"slider":"tint","amount":2}],"reply":"Less green."}
        request: black and white
        {"moves":[{"slider":"saturation","amount":-3}],"reply":"Black and white."}
        request: hello
        {"moves":[],"reply":"Tell me how the photo should look."}
    """.trimIndent()

    val GRAMMAR: String = """
        root ::= "{\"moves\":[" (move ("," move){0,4})? "],\"reply\":\"" char{0,100} "\"}"
        move ::= "{\"slider\":\"" slider "\",\"amount\":" amount "}"
        slider ::= ${AiSlider.entries.joinToString(" | ") { "\"${it.key}\"" }}
        amount ::= "-3" | "-2" | "-1" | "1" | "2" | "3"
        char ::= [^"\\\x00-\x1F]
    """.trimIndent()

    private val MOVE = Regex("\"slider\":\"([a-z]+)\",\"amount\":(-?[1-3])")
    private val REPLY = Regex("\"reply\":\"([^\"]*)")

    /** Reads what it can, so that an answer cut short still counts. One move per slider. */
    fun parse(answer: String): AiAnswer {
        val moves = MOVE.findAll(answer).mapNotNull { match ->
            val slider = AiSlider.entries.firstOrNull { it.key == match.groupValues[1] } ?: return@mapNotNull null
            AiMove(slider, match.groupValues[2].toInt())
        }.distinctBy { it.slider }.toList()
        return AiAnswer(moves, REPLY.find(answer)?.groupValues?.get(1)?.trim().orEmpty())
    }

    val SCENE_SYSTEM = "You sort photos. Answer in JSON with scene, one of portrait, group, landscape, city, night, food, product, indoor, macro, animal, sunset, other."

    val SCENE_GRAMMAR = """
        root ::= "{\"scene\":\"" ("portrait" | "group" | "landscape" | "city" | "night" | "food" | "product" | "indoor" | "macro" | "animal" | "sunset" | "other") "\"}"
    """.trimIndent()

    fun scene(answer: String) = Regex("\"scene\":\"([a-z]+)\"").find(answer)?.groupValues?.get(1)

    fun mood(scene: String?) = when (scene) {
        "night" -> Mood.NIGHT
        "sunset" -> Mood.WARM_LIGHT
        else -> Mood.NEUTRAL
    }
}
