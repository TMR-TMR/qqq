package app.qnet.mobile

import org.json.JSONObject

enum class QnetTask { DIRECT, DEEP, DOCUMENT, IMAGE, VIDEO, MUSIC }

data class QnetTaskPlan(
    val task: QnetTask,
    val answer: String = "",
    val taskPrompt: String = "",
    val note: String = ""
)

/**
 * The lightweight on-device model is the dispatcher, not the user's main
 * assistant. It returns a small machine-readable plan and never exposes
 * private reasoning. If its JSON is malformed, conservative local rules
 * provide a safe fallback.
 */
object TaskRouter {
    suspend fun plan(userText: String, hasDocument: Boolean): QnetTaskPlan {
        val system = """
            You are Qnet's task dispatcher. Do not solve complex tasks.
            Classify the user's request into exactly one route:
            DIRECT = simple factual/conversational answer you can answer briefly.
            DEEP = reasoning, coding, detailed analysis, long writing, comparison, or multi-step task.
            DOCUMENT = a document is attached or the user asks to analyze/read/summarize a file.
            IMAGE = the user wants a new image or image edit.
            VIDEO = the user wants video generation or editing.
            MUSIC = the user wants music/audio generation.
            Return ONLY valid JSON with keys route, answer, task_prompt, note.
            For DIRECT, put the concise answer in answer.
            For other routes, leave answer empty and put a concise actionable instruction for the specialist in task_prompt.
            Never include chain-of-thought or hidden reasoning. Do not invent tools or claim a tool ran.
        """.trimIndent()
        val user = "Attachment present: $hasDocument\nUser request:\n$userText"
        val raw = GenieXRuntime.generate(listOf("system" to system, "user" to user)) { }
        return parse(raw, userText, hasDocument)
    }

    private fun parse(raw: String, userText: String, hasDocument: Boolean): QnetTaskPlan {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start >= 0 && end > start) {
            runCatching {
                val json = JSONObject(raw.substring(start, end + 1))
                val task = runCatching {
                    QnetTask.valueOf(json.optString("route", "DEEP").uppercase())
                }.getOrDefault(QnetTask.DEEP)
                return QnetTaskPlan(
                    task = if (hasDocument && task == QnetTask.DIRECT) QnetTask.DOCUMENT else task,
                    answer = json.optString("answer").trim(),
                    taskPrompt = json.optString("task_prompt").trim(),
                    note = json.optString("note").trim()
                )
            }
        }
        val lower = userText.lowercase()
        val fallback = when {
            hasDocument -> QnetTask.DOCUMENT
            listOf("generate an image", "make a picture", "draw ", "создай изображение", "нарисуй", "сгенерируй фото", "сделай картинку").any { lower.contains(it) } -> QnetTask.IMAGE
            listOf("generate a video", "make a video", "сгенерируй видео", "создай видео").any { lower.contains(it) } -> QnetTask.VIDEO
            listOf("generate music", "compose a song", "сгенерируй музыку", "напиши песню").any { lower.contains(it) } -> QnetTask.MUSIC
            userText.length > 420 || listOf("analyze", "compare", "explain in detail", "implement", "разбери подробно", "сравни", "реализуй", "проанализируй").any { lower.contains(it) } -> QnetTask.DEEP
            else -> QnetTask.DIRECT
        }
        return if (fallback == QnetTask.DIRECT && raw.isNotBlank()) {
            QnetTaskPlan(QnetTask.DIRECT, answer = raw.trim())
        } else {
            QnetTaskPlan(fallback, taskPrompt = userText, note = "Fallback route: the dispatcher response was not valid JSON.")
        }
    }
}
