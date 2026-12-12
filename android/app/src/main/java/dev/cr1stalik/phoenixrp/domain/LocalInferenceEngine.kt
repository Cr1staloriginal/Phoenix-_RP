package dev.cr1stalik.phoenixrp.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface LocalInferenceEngine {
    val isAvailable: Boolean
    fun unload()
    suspend fun generate(modelPath: String, request: RpInferenceRequest, maxTokens: Int = 256): Result<String>
}

class LlamaCppEngine : LocalInferenceEngine {
    override val isAvailable: Boolean get() = nativeLibraryLoaded.value

    override fun unload() {
        if (nativeLibraryLoaded.isInitialized() && nativeLibraryLoaded.value) {
            runCatching { nativeRelease() }
        }
    }

    override suspend fun generate(
        modelPath: String,
        request: RpInferenceRequest,
        maxTokens: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            check(nativeLibraryLoaded.value) { "Нативный движок llama.cpp недоступен на этом устройстве." }
            val roles = request.conversation.map { (fromUser, _) ->
                if (fromUser) "user" else "assistant"
            }.toTypedArray()
            val contents = request.conversation.map { it.second }.toTypedArray()
            val answer = nativeGenerate(
                modelPath, request.systemPrompt, roles, contents, maxTokens.coerceIn(1, 512)
            ).trim()
            check(answer.isNotBlank()) { "Модель вернула пустой ответ." }
            Result.success(answer)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private external fun nativeRelease()
    private external fun nativeGenerate(
        modelPath: String,
        systemPrompt: String,
        roles: Array<String>,
        contents: Array<String>,
        maxTokens: Int
    ): String

    companion object {
        // llama.cpp is a large native library. Load it on first actual use,
        // not while the first screen and Room database are starting.
        private val nativeLibraryLoaded = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            runCatching {
                System.loadLibrary("phoenix_llama")
                true
            }.getOrDefault(false)
        }
    }
}
