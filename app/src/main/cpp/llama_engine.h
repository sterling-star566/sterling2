#pragma once

#include <functional>
#include <mutex>
#include <string>
#include <vector>

struct llama_context;
struct llama_model;

namespace sterling {

struct Message {
    std::string role;
    std::string content;
};

class LlamaEngine {
public:
    bool load(const std::string& model_path, int context_size, int threads);
    std::string generate(
        const std::vector<Message>& messages,
        int max_tokens,
        const std::function<void(const std::string&)>& on_update
    );
    std::string error() const;
    void close();

private:
    mutable std::mutex mutex_;
    llama_model* model_ = nullptr;
    llama_context* context_ = nullptr;
    std::string error_;
};

}
