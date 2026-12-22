#include "llama_engine.h"

#include "llama.h"

#include <algorithm>
#include <cstddef>
#include <cstdio>
#include <limits>
#include <memory>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace {

void logInfo(const char* text) {
#ifdef __ANDROID__
    __android_log_print(ANDROID_LOG_INFO, "SterlingLlama", "%s", text);
#else
    std::fprintf(stderr, "SterlingLlama: %s\n", text);
#endif
}

void logError(const char* text) {
#ifdef __ANDROID__
    __android_log_print(ANDROID_LOG_ERROR, "SterlingLlama", "%s", text);
#else
    std::fprintf(stderr, "SterlingLlama ERROR: %s\n", text);
#endif
}

void logMessage(ggml_log_level level, const char* text, void*) {
    if (text == nullptr) {
        return;
    }
#ifdef __ANDROID__
    int priority = ANDROID_LOG_INFO;
    if (level == GGML_LOG_LEVEL_ERROR) {
        priority = ANDROID_LOG_ERROR;
    } else if (level == GGML_LOG_LEVEL_WARN) {
        priority = ANDROID_LOG_WARN;
    }
    __android_log_write(priority, "SterlingLlama", text);
#else
    std::fputs(text, stderr);
#endif
}

bool tokenize(
    const llama_vocab* vocab,
    const std::string& prompt,
    std::vector<llama_token>& tokens,
    std::string& error
) {
    const int32_t required = llama_tokenize(
        vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
        nullptr, 0, true, true
    );
    if (required >= 0 || required == std::numeric_limits<int32_t>::min()) {
        error = "llama.cpp could not size the tokenized prompt";
        return false;
    }

    tokens.resize(static_cast<size_t>(-required));
    const int32_t count = llama_tokenize(
        vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
        tokens.data(), static_cast<int32_t>(tokens.size()), true, true
    );
    if (count < 0) {
        error = "llama.cpp could not tokenize the prompt";
        return false;
    }
    tokens.resize(static_cast<size_t>(count));
    return true;
}

bool makePrompt(
    const llama_model* model,
    const std::vector<sterling::Message>& messages,
    std::string& prompt,
    std::string& error
) {
    std::vector<llama_chat_message> chat;
    chat.reserve(messages.size());
    for (const auto& message : messages) {
        chat.push_back({message.role.c_str(), message.content.c_str()});
    }

    const char* chat_template = llama_model_chat_template(model, nullptr);
    if (chat_template == nullptr) {
        error = "GGUF model does not provide a chat template";
        return false;
    }

    const int32_t required = llama_chat_apply_template(
        chat_template, chat.data(), static_cast<int32_t>(chat.size()), true, nullptr, 0
    );
    if (required <= 0) {
        error = "llama.cpp could not apply the model chat template";
        return false;
    }

    std::vector<char> buffer(static_cast<size_t>(required) + 1);
    const int32_t written = llama_chat_apply_template(
        chat_template, chat.data(), static_cast<int32_t>(chat.size()), true,
        buffer.data(), static_cast<int32_t>(buffer.size())
    );
    if (written < 0 || written > required) {
        error = "llama.cpp returned an invalid chat-template length";
        return false;
    }
    prompt.assign(buffer.data(), static_cast<size_t>(written));
    return true;
}

}

namespace sterling {

bool LlamaEngine::load(const std::string& model_path, int context_size, int threads) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (context_ != nullptr) {
        llama_free(context_);
        context_ = nullptr;
    }
    if (model_ != nullptr) {
        llama_model_free(model_);
        model_ = nullptr;
    }
    error_.clear();
    if (model_path.empty()) {
        error_ = "Model path is empty";
        return false;
    }

    llama_log_set(logMessage, nullptr);
    llama_backend_init();
    logInfo(("Loading GGUF model from " + model_path).c_str());

    llama_model_params model_params = llama_model_default_params();
    model_ = llama_model_load_from_file(model_path.c_str(), model_params);
    if (model_ == nullptr) {
        error_ = "llama.cpp could not load the GGUF model; inspect SterlingLlama logs for GGUF/runtime diagnostics";
        logError(error_.c_str());
        return false;
    }

    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = static_cast<uint32_t>(context_size);
    context_params.n_batch = 256;
    context_params.n_ubatch = 128;
    context_params.n_threads = std::max(1, threads);
    context_params.n_threads_batch = std::max(1, threads);
    context_ = llama_init_from_model(model_, context_params);
    if (context_ == nullptr) {
        error_ = "llama.cpp could not create an inference context";
        logError(error_.c_str());
        llama_model_free(model_);
        model_ = nullptr;
        return false;
    }

    char load_summary[160];
    std::snprintf(
        load_summary, sizeof(load_summary),
        "Model loaded; context=%d, threads=%d, trained_context=%d",
        context_size, std::max(1, threads), llama_model_n_ctx_train(model_)
    );
    logInfo(load_summary);
    return true;
}

std::string LlamaEngine::generate(
    const std::vector<Message>& messages,
    int max_tokens,
    const std::function<void(const std::string&)>& on_update
) {
    std::lock_guard<std::mutex> lock(mutex_);
    error_.clear();
    if (model_ == nullptr || context_ == nullptr) {
        error_ = "The local GGUF model is not loaded";
        return {};
    }
    if (messages.empty()) {
        error_ = "Cannot generate a response without conversation messages";
        return {};
    }

    const llama_vocab* vocab = llama_model_get_vocab(model_);
    std::vector<Message> active_messages = messages;
    std::string prompt;
    std::vector<llama_token> prompt_tokens;
    const uint32_t context_length = llama_n_ctx(context_);
    const int generation_limit = std::max(1, max_tokens);
    for (;;) {
        if (!makePrompt(model_, active_messages, prompt, error_)
            || !tokenize(vocab, prompt, prompt_tokens, error_)) {
            logError(error_.c_str());
            return {};
        }
        if (prompt_tokens.size() + static_cast<size_t>(generation_limit) <= context_length) {
            break;
        }

        const size_t first_history_message =
            !active_messages.empty() && active_messages.front().role == "system" ? 1 : 0;
        if (active_messages.size() - first_history_message <= 2) {
            error_ = "The latest message exceeds the local model context window";
            logError(error_.c_str());
            return {};
        }
        size_t remove_count = 1;
        if (active_messages[first_history_message].role == "user"
            && active_messages[first_history_message + 1].role == "assistant"
            && first_history_message + 2 < active_messages.size()) {
            remove_count = 2;
        }
        active_messages.erase(
            active_messages.begin() + static_cast<std::ptrdiff_t>(first_history_message),
            active_messages.begin() + static_cast<std::ptrdiff_t>(first_history_message + remove_count)
        );
        logInfo("Conversation history trimmed to fit the context window");
    }

    llama_memory_clear(llama_get_memory(context_), true);
    std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)> batch(
        llama_batch_ext_init(context_), llama_batch_ext_free
    );
    if (batch == nullptr) {
        error_ = "llama.cpp could not allocate an inference batch";
        logError(error_.c_str());
        return {};
    }

    const auto process_tokens = [&](const llama_token* tokens, size_t count, size_t position, bool output_last) {
        llama_batch_ext_clear(batch.get());
        for (size_t i = 0; i < count; ++i) {
            const int32_t index = llama_batch_ext_add_token(batch.get(), 0, tokens[i]);
            if (index < 0) {
                error_ = "llama.cpp could not add a token to the inference batch";
                return false;
            }
            const llama_pos token_position = static_cast<llama_pos>(position + i);
            if (!llama_batch_ext_set_pos(batch.get(), index, &token_position)) {
                error_ = "llama.cpp could not set an inference token position";
                return false;
            }
            if (output_last && i + 1 == count
                && !llama_batch_ext_set_output_logits(batch.get(), index, true)) {
                error_ = "llama.cpp could not request output logits";
                return false;
            }
        }
        return llama_process(context_, LLAMA_PROCESS_TYPE_DECODE, batch.get()) == 0;
    };

    size_t position = 0;
    while (position < prompt_tokens.size()) {
        const size_t count = std::min<size_t>(256, prompt_tokens.size() - position);
        const bool final_prompt_batch = position + count == prompt_tokens.size();
        if (!process_tokens(
                prompt_tokens.data() + position, count, position, final_prompt_batch
            )) {
            if (error_.empty()) {
                error_ = "llama.cpp failed while evaluating the conversation prompt";
            }
            logError(error_.c_str());
            return {};
        }
        position += count;
    }

    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    llama_sampler* sampler = llama_sampler_chain_init(sampler_params);
    if (sampler == nullptr) {
        error_ = "llama.cpp could not create a token sampler";
        return {};
    }
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(42));

    std::string response;
    std::vector<char> piece_buffer(256);
    for (int generated = 0; generated < generation_limit; ++generated) {
        llama_token token = llama_sampler_sample(sampler, context_, -1);
        llama_sampler_accept(sampler, token);
        if (llama_vocab_is_eog(vocab, token)) {
            break;
        }

        int32_t piece_size = llama_token_to_piece(
            vocab, token, piece_buffer.data(), static_cast<int32_t>(piece_buffer.size()), 0, false
        );
        if (piece_size < 0) {
            piece_buffer.resize(static_cast<size_t>(-piece_size));
            piece_size = llama_token_to_piece(
                vocab, token, piece_buffer.data(), static_cast<int32_t>(piece_buffer.size()), 0, false
            );
        }
        if (piece_size < 0) {
            llama_sampler_free(sampler);
            error_ = "llama.cpp could not decode a generated token";
            return {};
        }
        response.append(piece_buffer.data(), static_cast<size_t>(piece_size));
        if (on_update) {
            on_update(response);
        }

        if (!process_tokens(&token, 1, prompt_tokens.size() + static_cast<size_t>(generated), true)) {
            llama_sampler_free(sampler);
            if (error_.empty()) {
                error_ = "llama.cpp failed while decoding a generated token";
            }
            logError(error_.c_str());
            return {};
        }
    }
    llama_sampler_free(sampler);

    if (response.empty()) {
        error_ = "The local model returned an empty response";
        logError(error_.c_str());
        return {};
    }
    return response;
}

std::string LlamaEngine::error() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return error_;
}

void LlamaEngine::close() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (context_ != nullptr) {
        llama_free(context_);
        context_ = nullptr;
    }
    if (model_ != nullptr) {
        llama_model_free(model_);
        model_ = nullptr;
    }
}

}
