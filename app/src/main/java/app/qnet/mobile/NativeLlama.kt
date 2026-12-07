package app.qnet.mobile

fun interface TokenListener {
    fun onToken(textSoFar: String)
}

object NativeLlama {
    init {
        System.loadLibrary("qnet_llama")
    }

    external fun nativeLoad(modelPath: String, threads: Int): String?
    external fun nativeGenerate(prompt: String, maxTokens: Int, temperature: Float): String
    external fun nativeGenerateStreaming(prompt: String, maxTokens: Int, temperature: Float, listener: TokenListener): String
    external fun nativeUnload()

    fun load(modelPath: String, threads: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)): String? =
        nativeLoad(modelPath, threads)

    fun generate(prompt: String, maxTokens: Int = 128, temperature: Float = 0.7f): String =
        nativeGenerate(prompt, maxTokens, temperature)

    fun generateStreaming(prompt: String, maxTokens: Int = 128, temperature: Float = 0.7f, listener: TokenListener): String =
        nativeGenerateStreaming(prompt, maxTokens, temperature, listener)
}
