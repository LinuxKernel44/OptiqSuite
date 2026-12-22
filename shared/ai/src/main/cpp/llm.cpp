// Runs a vision language model with llama.cpp: one request at a time, constrained by a grammar.
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <cstring>
#include <memory>
#include <new>
#include <stdexcept>
#include <vector>

#include "ggml-backend.h"
#include "jni_util.h"
#include "llama.h"
#include "mtmd-helper.h"
#include "mtmd.h"

namespace {

constexpr int kBatch = 512;

struct ModelFree { void operator()(llama_model *m) const { llama_model_free(m); } };
struct ContextFree { void operator()(llama_context *c) const { llama_free(c); } };
struct VisionFree { void operator()(mtmd_context *c) const { mtmd_free(c); } };
struct BatchFree { void operator()(llama_batch_ext *b) const { llama_batch_ext_free(b); } };
struct SamplerFree { void operator()(llama_sampler *s) const { llama_sampler_free(s); } };
struct BitmapFree { void operator()(mtmd_bitmap *b) const { mtmd_bitmap_free(b); } };
struct ChunksFree { void operator()(mtmd_input_chunks *c) const { mtmd_input_chunks_free(c); } };

struct Session {
    // Freed in reverse order: the context and the vision encoder both use the model.
    std::unique_ptr<llama_model, ModelFree> model;
    std::unique_ptr<llama_context, ContextFree> context;
    std::unique_ptr<mtmd_context, VisionFree> vision;
    std::unique_ptr<llama_batch_ext, BatchFree> batch;
    std::atomic<bool> abort{false};
};

void logErrors(ggml_log_level level, const char *text, void *) {
    if (level == GGML_LOG_LEVEL_ERROR) __android_log_write(ANDROID_LOG_ERROR, "OptiqAi", text);
}

/** Durations only, never what was asked or answered. */
void logTime(const char *step, int64_t since, int count) {
    __android_log_print(ANDROID_LOG_INFO, "OptiqAi", "%s: %.1f s (%d tokens)", step, (ggml_time_us() - since) / 1e6, count);
}

bool shouldAbort(void *session) { return static_cast<Session *>(session)->abort.load(); }

/** Wraps the two messages the way the model was trained to read them. */
std::string prompt(const llama_model *model, const std::string &system, const std::string &user) {
    const char *layout = llama_model_chat_template(model, nullptr);
    const llama_chat_message messages[2] = {{"system", system.c_str()}, {"user", user.c_str()}};
    std::vector<char> text(2 * (system.size() + user.size()) + 1024);
    int length = llama_chat_apply_template(layout, messages, 2, true, text.data(), static_cast<int32_t>(text.size()));
    if (length < 0 || length > static_cast<int>(text.size())) throw std::runtime_error("This model's chat format is not supported");
    std::string result(text.data(), length);
    // Models that can think aloud are told not to: an empty thought block, as their own template does.
    if (layout && std::strstr(layout, "enable_thinking")) result += "<think>\n\n</think>\n\n";
    return result;
}

void decode(Session &s, const llama_token *tokens, int count, llama_pos &position) {
    llama_batch_ext *batch = s.batch.get();
    for (int start = 0; start < count; start += kBatch) {
        llama_batch_ext_clear(batch);
        const int size = std::min(kBatch, count - start);
        for (int i = 0; i < size; i++) {
            const int index = llama_batch_ext_add_token(batch, 0, tokens[start + i]);
            const llama_pos at = position + i;
            llama_batch_ext_set_pos(batch, index, &at);
        }
        llama_batch_ext_set_output_logits(batch, size - 1, true);
        if (llama_process(s.context.get(), LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            throw std::runtime_error(s.abort ? "Cancelled" : "The model could not process the request");
        }
        position += size;
    }
}

std::string generate(Session &s, const std::string &system, const std::string &user, const unsigned char *rgb, int width,
                     int height, const std::string &grammar, int maxTokens) {
    const llama_vocab *vocab = llama_model_get_vocab(s.model.get());
    llama_memory_clear(llama_get_memory(s.context.get()), true);
    llama_pos position = 0;
    int64_t started = ggml_time_us();

    if (rgb) {
        if (!s.vision) throw std::runtime_error("This model cannot look at pictures");
        const std::string text = prompt(s.model.get(), system, std::string(mtmd_default_marker()) + user);
        std::unique_ptr<mtmd_bitmap, BitmapFree> bitmap(mtmd_bitmap_init(width, height, rgb));
        std::unique_ptr<mtmd_input_chunks, ChunksFree> chunks(mtmd_input_chunks_init());
        const mtmd_input_text input{text.c_str(), text.size(), true, true};
        const mtmd_bitmap *bitmaps[1] = {bitmap.get()};
        if (mtmd_tokenize(s.vision.get(), chunks.get(), &input, bitmaps, 1) != 0) {
            throw std::runtime_error("The picture could not be prepared for the model");
        }
        if (mtmd_helper_eval_chunks(s.vision.get(), s.context.get(), chunks.get(), 0, 0, kBatch, true, &position) != 0) {
            throw std::runtime_error(s.abort ? "Cancelled" : "The model could not read the picture");
        }
    } else {
        const std::string text = prompt(s.model.get(), system, user);
        std::vector<llama_token> tokens(text.size() + 16);
        const int count = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), tokens.data(),
                                         static_cast<int32_t>(tokens.size()), true, true);
        if (count <= 0 || count + maxTokens > static_cast<int>(llama_n_ctx(s.context.get()))) {
            throw std::runtime_error("The request is too long");
        }
        decode(s, tokens.data(), count, position);
    }

    std::unique_ptr<llama_sampler, SamplerFree> sampler(llama_sampler_chain_init(llama_sampler_chain_default_params()));
    if (!grammar.empty()) {
        llama_sampler *rules = llama_sampler_init_grammar(vocab, grammar.c_str(), "root");
        if (!rules) throw std::runtime_error("The answer format is invalid");
        llama_sampler_chain_add(sampler.get(), rules);
    }
    // The same request gives the same answer, which is what an editing tool should do.
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_greedy());

    logTime("request read", started, position);
    started = ggml_time_us();

    std::string answer;
    int written = 0;
    for (int i = 0; i < maxTokens; i++) {
        if (s.abort) throw std::runtime_error("Cancelled");
        llama_token token = llama_sampler_sample(sampler.get(), s.context.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        char piece[256];
        const int length = llama_token_to_piece(vocab, token, piece, sizeof piece, 0, false);
        if (length > 0) answer.append(piece, length);
        decode(s, &token, 1, position);
        written++;
    }
    logTime("answer written", started, written);
    return answer;
}

Session *session(jlong handle) { return reinterpret_cast<Session *>(handle); }

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_io_github_linuxkernel44_optiq_ai_NativeLlm_init(JNIEnv *env, jobject, jbyteArray libraryDir) {
    llama_log_set(logErrors, nullptr);
    ggml_backend_load_all_from_path(optiq::toString(env, libraryDir).c_str());
    llama_backend_init();
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_linuxkernel44_optiq_ai_NativeLlm_load(JNIEnv *env, jobject, jbyteArray modelPath, jbyteArray visionPath,
                                                     jint contextSize, jint threads, jint imageTokens) {
    // No C++ exception may cross into Java: a damaged file must only produce an error.
    try {
        const int64_t started = ggml_time_us();
        auto s = std::make_unique<Session>();
        llama_model_params modelParams = llama_model_default_params();
        modelParams.n_gpu_layers = 0;
        s->model.reset(llama_model_load_from_file(optiq::toString(env, modelPath).c_str(), modelParams));
        if (!s->model) throw std::runtime_error("The model file could not be loaded");

        llama_context_params contextParams = llama_context_default_params();
        contextParams.n_ctx = contextSize;
        contextParams.n_batch = kBatch;
        contextParams.n_threads = threads;
        contextParams.n_threads_batch = threads;
        contextParams.abort_callback = shouldAbort;
        contextParams.abort_callback_data = s.get();
        s->context.reset(llama_init_from_model(s->model.get(), contextParams));
        if (!s->context) throw std::runtime_error("Not enough memory to run this model");

        const std::string vision = optiq::toString(env, visionPath);
        if (!vision.empty()) {
            mtmd_context_params visionParams = mtmd_context_params_default();
            visionParams.use_gpu = false;
            visionParams.n_threads = threads;
            visionParams.warmup = false;
            visionParams.print_timings = false;
            visionParams.image_max_tokens = imageTokens;
            s->vision.reset(mtmd_init_from_file(vision.c_str(), s->model.get(), visionParams));
            if (!s->vision) throw std::runtime_error("The vision file does not match the model");
        }
        s->batch.reset(llama_batch_ext_init(s->context.get()));
        logTime("model loaded", started, 0);
        return reinterpret_cast<jlong>(s.release());
    } catch (const std::bad_alloc &) {
        optiq::fail(env, "Not enough memory to run this model");
    } catch (const std::exception &e) {
        optiq::fail(env, e.what());
    }
    return 0;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_linuxkernel44_optiq_ai_NativeLlm_generate(JNIEnv *env, jobject, jlong handle, jbyteArray system,
                                                         jbyteArray user, jbyteArray rgb, jint width, jint height,
                                                         jbyteArray grammar, jint maxTokens) {
    try {
        std::vector<unsigned char> pixels;
        if (rgb) {
            if (width <= 0 || height <= 0 || env->GetArrayLength(rgb) != static_cast<int64_t>(width) * height * 3) {
                throw std::runtime_error("The picture has an unexpected size");
            }
            pixels.resize(env->GetArrayLength(rgb));
            env->GetByteArrayRegion(rgb, 0, static_cast<jsize>(pixels.size()), reinterpret_cast<jbyte *>(pixels.data()));
        }
        return optiq::toBytes(env, generate(*session(handle), optiq::toString(env, system), optiq::toString(env, user),
                                            rgb ? pixels.data() : nullptr, width, height, optiq::toString(env, grammar),
                                            maxTokens));
    } catch (const std::bad_alloc &) {
        optiq::fail(env, "Not enough memory to answer");
    } catch (const std::exception &e) {
        optiq::fail(env, e.what());
    }
    return nullptr;
}

// Safe to call from another thread while generate runs.
extern "C" JNIEXPORT void JNICALL
Java_io_github_linuxkernel44_optiq_ai_NativeLlm_setAbort(JNIEnv *, jobject, jlong handle, jboolean abort) {
    session(handle)->abort = abort;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_linuxkernel44_optiq_ai_NativeLlm_free(JNIEnv *, jobject, jlong handle) {
    delete session(handle);
}
