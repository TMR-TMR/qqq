#include <jni.h>
#include <android/log.h>
#include <llama.h>

#include <algorithm>
#include <mutex>
#include <string>
#include <vector>
#include <cstdint>

#define LOG_TAG "QnetLlama"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::mutex g_mutex;
static llama_model * g_model = nullptr;
static llama_context * g_context = nullptr;
static bool g_backend_initialized = false;


static jstring to_java_utf8(JNIEnv * env, const std::string & value) {
    std::vector<jchar> utf16;
    utf16.reserve(value.size());
    for (size_t i = 0; i < value.size();) {
        const uint8_t c = static_cast<uint8_t>(value[i]);
        uint32_t cp = 0;
        size_t n = 0;
        if (c < 0x80) { cp = c; n = 1; }
        else if ((c & 0xE0) == 0xC0 && i + 1 < value.size()) { cp = c & 0x1F; n = 2; }
        else if ((c & 0xF0) == 0xE0 && i + 2 < value.size()) { cp = c & 0x0F; n = 3; }
        else if ((c & 0xF8) == 0xF0 && i + 3 < value.size()) { cp = c & 0x07; n = 4; }
        else { utf16.push_back(static_cast<jchar>(0xFFFD)); ++i; continue; }
        bool valid = true;
        for (size_t j = 1; j < n; ++j) {
            const uint8_t d = static_cast<uint8_t>(value[i + j]);
            if ((d & 0xC0) != 0x80) { valid = false; break; }
            cp = (cp << 6) | (d & 0x3F);
        }
        if (!valid) { utf16.push_back(static_cast<jchar>(0xFFFD)); ++i; continue; }
        i += n;
        if (cp <= 0xFFFF) utf16.push_back(static_cast<jchar>(cp));
        else if (cp <= 0x10FFFF) {
            cp -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            utf16.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        } else utf16.push_back(static_cast<jchar>(0xFFFD));
    }
    return env->NewString(utf16.data(), static_cast<jsize>(utf16.size()));
}

static void unload_locked() {
    if (g_context) {
        llama_free(g_context);
        g_context = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}

static jstring to_java(JNIEnv * env, const std::string & value) {
    return env->NewStringUTF(value.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_qnet_mobile_NativeLlama_nativeLoad(JNIEnv * env, jobject, jstring path, jint threads) {
    const char * chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return to_java(env, "Could not read model path");
    const std::string model_path(chars);
    env->ReleaseStringUTFChars(path, chars);

    std::lock_guard<std::mutex> lock(g_mutex);
    unload_locked();

    if (!g_backend_initialized) {
        llama_backend_init();
        g_backend_initialized = true;
    }

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0; // CPU-only baseline; no unverified GPU/NPU claims.
    g_model = llama_model_load_from_file(model_path.c_str(), model_params);
    if (!g_model) {
        return to_java(env, "llama.cpp could not load this GGUF model. Check its format and available RAM.");
    }

    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = 1024;
    context_params.n_batch = 256;
    context_params.n_threads = std::clamp(static_cast<int>(threads), 1, 4);
    context_params.n_threads_batch = std::clamp(static_cast<int>(threads), 1, 4);
    g_context = llama_init_from_model(g_model, context_params);
    if (!g_context) {
        unload_locked();
        return to_java(env, "Model metadata loaded, but the inference context could not be created.");
    }
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_qnet_mobile_NativeLlama_nativeGenerateStreaming(JNIEnv * env, jobject, jstring prompt, jint max_tokens, jfloat temperature, jobject listener) {
    const char * chars = env->GetStringUTFChars(prompt, nullptr);
    if (!chars) return to_java(env, "Could not read prompt");
    std::string input(chars);
    env->ReleaseStringUTFChars(prompt, chars);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_context) return to_java(env, "No model is loaded.");

    llama_memory_clear(llama_get_memory(g_context), true);
    const llama_vocab * vocab = llama_model_get_vocab(g_model);

    // Use the chat template embedded in the GGUF metadata (ChatML, Llama 3, etc.).
    const char * chat_template = llama_model_chat_template(g_model, nullptr);
    if (chat_template) {
        llama_chat_message messages[2] = {
            { "system", "You are Qnet, a helpful assistant. Respond in the language used by the user." },
            { "user", input.c_str() }
        };
        const int32_t needed = llama_chat_apply_template(chat_template, messages, 2, true, nullptr, 0);
        if (needed > 0) {
            std::vector<char> formatted(static_cast<size_t>(needed) + 1);
            const int32_t written = llama_chat_apply_template(chat_template, messages, 2, true, formatted.data(), static_cast<int32_t>(formatted.size()));
            if (written > 0) input.assign(formatted.data(), static_cast<size_t>(written));
            else LOGE("Chat template formatting failed; falling back to plain prompt");
        } else {
            LOGE("GGUF chat template unsupported by llama.cpp; falling back to plain prompt");
        }
    }

    std::vector<llama_token> tokens(std::max<size_t>(input.size() + 16, 128));
    int32_t token_count = llama_tokenize(
        vocab, input.c_str(), static_cast<int32_t>(input.size()),
        tokens.data(), static_cast<int32_t>(tokens.size()), true, false
    );
    if (token_count < 0) {
        tokens.resize(static_cast<size_t>(-token_count));
        token_count = llama_tokenize(
            vocab, input.c_str(), static_cast<int32_t>(input.size()),
            tokens.data(), static_cast<int32_t>(tokens.size()), true, false
        );
    }
    if (token_count <= 0) return to_java(env, "Prompt tokenization failed.");
    tokens.resize(static_cast<size_t>(token_count));
    // Keep prompt batches within the context batch limit while retaining the latest conversation.
    if (tokens.size() > 240) {
        tokens.erase(tokens.begin(), tokens.end() - 240);
    }
    token_count = static_cast<int32_t>(tokens.size());

    llama_batch batch = llama_batch_get_one(tokens.data(), token_count);
    if (llama_decode(g_context, batch) != 0) return to_java(env, "The model rejected the prompt. Context may be too small.");

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (temperature <= 0.01f) {
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    std::string output;
    jclass listener_class = listener ? env->GetObjectClass(listener) : nullptr;
    jmethodID on_token = listener_class ? env->GetMethodID(listener_class, "onToken", "(Ljava/lang/String;)V") : nullptr;
    const int limit = std::clamp(static_cast<int>(max_tokens), 1, 256);
    for (int i = 0; i < limit; ++i) {
        const llama_token token = llama_sampler_sample(sampler, g_context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;

        char piece[512];
        int32_t piece_size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
        if (piece_size < 0) {
            std::vector<char> larger(static_cast<size_t>(-piece_size));
            piece_size = llama_token_to_piece(vocab, token, larger.data(), static_cast<int32_t>(larger.size()), 0, true);
            if (piece_size > 0) output.append(larger.data(), static_cast<size_t>(piece_size));
        } else if (piece_size > 0) {
            output.append(piece, static_cast<size_t>(piece_size));
        }

        if (on_token && !output.empty()) {
            jstring partial = to_java_utf8(env, output);
            if (partial) {
                env->CallVoidMethod(listener, on_token, partial);
                env->DeleteLocalRef(partial);
            }
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                LOGE("Token listener raised an exception");
            }
        }
        batch = llama_batch_get_one(const_cast<llama_token *>(&token), 1);
        const int decode_result = llama_decode(g_context, batch);
        if (decode_result != 0) {
            LOGE("llama_decode failed while generating: %d", decode_result);
            break;
        }
    }
    llama_sampler_free(sampler);
    if (listener_class) env->DeleteLocalRef(listener_class);
    return to_java_utf8(env, output);
}

extern "C" JNIEXPORT void JNICALL
Java_app_qnet_mobile_NativeLlama_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    unload_locked();
}
