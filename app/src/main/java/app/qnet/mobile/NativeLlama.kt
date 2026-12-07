package app.qnet.mobile

object NativeLlama {
    init {
        System.loadLibrary("qnet_llama")
    }

    external fun nativeLoad(modelPath: String, threads: Int): String?
    external fun nativeGenerate(prompt: String, maxTokens: Int, temperature: Float): String
    external fun nativeUnload()

    fun load(modelPath: String, threads: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)): String? =
        nativeLoad(modelPath, threads)

    fun generate(prompt: String, maxTokens: Int = 256, temperature: Float = 0.7f): String =
        nativeGenerate(prompt, maxTokens, temperature)
}
