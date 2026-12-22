package com.sterling.app

import android.content.Context
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.io.FileInputStream

class LocalAssistant(private val context: Context) {
    @Volatile var ready: Boolean = false
        private set
    @Volatile var status: String = "Starting local model…"
        private set

    fun initialize() {
        try {
            val model = context.assets.open("needle3.cact").use { it.readBytes() }
            val direct = ByteBuffer.allocateDirect(model.size)
            direct.put(model).flip()
            val load = NeedleEngine.nLoad(direct, model.size.toLong())
            if (load != 0) error("Model load returned $load: ${NeedleEngine.nError()}")
            val init = NeedleEngine.nInit(
                "You are Sterling, a thoughtful, capable offline AI assistant. Have a natural, friendly conversation. Answer the user's actual question directly. Ask a brief follow-up when useful. Be honest about uncertainty and about what you can do offline. Do not pretend to execute phone actions. Only discuss an action when the user clearly asks for one. Keep answers clear and useful.",
                "[]"
            )
            if (init != 0) error("Engine initialisation returned $init: ${NeedleEngine.nError()}")
            ready = true
            status = "Offline model ready"
        } catch (t: Throwable) {
            ready = false
            status = "Local model unavailable: ${t.message ?: t.javaClass.simpleName}"
        }
    }

    @Synchronized fun reply(history: List<Pair<Boolean, String>>): String {
        check(ready) { status }
        val prompt = buildString {
            append("Conversation:\n")
            history.takeLast(12).forEach { (user, text) ->
                append(if (user) "User: " else "Sterling: ")
                append(text.trim())
                append('\n')
            }
            append("Sterling: ")
        }
        val result = NeedleEngine.nComplete(prompt, 220).trim()
        if (result.isBlank()) error("The local model returned an empty response. ${NeedleEngine.nError()}")
        return result.substringBefore("\nUser:").trim()
    }
}
