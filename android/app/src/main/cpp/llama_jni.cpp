#include <jni.h>
#include <android/log.h>
#include <llama.h>

#include <algorithm>
#include <cstdint>
#include <mutex>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

#define LOG_TAG "PhoenixRP"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_model_mutex;
llama_model * g_model = nullptr;
std::string g_model_path;
bool g_backend_initialized = false;

void throw_java(JNIEnv * env, const std::string & message) {
    jclass exception_class = env->FindClass("java/lang/IllegalStateException");
    if (exception_class != nullptr) env->ThrowNew(exception_class, message.c_str());
}

std::string from_java(JNIEnv * env, jstring value) {
    if (value == nullptr) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

std::string format_prompt(
    const llama_model * model,
    const std::string & system_prompt,
    const std::vector<std::string> & roles,
    const std::vector<std::string> & contents
) {
    std::vector<llama_chat_message> messages;
    messages.reserve(roles.size() + 1);
    messages.push_back({"system", system_prompt.c_str()});
    for (size_t i = 0; i < roles.size(); ++i) {
        messages.push_back({roles[i].c_str(), contents[i].c_str()});
    }

    const char * chat_template = llama_model_chat_template(model);
    size_t total_chars = system_prompt.size();
    for (const auto & content : contents) total_chars += content.size();
    const int32_t capacity = static_cast<int32_t>(
        std::min<size_t>(2 * (total_chars + messages.size() * 32), 1000000)
    );
    std::vector<char> formatted(std::max<int32_t>(capacity, 4096));
    const int32_t length = llama_chat_apply_template(
        chat_template, messages.data(), messages.size(), true,
        formatted.data(), static_cast<int32_t>(formatted.size())
    );
    if (length < 0) {
        throw std::runtime_error("Эта GGUF-модель использует неподдерживаемый шаблон диалога.");
    }
    if (length >= static_cast<int32_t>(formatted.size())) {
        formatted.resize(static_cast<size_t>(length) + 1);
        const int32_t second_length = llama_chat_apply_template(
            chat_template, messages.data(), messages.size(), true,
            formatted.data(), static_cast<int32_t>(formatted.size())
        );
        if (second_length < 0 || second_length >= static_cast<int32_t>(formatted.size())) {
            throw std::runtime_error("Не удалось подготовить контекст диалога.");
        }
    }
    return std::string(formatted.data());
}

std::vector<llama_token> tokenize(const llama_vocab * vocab, const std::string & prompt) {
    std::vector<llama_token> tokens(prompt.size() + 128);
    int32_t count = llama_tokenize(
        vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
        tokens.data(), static_cast<int32_t>(tokens.size()), true, true
    );
    if (count < 0) {
        tokens.resize(static_cast<size_t>(-count));
        count = llama_tokenize(
            vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
            tokens.data(), static_cast<int32_t>(tokens.size()), true, true
        );
    }
    if (count <= 0 || count > static_cast<int32_t>(tokens.size())) {
        throw std::runtime_error("Не удалось токенизировать контекст.");
    }
    tokens.resize(static_cast<size_t>(count));
    return tokens;
}
} // namespace

extern "C"
JNIEXPORT void JNICALL
Java_dev_cr1stalik_phoenixrp_domain_LlamaCppEngine_nativeRelease(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_model_mutex);
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
        g_model_path.clear();
    }
}

extern "C"
JNIEXPORT jstring JNICALL
Java_dev_cr1stalik_phoenixrp_domain_LlamaCppEngine_nativeGenerate(
    JNIEnv * env,
    jobject,
    jstring model_path_value,
    jstring system_prompt_value,
    jobjectArray roles_value,
    jobjectArray contents_value,
    jint max_tokens
) {
    try {
        const std::string model_path = from_java(env, model_path_value);
        const std::string system_prompt = from_java(env, system_prompt_value);
        if (model_path.empty()) throw std::runtime_error("Путь к GGUF-модели пуст.");
        if (system_prompt.empty()) throw std::runtime_error("Системный контекст персонажа пуст.");

        const jsize role_count = roles_value == nullptr ? 0 : env->GetArrayLength(roles_value);
        const jsize content_count = contents_value == nullptr ? 0 : env->GetArrayLength(contents_value);
        if (role_count != content_count) throw std::runtime_error("История диалога повреждена.");

        std::vector<std::string> roles;
        std::vector<std::string> contents;
        roles.reserve(role_count);
        contents.reserve(content_count);
        for (jsize i = 0; i < role_count; ++i) {
            auto role = static_cast<jstring>(env->GetObjectArrayElement(roles_value, i));
            auto content = static_cast<jstring>(env->GetObjectArrayElement(contents_value, i));
            roles.push_back(from_java(env, role));
            contents.push_back(from_java(env, content));
            env->DeleteLocalRef(role);
            env->DeleteLocalRef(content);
            if (roles.back() != "user" && roles.back() != "assistant") {
                throw std::runtime_error("В истории обнаружена неизвестная роль сообщения.");
            }
        }

        std::lock_guard<std::mutex> lock(g_model_mutex);
        if (!g_backend_initialized) {
            ggml_backend_load_all();
            llama_backend_init();
            g_backend_initialized = true;
        }

        if (g_model == nullptr || g_model_path != model_path) {
            if (g_model != nullptr) {
                llama_model_free(g_model);
                g_model = nullptr;
                g_model_path.clear();
            }
            llama_model_params model_params = llama_model_default_params();
            model_params.n_gpu_layers = 0;
            g_model = llama_model_load_from_file(model_path.c_str(), model_params);
            if (g_model == nullptr) {
                throw std::runtime_error("llama.cpp не смог открыть модель. Проверь файл и совместимость GGUF.");
            }
            g_model_path = model_path;
        }

        const llama_vocab * vocab = llama_model_get_vocab(g_model);
        if (vocab == nullptr) throw std::runtime_error("В модели отсутствует словарь токенизатора.");

        const int limit = std::max(1, std::min(512, static_cast<int>(max_tokens)));
        constexpr size_t context_limit = 1536;
        constexpr size_t reserved_tokens = 8;
        std::string prompt;
        std::vector<llama_token> tokens;
        while (true) {
            prompt = format_prompt(g_model, system_prompt, roles, contents);
            tokens = tokenize(vocab, prompt);
            if (tokens.size() + static_cast<size_t>(limit) + reserved_tokens <= context_limit) break;
            if (roles.empty()) {
                throw std::runtime_error("Профиль персонажа и заметки памяти превышают контекст модели. Сократи описание или заметки.");
            }
            roles.erase(roles.begin());
            contents.erase(contents.begin());
        }

        llama_context_params context_params = llama_context_default_params();
        context_params.n_ctx = static_cast<uint32_t>(context_limit);
        context_params.n_batch = static_cast<uint32_t>(std::max<size_t>(128, tokens.size()));
        const unsigned int cores = std::thread::hardware_concurrency();
        const int threads = static_cast<int>(std::max(2u, std::min(4u, cores == 0 ? 2u : cores)));
        context_params.n_threads = threads;
        context_params.n_threads_batch = threads;

        llama_context * context = llama_init_from_model(g_model, context_params);
        if (context == nullptr) {
            throw std::runtime_error("Не удалось создать контекст. Возможно, устройству не хватает памяти.");
        }

        llama_sampler * sampler = nullptr;
        std::string output;
        try {
            llama_batch batch = llama_batch_get_one(
                const_cast<llama_token *>(tokens.data()),
                static_cast<int32_t>(tokens.size())
            );
            if (llama_decode(context, batch) != 0) {
                throw std::runtime_error("Модель не смогла обработать контекст диалога.");
            }

            sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
            if (sampler == nullptr) {
                throw std::runtime_error("Не удалось инициализировать алгоритм генерации.");
            }
            llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
            llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.90f, 1));
            llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.75f));
            llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

            for (int i = 0; i < limit; ++i) {
                const llama_token token = llama_sampler_sample(sampler, context, -1);
                if (llama_vocab_is_eog(vocab, token)) break;
                llama_sampler_accept(sampler, token);

                char piece[512];
                const int32_t piece_length = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
                if (piece_length < 0) {
                    throw std::runtime_error("Не удалось преобразовать токен модели в текст.");
                }
                if (piece_length > 0) output.append(piece, static_cast<size_t>(piece_length));

                llama_batch next = llama_batch_get_one(const_cast<llama_token *>(&token), 1);
                if (llama_decode(context, next) != 0) {
                    throw std::runtime_error("Ошибка вычисления следующего токена.");
                }
            }
        } catch (...) {
            if (sampler != nullptr) llama_sampler_free(sampler);
            llama_free(context);
            throw;
        }

        if (sampler != nullptr) llama_sampler_free(sampler);
        llama_free(context);
        if (output.empty()) throw std::runtime_error("Модель вернула пустой ответ.");
        return env->NewStringUTF(output.c_str());
    } catch (const std::exception & error) {
        LOGE("Generation failed: %s", error.what());
        throw_java(env, error.what());
        return nullptr;
    } catch (...) {
        throw_java(env, "Неизвестная ошибка локального движка llama.cpp.");
        return nullptr;
    }
}
