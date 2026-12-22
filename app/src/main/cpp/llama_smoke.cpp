#include "llama_engine.h"

#include <algorithm>
#include <cctype>
#include <iostream>
#include <string>
#include <thread>
#include <vector>

namespace {

std::string lower(std::string value) {
    std::transform(value.begin(), value.end(), value.begin(), [](unsigned char ch) {
        return static_cast<char>(std::tolower(ch));
    });
    return value;
}

}

int main(int argc, char** argv) {
    if (argc != 2) {
        std::cerr << "usage: sterling_llama_smoke MODEL.gguf\n";
        return 2;
    }

    sterling::LlamaEngine engine;
    const unsigned int available_threads = std::thread::hardware_concurrency();
    const int threads = static_cast<int>(std::max(1u, std::min(4u, available_threads)));
    if (!engine.load(argv[1], 2048, threads)) {
        std::cerr << "model load failed: " << engine.error() << '\n';
        return 1;
    }

    std::vector<sterling::Message> conversation{
        {"system", "You are Sterling, a concise helpful assistant. Follow the user's requests."},
        {"user", "My name is Nora. Please remember my name."}
    };
    const std::string first = engine.generate(conversation, 64, {});
    if (first.empty()) {
        std::cerr << "first response failed: " << engine.error() << '\n';
        return 1;
    }
    std::cout << "Turn 1: " << first << '\n';

    conversation.push_back({"assistant", first});
    conversation.push_back({"user", "What name did I tell you? Reply with only the name."});
    const std::string second = engine.generate(conversation, 24, {});
    if (second.empty()) {
        std::cerr << "second response failed: " << engine.error() << '\n';
        return 1;
    }
    std::cout << "Turn 2: " << second << '\n';
    if (lower(second).find("nora") == std::string::npos) {
        std::cerr << "multi-turn memory check failed: expected the model to recall Nora\n";
        return 1;
    }
    std::cout << "Genuine two-turn inference passed.\n";
    return 0;
}
