package app.qnet.mobile

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.zip.ZipInputStream

data class QnetDocument(
    val name: String,
    val type: String,
    val text: String = "",
    val warning: String = ""
) {
    val isReadable: Boolean get() = text.isNotBlank()
}

object DocumentReader {
    private const val MAX_CHARS = 100_000

    fun read(context: Context, uri: Uri): QnetDocument {
        val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else "Attached file"
            } else "Attached file"
        } ?: "Attached file"
        val lower = name.lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()

        val textFile = lower.endsWith(".txt") || lower.endsWith(".md") ||
            lower.endsWith(".csv") || lower.endsWith(".json") ||
            lower.endsWith(".xml") || lower.endsWith(".html") ||
            mime.startsWith("text/") || mime.contains("json") || mime.contains("xml")

        if (textFile) {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return QnetDocument(name, "Text", warning = "Android could not read this file.")
            return if (text.length > MAX_CHARS) QnetDocument(name, "Text", warning = "File exceeds the current 100,000-character context limit.")
                else QnetDocument(name, "Text", text)
        }

        if (lower.endsWith(".docx") || mime.contains("wordprocessingml")) {
            val xml = context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    var result = ""
                    while (entry != null) {
                        if (entry.name == "word/document.xml") {
                            result = zip.bufferedReader(Charsets.UTF_8).readText()
                            break
                        }
                        entry = zip.nextEntry
                    }
                    result
                }
            }.orEmpty()
            if (xml.isBlank()) return QnetDocument(name, "DOCX", warning = "Could not extract text from this Word document.")
            val plain = xml.replace(Regex("<w:tab[^>]*/>"), " ")
                .replace(Regex("</w:p>"), "\n")
                .replace(Regex("<[^>]+>"), "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'")
            return if (plain.length > MAX_CHARS) QnetDocument(name, "DOCX", warning = "Document exceeds the current 100,000-character context limit.")
                else QnetDocument(name, "DOCX", plain)
        }

        val type = when {
            lower.endsWith(".pdf") || mime == "application/pdf" -> "PDF"
            mime.startsWith("image/") -> "Image"
            mime.startsWith("audio/") -> "Audio"
            mime.startsWith("video/") -> "Video"
            else -> "Unknown file"
        }
        val warning = when (type) {
            "PDF" -> "PDF text extraction is not connected yet. Export it as TXT or DOCX first."
            "Image" -> "Attached, but the active text-only model cannot inspect images. A vision model/runtime is required."
            "Audio" -> "Audio transcription requires a separate speech-recognition model/runtime."
            "Video" -> "Video understanding requires a video decoder and vision runtime."
            else -> "This file format is not supported by the current document reader."
        }
        return QnetDocument(name, type, warning = warning)
    }
}
