#include "llama_engine.h"

#include <jni.h>

#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#include <android/log.h>

namespace {

sterling::LlamaEngine engine;
std::mutex callback_mutex;

bool appendUtf8(std::string& output, uint32_t codepoint) {
    if (codepoint <= 0x7f) {
        output.push_back(static_cast<char>(codepoint));
    } else if (codepoint <= 0x7ff) {
        output.push_back(static_cast<char>(0xc0 | (codepoint >> 6)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    } else if (codepoint <= 0xffff && !(codepoint >= 0xd800 && codepoint <= 0xdfff)) {
        output.push_back(static_cast<char>(0xe0 | (codepoint >> 12)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3f)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    } else if (codepoint <= 0x10ffff) {
        output.push_back(static_cast<char>(0xf0 | (codepoint >> 18)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 12) & 0x3f)));
        output.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3f)));
        output.push_back(static_cast<char>(0x80 | (codepoint & 0x3f)));
    } else {
        return false;
    }
    return true;
}

std::string fromJavaString(JNIEnv* env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const jchar* chars = env->GetStringChars(value, nullptr);
    if (chars == nullptr) {
        return {};
    }
    const jsize length = env->GetStringLength(value);
    std::string result;
    result.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t codepoint = chars[i];
        if (codepoint >= 0xd800 && codepoint <= 0xdbff && i + 1 < length) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xdc00 && low <= 0xdfff) {
                codepoint = 0x10000 + ((codepoint - 0xd800) << 10) + (low - 0xdc00);
                ++i;
            }
        }
        if (!appendUtf8(result, codepoint)) {
            env->ReleaseStringChars(value, chars);
            return {};
        }
    }
    env->ReleaseStringChars(value, chars);
    return result;
}

jstring toJavaString(JNIEnv* env, const std::string& value) {
    std::vector<jchar> utf16;
    utf16.reserve(value.size());
    for (size_t i = 0; i < value.size();) {
        const uint8_t first = static_cast<uint8_t>(value[i]);
        uint32_t codepoint = 0;
        size_t count = 0;
        if (first <= 0x7f) {
            codepoint = first;
            count = 1;
        } else if ((first & 0xe0) == 0xc0 && i + 1 < value.size()) {
            codepoint = ((first & 0x1f) << 6) | (static_cast<uint8_t>(value[i + 1]) & 0x3f);
            count = 2;
        } else if ((first & 0xf0) == 0xe0 && i + 2 < value.size()) {
            codepoint = ((first & 0x0f) << 12)
                | ((static_cast<uint8_t>(value[i + 1]) & 0x3f) << 6)
                | (static_cast<uint8_t>(value[i + 2]) & 0x3f);
            count = 3;
        } else if ((first & 0xf8) == 0xf0 && i + 3 < value.size()) {
            codepoint = ((first & 0x07) << 18)
                | ((static_cast<uint8_t>(value[i + 1]) & 0x3f) << 12)
                | ((static_cast<uint8_t>(value[i + 2]) & 0x3f) << 6)
                | (static_cast<uint8_t>(value[i + 3]) & 0x3f);
            count = 4;
        } else {
            return nullptr;
        }
        if (codepoint <= 0xffff) {
            utf16.push_back(static_cast<jchar>(codepoint));
        } else if (codepoint <= 0x10ffff) {
            codepoint -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xd800 + (codepoint >> 10)));
            utf16.push_back(static_cast<jchar>(0xdc00 + (codepoint & 0x3ff)));
        } else {
            return nullptr;
        }
        i += count;
    }
    const jchar empty = 0;
    return env->NewString(
        utf16.empty() ? &empty : utf16.data(), static_cast<jsize>(utf16.size())
    );
}

bool arrayToStrings(JNIEnv* env, jobjectArray array, std::vector<std::string>& strings) {
    if (array == nullptr) {
        return false;
    }
    const jsize count = env->GetArrayLength(array);
    strings.reserve(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        auto value = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        if (value == nullptr) {
            return false;
        }
        strings.push_back(fromJavaString(env, value));
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) {
            return false;
        }
    }
    return true;
}

}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_sterling_app_LlamaNative_nativeLoad(
    JNIEnv* env, jobject, jstring model_path, jint context_size, jint threads
) {
    const std::string path = fromJavaString(env, model_path);
    const bool loaded = engine.load(path, context_size, threads);
    return loaded ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_sterling_app_LlamaNative_nativeGenerate(
    JNIEnv* env,
    jobject,
    jobjectArray roles,
    jobjectArray contents,
    jint max_tokens,
    jobject listener
) {
    std::vector<std::string> role_values;
    std::vector<std::string> content_values;
    if (!arrayToStrings(env, roles, role_values) || !arrayToStrings(env, contents, content_values)
        || role_values.size() != content_values.size()) {
        __android_log_write(ANDROID_LOG_ERROR, "SterlingLlama", "JNI received invalid conversation arrays");
        return nullptr;
    }

    jclass listener_class = env->GetObjectClass(listener);
    if (listener_class == nullptr) {
        return nullptr;
    }
    jmethodID on_update = env->GetMethodID(listener_class, "onUpdate", "(Ljava/lang/String;)V");
    if (on_update == nullptr) {
        env->DeleteLocalRef(listener_class);
        return nullptr;
    }

    std::vector<sterling::Message> messages;
    messages.reserve(role_values.size());
    for (size_t i = 0; i < role_values.size(); ++i) {
        messages.push_back({role_values[i], content_values[i]});
    }

    std::string result = engine.generate(messages, max_tokens, [&](const std::string& partial) {
        std::lock_guard<std::mutex> lock(callback_mutex);
        jstring text = toJavaString(env, partial);
        if (text != nullptr) {
            env->CallVoidMethod(listener, on_update, text);
            env->DeleteLocalRef(text);
        }
    });
    env->DeleteLocalRef(listener_class);
    if (env->ExceptionCheck()) {
        return nullptr;
    }
    return result.empty() ? nullptr : toJavaString(env, result);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_sterling_app_LlamaNative_nativeLastError(JNIEnv* env, jobject) {
    return toJavaString(env, engine.error());
}

extern "C" JNIEXPORT void JNICALL
Java_com_sterling_app_LlamaNative_nativeClose(JNIEnv*, jobject) {
    engine.close();
}
