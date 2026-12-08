package app.qnet.mobile

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Stores the current conversation in app-private storage.
 * The file never leaves the device and is replaced atomically to avoid
 * corrupting the chat if Android stops the process during a write.
 */
object ConversationStore {
    private const val FILE_NAME = "conversation.json"
    private const val MAX_MESSAGES = 120
    private const val MAX_TOTAL_CHARS = 300_000

    fun load(context: Context): List<Message> = runCatching {
        val file = AtomicFile(File(context.filesDir, FILE_NAME))
        val root = file.openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        val items = root.optJSONArray("messages") ?: JSONArray()
        buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val role = item.optString("role")
                val text = item.optString("text")
                if ((role == "You" || role == "Qnet") && text.isNotBlank()) {
                    add(Message(role, text))
                }
            }
        }.takeLast(MAX_MESSAGES)
    }.getOrDefault(emptyList())

    fun save(context: Context, messages: List<Message>) {
        val bounded = bound(messages)
        val array = JSONArray()
        bounded.forEach { message ->
            array.put(JSONObject().put("role", message.role).put("text", message.text))
        }
        val root = JSONObject().put("schemaVersion", 1).put("messages", array)
        val file = AtomicFile(File(context.filesDir, FILE_NAME))
        var stream: java.io.FileOutputStream? = null
        try {
            val output = file.startWrite()
            stream = output
            output.write(root.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
            stream = null
        } catch (error: Exception) {
            stream?.let { file.failWrite(it) }
            throw error
        }
    }

    fun clear(context: Context) {
        AtomicFile(File(context.filesDir, FILE_NAME)).delete()
    }

    private fun bound(messages: List<Message>): List<Message> {
        val result = ArrayDeque<Message>()
        var chars = 0
        messages.takeLast(MAX_MESSAGES).asReversed().forEach { message ->
            if (message.role != "You" && message.role != "Qnet") return@forEach
            val remaining = MAX_TOTAL_CHARS - chars
            if (remaining <= 0) return@forEach
            val text = if (message.text.length > remaining) message.text.takeLast(remaining) else message.text
            if (text.isNotBlank()) {
                result.addFirst(Message(message.role, text))
                chars += text.length
            }
        }
        return result.toList()
    }
}
