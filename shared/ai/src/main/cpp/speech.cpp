// Turns a short English recording into text with whisper.cpp.
#include <algorithm>
#include <cstdint>
#include <vector>

#include "jni_util.h"
#include "whisper.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_linuxkernel44_optiq_ai_NativeSpeech_transcribe(JNIEnv *env, jobject, jbyteArray modelPath, jshortArray pcm,
                                                              jint threads) {
    try {
        std::vector<int16_t> samples(env->GetArrayLength(pcm));
        env->GetShortArrayRegion(pcm, 0, static_cast<jsize>(samples.size()), samples.data());
        std::vector<float> audio(samples.size());
        for (size_t i = 0; i < samples.size(); i++) audio[i] = samples[i] / 32768.0f;
        // Whisper needs at least a second of sound.
        audio.resize(std::max<size_t>(audio.size(), WHISPER_SAMPLE_RATE * 11 / 10), 0.0f);

        whisper_context_params contextParams = whisper_context_default_params();
        contextParams.use_gpu = false;
        whisper_context *context =
            whisper_init_from_file_with_params(optiq::toString(env, modelPath).c_str(), contextParams);
        if (!context) {
            optiq::fail(env, "The voice model could not be loaded");
            return nullptr;
        }
        whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        params.language = "en";
        params.n_threads = threads;
        params.no_timestamps = true;
        params.print_progress = false;
        params.print_realtime = false;
        params.suppress_blank = true;
        params.suppress_nst = true;
        std::string text;
        const int status = whisper_full(context, params, audio.data(), static_cast<int>(audio.size()));
        if (status == 0) {
            for (int i = 0; i < whisper_full_n_segments(context); i++) text += whisper_full_get_segment_text(context, i);
        }
        whisper_free(context);
        if (status != 0) {
            optiq::fail(env, "The recording could not be understood");
            return nullptr;
        }
        return optiq::toBytes(env, text);
    } catch (...) {
        optiq::fail(env, "The recording could not be understood");
    }
    return nullptr;
}
