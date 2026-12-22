package io.github.linuxkernel44.optiq.ai

/** JNI entry points. Only the AI process touches these, so only it loads the libraries. */
internal object NativeLlm {
    init {
        System.loadLibrary("optiqai")
    }

    external fun init(libraryDir: ByteArray)
    external fun load(model: ByteArray, vision: ByteArray, contextSize: Int, threads: Int, imageTokens: Int): Long
    external fun generate(handle: Long, system: ByteArray, user: ByteArray, rgb: ByteArray?, width: Int, height: Int, grammar: ByteArray, maxTokens: Int): ByteArray
    external fun setAbort(handle: Long, abort: Boolean)
    external fun free(handle: Long)
}

internal object NativeSpeech {
    init {
        System.loadLibrary("optiqai")
    }

    external fun transcribe(model: ByteArray, pcm: ShortArray, threads: Int): ByteArray
}
