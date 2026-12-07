package app.qnet.mobile

import android.content.Context
import com.geniex.sdk.GenieXSdk
import com.geniex.sdk.LlmWrapper
import com.geniex.sdk.ModelManagerWrapper
import com.geniex.sdk.bean.ChatMessage
import com.geniex.sdk.bean.GenerationConfig
import com.geniex.sdk.bean.HubSource
import com.geniex.sdk.bean.LlmCreateInput
import com.geniex.sdk.bean.LlmStreamResult
import com.geniex.sdk.bean.ModelConfig
import com.geniex.sdk.bean.ModelPullInput
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Qualcomm GenieX bridge. GGUF models are routed through Qualcomm's
 * llama.cpp Hexagon backend with compute_unit="npu".
 */
object GenieXRuntime {
    const val DEFAULT_MODEL = "unsloth/Qwen3-0.6B-GGUF"
    @Volatile private var llm: LlmWrapper? = null
    @Volatile var lastProfile: String = "Not run yet"
        private set

    private suspend fun initialize(context: Context) {
        suspendCancellableCoroutine<Unit> { continuation ->
            GenieXSdk.getInstance().init(context, object : GenieXSdk.InitCallback {
                override fun onSuccess() {
                    if (continuation.isActive) continuation.resume(Unit)
                }
                override fun onFailure(reason: String) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException(reason))
                }
            })
        }
        ModelManagerWrapper.init(File(context.filesDir, "geniex").absolutePath).getOrThrow()
    }

    suspend fun downloadNpuModel(context: Context, onProgress: (String) -> Unit): String {
        initialize(context)
        val alreadyThere = ModelManagerWrapper.getPaths(DEFAULT_MODEL)
        if (alreadyThere == null) {
            var completed = false
            ModelManagerWrapper.pullFlow(
                ModelPullInput(
                    model_name = DEFAULT_MODEL,
                    precision = "Q4_0",
                    hub = HubSource.HUGGINGFACE
                )
            ).collect { event ->
                when (event) {
                    is ModelManagerWrapper.PullEvent.Progress -> {
                        val downloaded = event.files.sumOf { it.downloaded_bytes.coerceAtLeast(0L) }
                        val total = event.files.sumOf { it.total_bytes.coerceAtLeast(0L) }
                        val percent = if (total > 0) (downloaded * 100 / total).toInt() else 0
                        onProgress(if (total > 0) "Downloading NPU model · $percent%" else "Downloading NPU model…")
                    }
                    ModelManagerWrapper.PullEvent.Completed -> {
                        completed = true
                        onProgress("Download complete. Preparing Hexagon NPU…")
                    }
                    is ModelManagerWrapper.PullEvent.Error -> throw IllegalStateException(event.message)
                }
            }
            if (!completed) throw IllegalStateException("Model download did not complete.")
        }
        loadNpuModel(context, DEFAULT_MODEL)
        return "Loaded $DEFAULT_MODEL · Hexagon NPU"
    }

    suspend fun loadNpuModel(context: Context, modelName: String) {
        initialize(context)
        val paths = ModelManagerWrapper.getPaths(modelName)
            ?: throw IllegalStateException("Model is not downloaded: $modelName")
        llm?.close()
        val input = LlmCreateInput(
            model_path = paths.model_path,
            config = ModelConfig(
                nCtx = 1024,
                nThreads = 4,
                nThreadsBatch = 4,
                nBatch = 256,
                nUBatch = 128,
                nGpuLayers = -1
            ),
            // ModelPaths.runtime_id is authoritative in GenieX. The GGUF
            // model manager resolves this to llama_cpp; null compute_unit
            // uses the SDK's default Snapdragon NPU path.
            runtime_id = paths.runtime_id,
            compute_unit = paths.compute_unit
        )
        llm = runCatching { LlmWrapper.builder().llmCreateInput(input).build().getOrThrow() }
            .recoverCatching { first ->
                // Some GenieX model-manager releases leave runtime_id unset or stale.
                // Retry automatic plugin selection, preserving the model path and NPU default.
                LlmWrapper.builder().llmCreateInput(
                    input.copy(runtime_id = null, compute_unit = null)
                ).build().getOrThrow()
            }.getOrThrow()
    }

    suspend fun generate(messages: List<Pair<String, String>>, onToken: (String) -> Unit): String {
        val model = llm ?: throw IllegalStateException("No GenieX NPU model is loaded.")
        val chat = messages.map { ChatMessage(role = it.first, content = it.second) }.toTypedArray()
        val template = model.applyChatTemplate(chat, null, false).getOrThrow()
        val output = StringBuilder()
        model.generateStreamFlow(
            prompt = template.formattedText,
            config = GenerationConfig(maxTokens = 128)
        ).collect { result ->
            when (result) {
                is LlmStreamResult.Token -> {
                    output.append(result.text)
                    onToken(output.toString())
                }
                is LlmStreamResult.Completed -> {
                    val p = result.profile
                    lastProfile = "NPU · TTFT %.0f ms · %.1f tok/s · %d tokens".format(
                        p.ttftMs, p.decodingSpeed, p.generatedTokens
                    )
                }
                is LlmStreamResult.Error -> throw result.throwable
            }
        }
        return output.toString()
    }

    fun close() {
        llm?.close()
        llm = null
    }
}
