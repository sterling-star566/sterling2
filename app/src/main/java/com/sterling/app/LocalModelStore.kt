package com.sterling.app

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class ModelInstallProgress(
    val active: Boolean = false,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = LocalModelStore.MODEL_SIZE_BYTES
) {
    val fraction: Float
        get() = if (totalBytes <= 0) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

class LocalModelStore(context: android.content.Context) {
    private val directory = File(context.noBackupFilesDir, "local-model").apply { mkdirs() }
    private val modelFile = File(directory, MODEL_FILE)
    private val temporaryFile = File(directory, "$MODEL_FILE.partial")
    val progress = MutableStateFlow(ModelInstallProgress())

    suspend fun verifiedModel(): File? = withContext(Dispatchers.IO) {
        if (!modelFile.isFile || modelFile.length() != MODEL_SIZE_BYTES || !hasExpectedHash(modelFile)) {
            if (modelFile.exists()) modelFile.delete()
            return@withContext null
        }
        modelFile
    }

    suspend fun download(): File = withContext(Dispatchers.IO) {
        val connection = (URL(MODEL_DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Sterling-Android/2.0")
        }
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) {
                error("Model download failed with HTTP ${connection.responseCode}")
            }
            val contentLength = connection.contentLengthLong
            if (contentLength >= 0 && contentLength != MODEL_SIZE_BYTES) {
                error("Model server reported an unexpected file size: $contentLength bytes")
            }
            copyAndVerify(connection.inputStream, expectedBytes = MODEL_SIZE_BYTES)
        } finally {
            connection.disconnect()
        }
    }

    suspend fun import(uri: Uri, resolver: ContentResolver): File = withContext(Dispatchers.IO) {
        val stream = resolver.openInputStream(uri) ?: error("Unable to open the selected model file")
        stream.use { copyAndVerify(it, expectedBytes = MODEL_SIZE_BYTES) }
    }

    private suspend fun copyAndVerify(input: java.io.InputStream, expectedBytes: Long): File {
        progress.value = ModelInstallProgress(active = true, totalBytes = expectedBytes)
        temporaryFile.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        try {
            BufferedInputStream(input).use { source ->
                BufferedOutputStream(FileOutputStream(temporaryFile)).use { destination ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        if (copied > expectedBytes) error("Selected model is larger than expected")
                        digest.update(buffer, 0, count)
                        destination.write(buffer, 0, count)
                        progress.value = ModelInstallProgress(
                            active = true,
                            downloadedBytes = copied,
                            totalBytes = expectedBytes
                        )
                    }
                }
            }
            if (copied != expectedBytes) {
                error("Model size mismatch: received $copied bytes, expected $expectedBytes")
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (!actualHash.equals(MODEL_SHA256, ignoreCase = true)) {
                error("Model SHA-256 mismatch; the file was not installed")
            }
            try {
                Files.move(
                    temporaryFile.toPath(),
                    modelFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (e: Exception) {
                error("Verified model could not be moved into app storage: ${e.message}")
            }
            progress.value = ModelInstallProgress(
                active = false,
                downloadedBytes = expectedBytes,
                totalBytes = expectedBytes
            )
            return modelFile
        } catch (e: Exception) {
            temporaryFile.delete()
            progress.value = ModelInstallProgress()
            throw e
        }
    }

    private fun hasExpectedHash(file: File): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actualHash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return actualHash.equals(MODEL_SHA256, ignoreCase = true)
    }

    companion object {
        const val MODEL_FILE = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        const val MODEL_SIZE_BYTES = 491_400_032L
        const val MODEL_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
        const val MODEL_DOWNLOAD_URL =
            "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf?download=true"
    }
}
