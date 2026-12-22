package io.github.linuxkernel44.optiq.ai

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * The model files on disk. A file only gets its real name once its content has been checked, so
 * whatever is present under that name can be used. Read by both the app and the AI process.
 */
class ModelFiles(private val directory: File) {

    fun file(name: String) = File(directory, name)

    fun has(file: ModelFile) = file(file.name).length() == file.bytes

    fun installed(pack: ModelPack) = pack.files.all(::has)

    val hasCustom get() = file(ModelCatalog.CUSTOM_MODEL).isFile && file(ModelCatalog.CUSTOM_VISION).isFile

    /** The vision model the user chose if it is still installed, else the best one there is. */
    fun activeTier(): String? {
        val installed = listOfNotNull(
            ModelCatalog.MAX.id.takeIf { installed(ModelCatalog.MAX) },
            ModelCatalog.LIGHT.id.takeIf { installed(ModelCatalog.LIGHT) },
            ModelCatalog.CUSTOM.takeIf { hasCustom },
        )
        val chosen = file(CHOICE).takeIf { it.isFile }?.readText()?.trim()
        return chosen?.takeIf { it in installed } ?: installed.firstOrNull()
    }

    fun choose(tier: String) {
        directory.mkdirs()
        file(CHOICE).writeText(tier)
    }

    /** The model and vision files of [tier]. */
    fun visionModel(tier: String): Pair<File, File> = when (tier) {
        ModelCatalog.CUSTOM -> file(ModelCatalog.CUSTOM_MODEL) to file(ModelCatalog.CUSTOM_VISION)
        else -> {
            val pack = if (tier == ModelCatalog.MAX.id) ModelCatalog.MAX else ModelCatalog.LIGHT
            file(pack.files[0].name) to file(pack.files[1].name)
        }
    }

    /** Changes whenever the files of [tier] do, so that a loaded model is not taken for a newer one. */
    fun stamp(tier: String) = visionModel(tier).toList().joinToString { "${it.name}:${it.length()}:${it.lastModified()}" }

    val voiceModel get() = file(ModelCatalog.VOICE.files[0].name)

    fun delete(pack: ModelPack) = pack.files.forEach { file(it.name).delete() }

    fun deleteCustom() {
        file(ModelCatalog.CUSTOM_MODEL).delete()
        file(ModelCatalog.CUSTOM_VISION).delete()
    }

    private companion object {
        const val CHOICE = "active"
    }
}

/** Copies [input] to [output], returning the SHA-256 of what passed through. */
fun copyHashing(input: InputStream, output: OutputStream?, onProgress: (Long) -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(1 shl 20)
    var total = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
        output?.write(buffer, 0, count)
        total += count
        onProgress(total)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
