#include <jni.h>
#include <string>
#include <vector>
#include <mutex>
#include <thread>
#include <algorithm>
#include <ctime>
#include <android/log.h>

#include "llama.h"
#include "common.h"

#define LOG_TAG "AstroDiceLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

struct LlamaSession {
    llama_model* model = nullptr;
    int n_batch = 256;
    int n_ctx = 2048;
    bool stop = false;
};

static LlamaSession g_session;
static std::mutex g_mutex;

extern "C" JNIEXPORT jboolean JNICALL
Java_com_astrodice_app_LlamaBridge_nativeLoadModel(JNIEnv* env, jclass /*clazz*/, jstring jpath) {
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    if (path == nullptr) return JNI_FALSE;

    std::lock_guard<std::mutex> lock(g_mutex);

    g_session.stop = false;
    if (g_session.model) {
        llama_model_free(g_session.model);
        g_session = LlamaSession();
    }

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    mparams.use_mmap = true;

    g_session.model = llama_model_load_from_file(path, mparams);
    env->ReleaseStringUTFChars(jpath, path);

    if (g_session.model == nullptr) {
        LOGE("Failed to load model");
        return JNI_FALSE;
    }

    LOGI("Model loaded OK");
    return JNI_TRUE;
}

static void throwRuntimeException(JNIEnv* env, const char* msg) {
    jclass exClass = env->FindClass("java/lang/RuntimeException");
    if (exClass != nullptr) {
        env->ThrowNew(exClass, msg);
        env->DeleteLocalRef(exClass);
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_astrodice_app_LlamaBridge_nativeGenerate(
        JNIEnv* env,
        jclass /*clazz*/,
        jstring jprompt,
        jint maxTokens,
        jfloat temperature,
        jobjectArray jstopSequences,
        jobject callback) {
    const char* prompt_cstr = env->GetStringUTFChars(jprompt, nullptr);
    if (prompt_cstr == nullptr) {
        throwRuntimeException(env, "Empty prompt");
        return nullptr;
    }
    std::string prompt(prompt_cstr);
    env->ReleaseStringUTFChars(jprompt, prompt_cstr);

    std::vector<std::string> stop_seqs;
    if (jstopSequences != nullptr) {
        jsize stop_count = env->GetArrayLength(jstopSequences);
        for (jsize i = 0; i < stop_count; ++i) {
            jstring jstop = (jstring) env->GetObjectArrayElement(jstopSequences, i);
            if (jstop == nullptr) continue;
            const char* stop_cstr = env->GetStringUTFChars(jstop, nullptr);
            if (stop_cstr != nullptr) {
                stop_seqs.emplace_back(stop_cstr);
                env->ReleaseStringUTFChars(jstop, stop_cstr);
            }
            env->DeleteLocalRef(jstop);
        }
    }

    std::lock_guard<std::mutex> lock(g_mutex);

    g_session.stop = false;
    jstring out = nullptr;
    const char* error = nullptr;
    llama_context* ctx = nullptr;
    llama_sampler* sampler = nullptr;
    jclass callbackClass = nullptr;
    jmethodID progressMethod = nullptr;

    if (g_session.model == nullptr) {
        error = "Model not loaded";
        goto finish;
    }

    {
        const llama_vocab* vocab = llama_model_get_vocab(g_session.model);

        // Tokenize prompt first so we can size the context by tokens, not bytes
        std::vector<llama_token> tokens;
        tokens.resize(prompt.size() + 16);
        int n_tokens = llama_tokenize(vocab, prompt.c_str(), (int)prompt.size(), tokens.data(), (int)tokens.size(), true, false);
        if (n_tokens < 0) {
            tokens.resize(-n_tokens);
            n_tokens = llama_tokenize(vocab, prompt.c_str(), (int)prompt.size(), tokens.data(), (int)tokens.size(), true, false);
        }
        if (n_tokens < 0) {
            error = "Failed to tokenize prompt";
            goto finish;
        }
        tokens.resize(n_tokens);

        int n_threads = std::min((int)std::thread::hardware_concurrency(), 6);
        if (n_threads < 1) n_threads = 6;

        llama_context_params cparams = llama_context_default_params();
        int requestedCtx = std::max(g_session.n_ctx, n_tokens + maxTokens + 64);
        if (requestedCtx > 4096) requestedCtx = 4096;  // cap to avoid runaway allocation
        cparams.n_ctx = requestedCtx;
        cparams.n_batch = g_session.n_batch;
        cparams.n_ubatch = g_session.n_batch;
        cparams.n_threads = n_threads;
        cparams.n_threads_batch = n_threads;

        ctx = llama_init_from_model(g_session.model, cparams);
        if (ctx == nullptr) {
            LOGE("Failed to create context");
            error = "Failed to create llama context";
            goto finish;
        }

        // Build sampler: top-k -> top-p -> repeat penalty -> temperature -> dist
        sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
        llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(sampler, llama_sampler_init_penalties(64, 1.1f, 0.0f, 0.0f));
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(sampler, llama_sampler_init_dist((int)time(nullptr)));

        g_session.stop = false;
        std::string result;
        int n_cur = (int)tokens.size();

        // Progress callback
        if (callback != nullptr) {
            callbackClass = env->GetObjectClass(callback);
            if (callbackClass != nullptr) {
                progressMethod = env->GetMethodID(callbackClass, "onProgress", "(I)V");
            }
        }

        // Decode prompt in batches; report first 50% of progress here
        for (size_t i = 0; i < tokens.size(); ) {
            size_t batch_size = std::min(tokens.size() - i, (size_t)g_session.n_batch);
            llama_batch batch = llama_batch_init((int)batch_size, 0, 1);
            for (size_t j = 0; j < batch_size; ++j) {
                common_batch_add(batch, tokens[i + j], (int)(i + j), {0}, false);
            }
            batch.logits[batch.n_tokens - 1] = 1;
            int ret = llama_decode(ctx, batch);
            llama_batch_free(batch);
            if (ret != 0) {
                LOGE("Failed to decode prompt: ret=%d, n_tokens=%d, n_ctx=%d", ret, n_tokens, llama_n_ctx(ctx));
                error = "Failed to decode prompt";
                goto finish;
            }
            i += batch_size;
            if (progressMethod != nullptr && callback != nullptr) {
                int percent = (int)(i * 50LL / tokens.size());
                if (percent > 49) percent = 49;
                env->CallVoidMethod(callback, progressMethod, percent);
            }
        }

        // Generate tokens
        for (int i = 0; i < maxTokens && !g_session.stop; ++i) {
            llama_token new_token_id = llama_sampler_sample(sampler, ctx, -1);
            if (new_token_id < 0) {
                LOGE("Sampler returned invalid token: %d", new_token_id);
                error = "Sampler returned invalid token";
                goto finish;
            }

            if (llama_vocab_is_eog(vocab, new_token_id)) {
                break;
            }

            char piece[256];
            int n = llama_token_to_piece(vocab, new_token_id, piece, sizeof(piece), 0, true);
            if (n > 0) {
                result.append(piece, n);
            }

            // Check stop sequences (substring match to handle trailing whitespace / newlines)
            bool stopped = false;
            for (const auto& stop : stop_seqs) {
                if (stop.empty()) continue;
                size_t pos = result.find(stop);
                if (pos != std::string::npos) {
                    result.resize(pos);
                    stopped = true;
                    break;
                }
            }
            if (stopped) {
                break;
            }

            llama_batch batch = llama_batch_init(1, 0, 1);
            common_batch_add(batch, new_token_id, n_cur++, {0}, true);
            int ret = llama_decode(ctx, batch);
            llama_batch_free(batch);
            if (ret != 0) {
                LOGE("Failed to decode generation token: ret=%d, n_cur=%d, n_ctx=%d", ret, n_cur, llama_n_ctx(ctx));
                error = "Failed to decode generation token";
                goto finish;
            }

            if (progressMethod != nullptr && callback != nullptr) {
                int percent = 50 + (int)((i + 1) * 50LL / maxTokens);
                if (percent > 100) percent = 100;
                env->CallVoidMethod(callback, progressMethod, percent);
            }
        }

        out = env->NewStringUTF(result.c_str());
    }

finish:
    if (sampler != nullptr) llama_sampler_free(sampler);
    if (ctx != nullptr) llama_free(ctx);
    if (callbackClass != nullptr) env->DeleteLocalRef(callbackClass);
    if (error != nullptr) {
        throwRuntimeException(env, error);
        out = nullptr;
    }
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_astrodice_app_LlamaBridge_nativeApplyChatTemplate(
        JNIEnv* env,
        jclass /*clazz*/,
        jobjectArray jroles,
        jobjectArray jcontents,
        jboolean addAssistant) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_session.model == nullptr) {
        throwRuntimeException(env, "Model not loaded");
        return nullptr;
    }

    jsize n = env->GetArrayLength(jroles);
    if (n != env->GetArrayLength(jcontents) || n < 0) {
        throwRuntimeException(env, "Invalid message arrays");
        return nullptr;
    }

    std::vector<llama_chat_message> chat(n);
    std::vector<std::string> role_storage(n);
    std::vector<std::string> content_storage(n);
    for (jsize i = 0; i < n; i++) {
        jstring jrole = (jstring) env->GetObjectArrayElement(jroles, i);
        jstring jcontent = (jstring) env->GetObjectArrayElement(jcontents, i);
        const char* role = env->GetStringUTFChars(jrole, nullptr);
        const char* content = env->GetStringUTFChars(jcontent, nullptr);
        role_storage[i] = role ? role : "";
        content_storage[i] = content ? content : "";
        chat[i].role = role_storage[i].c_str();
        chat[i].content = content_storage[i].c_str();
        if (role) env->ReleaseStringUTFChars(jrole, role);
        if (content) env->ReleaseStringUTFChars(jcontent, content);
        env->DeleteLocalRef(jrole);
        env->DeleteLocalRef(jcontent);
    }

    // Use model's built-in template; nullptr falls back to chatml
    std::vector<char> buf(8192);
    int len = llama_chat_apply_template(nullptr, chat.data(), n, addAssistant, buf.data(), (int)buf.size());
    if (len < 0) {
        throwRuntimeException(env, "Failed to apply chat template");
        return nullptr;
    }
    if (len > (int)buf.size()) {
        buf.resize(len + 1);
        len = llama_chat_apply_template(nullptr, chat.data(), n, addAssistant, buf.data(), (int)buf.size());
        if (len < 0) {
            throwRuntimeException(env, "Failed to apply chat template");
            return nullptr;
        }
    }
    return env->NewStringUTF(std::string(buf.data(), len).c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_astrodice_app_LlamaBridge_nativeStop(JNIEnv* /*env*/, jclass /*clazz*/) {
    g_session.stop = true;
}

extern "C" JNIEXPORT void JNICALL
Java_com_astrodice_app_LlamaBridge_nativeUnload(JNIEnv* /*env*/, jclass /*clazz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_session.model) {
        llama_model_free(g_session.model);
        g_session.model = nullptr;
    }
}
