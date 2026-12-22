package com.sterling.app

import java.io.File

class LocalAssistant {
    @Volatile
    var ready: Boolean = false
        private set

    @Volatile
    var status: String = "Waiting for the offline model"
        private set

    fun initialize(modelFile: File): Boolean {
        return try {
            if (!modelFile.isFile || modelFile.length() != LocalModelStore.MODEL_SIZE_BYTES) {
                error("Verified model file is missing or has an invalid size")
            }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            if (!LlamaNative.nativeLoad(modelFile.absolutePath, 2048, threads)) {
                error(LlamaNative.nativeLastError().ifBlank { "llama.cpp model loading failed" })
            }
            ready = true
            status = "Qwen 2.5 · llama.cpp · on-device"
            true
        } catch (failure: Throwable) {
            ready = false
            status = "Local model unavailable: ${failure.message ?: failure.javaClass.simpleName}"
            false
        }
    }

    @Synchronized
    fun reply(
        history: List<Pair<Boolean, String>>,
        onUpdate: (String) -> Unit
    ): String {
        check(ready) { status }
        val messages = mutableListOf(
            "system" to "You are Sterling, a thoughtful, capable offline AI assistant. " +
                "Have a natural, friendly conversation and answer the user's actual question directly. " +
                "Be honest about uncertainty. Do not claim to perform phone actions."
        )
        history.takeLast(12).forEach { (fromUser, text) ->
            messages += (if (fromUser) "user" else "assistant") to text.trim()
        }
        val streamUpdate = onUpdate
        val response = LlamaNative.nativeGenerate(
            messages.map { it.first }.toTypedArray(),
            messages.map { it.second }.toTypedArray(),
            220,
            object : LlamaStreamListener {
                override fun onUpdate(fullText: String) = streamUpdate(fullText)
            }
        )?.trim().orEmpty()
        if (response.isBlank()) {
            val diagnostic = LlamaNative.nativeLastError().ifBlank { "unknown native inference error" }
            error("Local inference failed: $diagnostic")
        }
        return response
    }
}
