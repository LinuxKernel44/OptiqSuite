package io.github.linuxkernel44.optiq.camera.ai

import io.github.linuxkernel44.optiq.camera.engine.CaptureMode
import io.github.linuxkernel44.optiq.camera.engine.FlashMode
import io.github.linuxkernel44.optiq.camera.engine.Setup
import io.github.linuxkernel44.optiq.camera.engine.VideoChoice
import io.github.linuxkernel44.optiq.camera.engine.ZoomChoice

data class Scene(val subject: String, val scene: String, val light: String, val moving: Boolean, val tip: String)

/** One setting worth changing for a scene, in words and as a change. */
data class Suggestion(val label: String, val setup: Setup)

/** What the phone can do right now, so that nothing impossible is suggested. */
data class Possible(val mode: CaptureMode, val front: Boolean, val hasTwo: Boolean, val hasWide: Boolean, val raw: Boolean)

/** A spoken setup: what to change in the camera, and on the screen. */
data class SpokenSetup(val setup: Setup, val timerSeconds: Int?, val grid: Boolean?, val reply: String) {
    val changes get() = !setup.isEmpty || timerSeconds != null || grid != null
}

/**
 * The prompts, and the reading of the answers. The model only says what it sees or hears; which
 * settings follow from that is decided here, where it can be checked.
 */
object Advisor {
    private val SCENES = listOf("portrait", "group", "landscape", "city", "night", "food", "product", "indoor", "macro", "animal", "sport", "document", "sunset", "other")
    private val LIGHTS = listOf("bright sun", "soft daylight", "overcast", "golden hour", "backlit", "indoor warm", "indoor cool", "low light", "night lights")

    val SCENE_SYSTEM = "You are a photography coach looking through the camera viewfinder. Describe the scene with the given choices. " +
        "Answer in JSON with: subject (a few words); scene, one of ${SCENES.joinToString()}; light, one of ${LIGHTS.joinToString()}; " +
        "moving (true only if the subject is in motion); tip (one short, concrete sentence about how to frame or light this exact view)."

    const val SCENE_QUESTION = "Coach me."

    val SCENE_GRAMMAR: String = """
        root ::= "{\"subject\":\"" char{1,48} "\",\"scene\":\"" scene "\",\"light\":\"" light "\",\"moving\":" ("true" | "false") ",\"tip\":\"" char{1,140} "\"}"
        scene ::= ${SCENES.joinToString(" | ") { "\"$it\"" }}
        light ::= ${LIGHTS.joinToString(" | ") { "\"$it\"" }}
        char ::= [^"\\\x00-\x1F]
    """.trimIndent()

    private fun text(answer: String, name: String) = Regex("\"$name\":\"([^\"]*)").find(answer)?.groupValues?.get(1)?.trim()

    fun scene(answer: String): Scene? {
        val scene = text(answer, "scene") ?: return null
        return Scene(
            subject = text(answer, "subject").orEmpty(),
            scene = scene,
            light = text(answer, "light").orEmpty(),
            moving = answer.contains("\"moving\":true"),
            tip = text(answer, "tip").orEmpty(),
        )
    }

    fun suggestions(seen: Scene, can: Possible): List<Suggestion> {
        val found = mutableListOf<Suggestion>()
        val photo = can.mode == CaptureMode.PHOTO
        val two = !can.front && can.hasTwo && seen.scene in setOf("portrait", "food", "product")
        if (two) {
            found += Suggestion("2× lens", Setup(zoom = ZoomChoice.TWO))
        }
        if (!can.front && can.hasWide && seen.scene == "landscape") found += Suggestion("Wide lens", Setup(zoom = ZoomChoice.WIDE))
        val night = seen.scene == "night" || seen.light == "night lights" || seen.light == "low light"
        // RAW is the whole sensor, which has no 2× crop: offer one or the other.
        if (photo && can.raw && !two && (night || seen.scene == "landscape" || seen.scene == "city" || seen.scene == "sunset")) {
            found += Suggestion("RAW + JPEG", Setup(raw = true))
        }
        when {
            seen.scene == "sunset" || seen.light == "golden hour" -> found += Suggestion("−0.7 EV to keep the color", Setup(stops = -0.7f))
            seen.scene == "night" || seen.light == "night lights" -> found += Suggestion("−0.7 EV to keep it night", Setup(stops = -0.7f))
            seen.light == "backlit" -> found += Suggestion("+0.7 EV for the subject", Setup(stops = 0.7f))
        }
        // A fast shutter needs light: in the dark it would only add noise.
        if (photo && !night && (seen.moving || seen.scene == "sport")) {
            found += Suggestion("1/500 s to freeze motion", Setup(shutterNs = 1_000_000_000L / 500))
        }
        return found
    }

    /** Folds several suggestions into one change. */
    fun combine(suggestions: List<Suggestion>): Setup = suggestions.map { it.setup }.fold(Setup()) { all, next ->
        all.copy(
            zoom = next.zoom ?: all.zoom,
            raw = next.raw ?: all.raw,
            stops = next.stops ?: all.stops,
            shutterNs = next.shutterNs ?: all.shutterNs,
        )
    }

    private val NAMES = linkedMapOf(
        "mode" to listOf("photo", "video"),
        "camera" to listOf("front", "rear"),
        "zoom" to listOf("wide", "1x", "2x", "tele"),
        "video" to listOf("slow motion", "4k", "1080p"),
        "timer" to listOf("off", "3 seconds", "10 seconds"),
        "flash" to listOf("off", "auto", "on"),
        "brightness" to listOf("darker", "normal", "brighter"),
        "raw" to listOf("on", "off"),
        "grid" to listOf("on", "off"),
    )

    val SETUP_SYSTEM = """
        You set up a camera from what the photographer says. Answer in JSON with changes, a list of {"set": name, "to": value}, and a short reply. Names and values: ${NAMES.entries.joinToString("; ") { (name, values) -> "$name: ${values.joinToString()}" }}. Change only what was asked for or is clearly needed. Examples:
        request: slow motion of my dog running
        {"changes":[{"set":"mode","to":"video"},{"set":"video","to":"slow motion"}],"reply":"Slow motion video, ready."}
        request: group selfie, give me time to get in
        {"changes":[{"set":"mode","to":"photo"},{"set":"camera","to":"front"},{"set":"timer","to":"10 seconds"}],"reply":"Front camera with a 10 second timer."}
        request: the whole mountain, and I will edit it later
        {"changes":[{"set":"mode","to":"photo"},{"set":"zoom","to":"wide"},{"set":"raw","to":"on"}],"reply":"Wide lens, saving RAW."}
        request: hello
        {"changes":[],"reply":"Tell me what you want to shoot."}
    """.trimIndent()

    val SETUP_GRAMMAR: String = buildString {
        appendLine("""root ::= "{\"changes\":[" (change ("," change){0,5})? "],\"reply\":\"" char{0,100} "\"}"""")
        appendLine("change ::= " + NAMES.keys.joinToString(" | "))
        // One rule per name, so that a value can only come from that name's own list.
        NAMES.forEach { (name, values) ->
            val choices = values.joinToString(" | ") { "\"$it\"" }
            appendLine("""$name ::= "{\"set\":\"$name\",\"to\":\"" ($choices) "\"}"""")
        }
        append("""char ::= [^"\\\x00-\x1F]""")
    }

    fun spoken(answer: String): SpokenSetup {
        val changes = Regex("\"set\":\"([a-z]+)\",\"to\":\"([^\"]*)\"").findAll(answer)
            .filter { it.groupValues[2] in NAMES[it.groupValues[1]].orEmpty() }
            .associate { it.groupValues[1] to it.groupValues[2] }
        val setup = Setup(
            mode = when (changes["mode"]) {
                "photo" -> CaptureMode.PHOTO
                "video" -> CaptureMode.VIDEO
                // Asking for a kind of video is asking for video.
                else -> changes["video"]?.let { CaptureMode.VIDEO }
            },
            front = changes["camera"]?.let { it == "front" },
            zoom = when (changes["zoom"]) {
                "wide" -> ZoomChoice.WIDE
                "1x" -> ZoomChoice.ONE
                "2x" -> ZoomChoice.TWO
                "tele" -> ZoomChoice.TELE
                else -> null
            },
            video = when (changes["video"]) {
                "slow motion" -> VideoChoice.SLOW
                "4k" -> VideoChoice.UHD
                "1080p" -> VideoChoice.FHD
                else -> null
            },
            flash = when (changes["flash"]) {
                "off" -> FlashMode.OFF
                "auto" -> FlashMode.AUTO
                "on" -> FlashMode.ON
                else -> null
            },
            stops = when (changes["brightness"]) {
                "darker" -> -1f
                "normal" -> 0f
                "brighter" -> 1f
                else -> null
            },
            raw = changes["raw"]?.let { it == "on" },
        )
        val timer = when (changes["timer"]) {
            "off" -> 0
            "3 seconds" -> 3
            "10 seconds" -> 10
            else -> null
        }
        return SpokenSetup(setup, timer, changes["grid"]?.let { it == "on" }, text(answer, "reply").orEmpty())
    }
}
