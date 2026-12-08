package app.qnet.mobile

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Html
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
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
    private const val MAX_FILE_BYTES = 40L * 1024L * 1024L

    fun read(context: Context, uri: Uri): QnetDocument {
        val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else "Attached file"
            } else "Attached file"
        } ?: "Attached file"
        val lower = name.lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) it.getLong(0) else -1L
        } ?: -1L
        if (size > MAX_FILE_BYTES) return QnetDocument(name, kind(lower), warning = "File exceeds the 40 MB safety limit.")

        val isText = lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv") ||
            lower.endsWith(".json") || lower.endsWith(".xml") || lower.endsWith(".html") ||
            mime.startsWith("text/") || mime.contains("json") || mime.contains("xml")
        if (lower.endsWith(".csv")) return SpreadsheetReader.readCsv(context, uri, name)
        if (isText) {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return QnetDocument(name, "Text", warning = "Android could not read this file.")
            return bounded(name, "Text", text)
        }

        return try {
            when {
                lower.endsWith(".pdf") || mime == "application/pdf" -> readPdf(context, name, uri)
                lower.endsWith(".docx") || mime.contains("wordprocessingml") -> {
                    val entries = readZip(context, uri, setOf("word/document.xml", "word/header1.xml", "word/footer1.xml"))
                    bounded(name, "DOCX", entries.entries.sortedBy { it.key }.joinToString("\n") { extractTags(it.value, "t") })
                }
                lower.endsWith(".xlsx") || mime.contains("spreadsheetml") -> SpreadsheetReader.readXlsx(context, uri, name)
                lower.endsWith(".pptx") || mime.contains("presentationml") -> readPptx(context, name, uri)
                lower.endsWith(".ods") -> SpreadsheetReader.readOds(context, uri, name)
                lower.endsWith(".odt") || lower.endsWith(".odp") -> {
                    val xml = readZip(context, uri, setOf("content.xml"))["content.xml"].orEmpty()
                    bounded(name, kind(lower), extractTags(xml, "p"))
                }
                lower.endsWith(".rtf") -> {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    val plain = raw.replace(Regex("(?i)\\\\'[0-9a-f]{2}"), " ")
                        .replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), " ")
                        .replace(Regex("[{}]"), " ").replace(Regex("\\s+"), " ").trim()
                    bounded(name, "RTF", plain)
                }
                lower.endsWith(".doc") || lower.endsWith(".xls") || lower.endsWith(".ppt") ->
                    QnetDocument(name, kind(lower), warning = "Legacy binary Office format is not supported yet. Save it as DOCX, XLSX or PPTX.")
                else -> QnetDocument(name, kind(lower), warning = "This format is not supported by the installed local readers.")
            }
        } catch (error: Throwable) {
            QnetDocument(name, kind(lower), warning = "Could not read this document: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun readPdf(context: Context, name: String, uri: Uri): QnetDocument {
        PDFBoxResourceLoader.init(context.applicationContext)
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { document ->
                if (document.isEncrypted) throw IllegalArgumentException("Password-protected PDF files are not supported yet.")
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                    startPage = 1
                    endPage = minOf(document.numberOfPages, 200)
                }
                val extracted = stripper.getText(document)
                if (document.numberOfPages > 200) extracted + "\\n\\n[Only the first 200 pages were processed.]"
                else extracted
            }
        }.orEmpty()
        if (text.isBlank()) return QnetDocument(name, "PDF", warning = "No selectable text found. This may be a scanned PDF; OCR is not integrated yet.")
        return bounded(name, "PDF", text)
    }

    private fun readXlsx(context: Context, name: String, uri: Uri): QnetDocument {
        val entries = readZip(context, uri, emptySet())
        val shared = entries["xl/sharedStrings.xml"]?.let { xml ->
            Regex("<si(?:\\s[^>]*)?>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                .map { extractTags(it.value, "t") }.toList()
        }.orEmpty()
        val sheets = entries.filterKeys { it.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml")) }.toSortedMap()
        val text = sheets.entries.joinToString("\n\n") { (path, xml) ->
            val rows = Regex("<row(?:\\s[^>]*)?>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { row ->
                Regex("<c([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).joinToString(" | ") { cell ->
                    val attrs = cell.groupValues[1]
                    val body = cell.groupValues[2]
                    val value = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1).orEmpty()
                    val index = value.toIntOrNull()
                    when {
                        attrs.contains("t=\"s\"") && index != null -> shared.getOrNull(index).orEmpty()
                        attrs.contains("t=\"inlineStr\"") -> extractTags(body, "t")
                        else -> Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString()
                    }
                }
            }.joinToString("\n")
            "${path.substringAfterLast('/')}:\n$rows"
        }
        return bounded(name, "XLSX", text)
    }

    private fun readPptx(context: Context, name: String, uri: Uri): QnetDocument {
        val slides = readZip(context, uri, emptySet())
            .filterKeys { it.matches(Regex("ppt/slides/slide[0-9]+\\.xml")) }.toSortedMap()
        val text = slides.entries.joinToString("\n\n") { (path, xml) ->
            "${path.substringAfterLast('/')}:\n" + extractTags(xml, "t")
        }
        return bounded(name, "PPTX", text)
    }

    private fun readZip(context: Context, uri: Uri, wanted: Set<String>): Map<String, String> {
        val result = linkedMapOf<String, String>()
        context.contentResolver.openInputStream(uri)?.use { source ->
            ZipInputStream(source).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val include = wanted.isEmpty() || entry.name in wanted ||
                        entry.name.startsWith("xl/worksheets/sheet") || entry.name.startsWith("ppt/slides/slide")
                    if (!entry.isDirectory && include && entry.name.endsWith(".xml")) {
                        val remaining = MAX_CHARS * 4 - result.values.sumOf { it.length }
                        if (remaining <= 0) throw IllegalArgumentException("Office document expands beyond the extraction safety limit.")
                        val bytes = zip.readLimited(remaining + 1)
                        if (bytes.size > remaining) throw IllegalArgumentException("Office document expands beyond the extraction safety limit.")
                        result[entry.name] = bytes.toString(Charsets.UTF_8)
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        return result
    }

    private fun java.util.zip.ZipInputStream.readLimited(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream(minOf(limit, 8192))
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = read(buffer, 0, minOf(buffer.size, limit - total))
            if (count <= 0) break
            output.write(buffer, 0, count)
            total += count
            if (total >= limit) break
        }
        return output.toByteArray()
    }

    private fun extractTags(xml: String, tag: String): String {
        val pattern = Regex("<(?:[A-Za-z0-9_]+:)?${Regex.escape(tag)}\\b[^>]*>(.*?)</(?:[A-Za-z0-9_]+:)?${Regex.escape(tag)}>", RegexOption.DOT_MATCHES_ALL)
        return pattern.findAll(xml).joinToString(" ") { match ->
            Html.fromHtml(match.groupValues[1].replace(Regex("<[^>]+>"), ""), Html.FROM_HTML_MODE_LEGACY).toString()
        }.replace(Regex("\\s+"), " ").trim()
    }

    private fun bounded(name: String, type: String, text: String): QnetDocument =
        if (text.isBlank()) QnetDocument(name, type, warning = "No readable text was found in this file.")
        else if (text.length > MAX_CHARS) QnetDocument(name, type, warning = "Document exceeds the current 100,000-character context limit.")
        else QnetDocument(name, type, text)

    private fun kind(name: String): String = when {
        name.endsWith(".pdf", true) -> "PDF"
        name.endsWith(".docx", true) || name.endsWith(".doc", true) -> "Word"
        name.endsWith(".xlsx", true) || name.endsWith(".xls", true) -> "Excel"
        name.endsWith(".pptx", true) || name.endsWith(".ppt", true) -> "PowerPoint"
        name.endsWith(".odt", true) -> "ODT"
        name.endsWith(".ods", true) -> "ODS"
        name.endsWith(".odp", true) -> "ODP"
        else -> "Document"
    }
}
