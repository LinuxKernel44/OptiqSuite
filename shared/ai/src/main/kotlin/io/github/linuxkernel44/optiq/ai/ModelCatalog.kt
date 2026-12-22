package io.github.linuxkernel44.optiq.ai

/** A file of a model, fetched from a fixed revision and checked against its known hash. */
data class ModelFile(val name: String, val url: String, val bytes: Long, val sha256: String)

/** What the user installs in one go. */
data class ModelPack(
    val id: String,
    val title: String,
    val summary: String,
    val files: List<ModelFile>,
    val license: String,
) {
    val bytes get() = files.sumOf { it.bytes }
}

object ModelCatalog {
    private fun file(repository: String, revision: String, path: String, name: String, bytes: Long, sha256: String) =
        ModelFile(name, "https://huggingface.co/$repository/resolve/$revision/$path", bytes, sha256)

    private const val SMALL = "f6d5376be1edb4d416d56da11e5397a961aca8ae"
    private const val LARGE = "8d43d974efc48399cb58957ad49c8b26bf5a109c"
    private const val SPEECH = "5359861c739e955e79d9a303bcbc70fb988958b1"

    /** The model file comes first and the vision file second. */
    val LIGHT = ModelPack(
        "light",
        "Light",
        "Qwen 3.5 2B. Faster, for phones with 8 GB of memory or more.",
        listOf(
            file("unsloth/Qwen3.5-2B-GGUF", SMALL, "Qwen3.5-2B-Q4_K_M.gguf", "Qwen3.5-2B-Q4_K_M.gguf", 1_280_835_840, "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223"),
            file("unsloth/Qwen3.5-2B-GGUF", SMALL, "mmproj-F16.gguf", "mmproj-Qwen3.5-2B-F16.gguf", 668_227_264, "7035e9cb8d7c6a9681d07eef9a364783e86ea4cd73faab2eabb4f43a101830c7"),
        ),
        "Apache 2.0",
    )

    val MAX = ModelPack(
        "max",
        "Max",
        "Qwen 3.5 4B. Understands pictures and requests better, for phones with 12 GB or more.",
        listOf(
            file("ggml-org/Qwen3.5-4B-GGUF", LARGE, "Qwen3.5-4B-Q4_K_M.gguf", "Qwen3.5-4B-Q4_K_M.gguf", 3_032_091_584, "217002fa8008ef4fc6d548353a3aebef055a96e6ff8e0e2c0953ef8254a89c14"),
            file("ggml-org/Qwen3.5-4B-GGUF", LARGE, "mmproj-Qwen3.5-4B-Q8_0.gguf", "mmproj-Qwen3.5-4B-Q8_0.gguf", 366_894_560, "5a5ba634d46f9888599963bfc52194eadf099e1efdbee46d71957d911cf62654"),
        ),
        "Apache 2.0",
    )

    val VOICE = ModelPack(
        "voice",
        "Voice",
        "Whisper base.en. Understands spoken English.",
        listOf(file("ggerganov/whisper.cpp", SPEECH, "ggml-base.en-q5_1.bin", "ggml-base.en-q5_1.bin", 59_721_011, "4baf70dd0d7c4247ba2b81fafd9c01005ac77c2f9ef064e00dcf195d0e2fdd2f")),
        "MIT",
    )

    val ALL = listOf(LIGHT, MAX, VOICE)

    /** The user's own vision model and projector, under fixed names. */
    const val CUSTOM = "custom"
    const val CUSTOM_MODEL = "custom-model.gguf"
    const val CUSTOM_VISION = "custom-mmproj.gguf"
}
