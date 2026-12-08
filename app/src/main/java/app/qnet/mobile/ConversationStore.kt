package app.qnet.mobile

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ChatConversation(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val messages: List<Message>
)

data class ChatArchive(
    val chats: List<ChatConversation>,
    val activeChatId: String
)

/**
 * Local-only multi-conversation archive. Uses app-private storage and AtomicFile.
 * Older single-conversation data is migrated on first load.
 */
object ConversationStore {
    private const val FILE_NAME = "chat_archive.json"
    private const val LEGACY_FILE_NAME = "conversation.json"
    private const val MAX_CHATS = 50
    private const val MAX_MESSAGES = 120
    private const val MAX_TOTAL_CHARS = 300_000

    fun newChat(title: String = "New chat"): ChatConversation =
        ChatConversation(UUID.randomUUID().toString(), title, System.currentTimeMillis(), emptyList())

    fun load(context: Context): ChatArchive = runCatching {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return@runCatching migrateLegacy(context)
        val root = AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        val items = root.optJSONArray("chats") ?: JSONArray()
        val chats = buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val id = item.optString("id")
                if (id.isBlank()) continue
                val messagesJson = item.optJSONArray("messages") ?: JSONArray()
                val messages = buildList {
                    for (messageIndex in 0 until messagesJson.length()) {
                        val message = messagesJson.optJSONObject(messageIndex) ?: continue
                        val role = message.optString("role")
                        val text = message.optString("text")
                        if ((role == "You" || role == "Qnet") && text.isNotBlank()) add(Message(role, text))
                    }
                }.takeLast(MAX_MESSAGES)
                add(ChatConversation(id, item.optString("title").ifBlank { "New chat" },
                    item.optLong("updatedAt", 0L), messages))
            }
        }.sortedByDescending { it.updatedAt }.take(MAX_CHATS)
        val safeChats = chats.ifEmpty { listOf(newChat()) }
        val active = root.optString("activeChatId").takeIf { id -> safeChats.any { it.id == id } } ?: safeChats.first().id
        ChatArchive(safeChats, active)
    }.getOrElse { migrateLegacy(context) }

    fun save(context: Context, chats: List<ChatConversation>, activeChatId: String) {
        val array = JSONArray()
        chats.sortedByDescending { it.updatedAt }.take(MAX_CHATS).forEach { chat ->
            val messages = JSONArray()
            bound(chat.messages).forEach { message ->
                messages.put(JSONObject().put("role", message.role).put("text", message.text))
            }
            array.put(JSONObject()
                .put("id", chat.id)
                .put("title", chat.title.take(80))
                .put("updatedAt", chat.updatedAt)
                .put("messages", messages))
        }
        val root = JSONObject().put("schemaVersion", 2)
            .put("activeChatId", activeChatId)
            .put("chats", array)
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

    private fun migrateLegacy(context: Context): ChatArchive {
        val messages = runCatching {
            val legacy = AtomicFile(File(context.filesDir, LEGACY_FILE_NAME))
            val root = legacy.openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
            val items = root.optJSONArray("messages") ?: JSONArray()
            buildList {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val role = item.optString("role")
                    val text = item.optString("text")
                    if ((role == "You" || role == "Qnet") && text.isNotBlank()) add(Message(role, text))
                }
            }.takeLast(MAX_MESSAGES)
        }.getOrDefault(emptyList())
        val chat = newChat(if (messages.isEmpty()) "New chat" else "Previous conversation").copy(messages = messages)
        return ChatArchive(listOf(chat), chat.id)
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
