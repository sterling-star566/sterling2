package com.sterling.app

import java.nio.ByteBuffer

/** JNI bridge retained from the uploaded Sterling build. */
object NeedleEngine {
    init { System.loadLibrary("sterling_needle") }
    external fun nLoad(model: ByteBuffer, byteCount: Long): Int
    external fun nInit(systemPrompt: String, toolsJson: String): Int
    external fun nComplete(prompt: String, maxTokens: Int): String
    external fun nError(): String
    external fun nReset()
}
