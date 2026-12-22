package com.sterling.app

interface LlamaStreamListener {
    fun onUpdate(fullText: String)
}

object LlamaNative {
    init {
        System.loadLibrary("sterling_llama")
    }

    external fun nativeLoad(modelPath: String, contextSize: Int, threads: Int): Boolean
    external fun nativeGenerate(
        roles: Array<String>,
        contents: Array<String>,
        maxTokens: Int,
        listener: LlamaStreamListener
    ): String?
    external fun nativeLastError(): String
    external fun nativeClose()
}
