package app.qnet.mobile

import android.net.Uri
import android.content.Context
import android.text.Html
import java.util.zip.ZipInputStream

/**
 * Lightweight, offline spreadsheet reader. Preserves sheet names, cell coordinates,
 * row boundaries and formulas so a language model can reason about table structure.
 * This is a text extraction layer, not a formula calculation engine.
 */
object SpreadsheetReader {
    private const val MAX_XML_BYTES = 4 * 1024 * 1024
    private const val MAX_CELLS = 20_000
    private const val MAX_OUTPUT_CHARS = 100_000

    fun readXlsx(context: Context, uri: Uri, name: String): QnetDocument = runCatching {
        val entries = readEntries(context, uri)
        val shared = entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings).orEmpty()
        val rels = parseRelationships(entries["xl/_rels/workbook.xml.rels"].orEmpty())
        val sheetNames = parseSheetNames(entries["xl/workbook.xml"].orEmpty())
        val sheetPaths = sheetNames.mapNotNull { (sheetName, relId) ->
            val target = rels[relId] ?: return@mapNotNull null
            val path = normalizeWorkbookPath(target)
            val xml = entries[path] ?: return@mapNotNull null
            sheetName to xml
        }.ifEmpty {
            entries.filterKeys { it.matches(Regex("xl/worksheets/sheet[0-9]+\\.xml")) }
                .toSortedMap().map { it.key.substringAfterLast('/').removeSuffix(".xml") to it.value }
        }

        var cellsSeen = 0
        val output = StringBuilder()
        sheetPaths.forEachIndexed { sheetIndex, (sheetName, xml) ->
            if (output.isNotEmpty()) output.append("\n\n")
            output.append("SHEET: ").append(sheetName).append('\n')
            output.append("CELL | VALUE | FORMULA\n")
            val rows = Regex("<row\\b([^>]*)>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            rows.forEach { row ->
                val rowNumber = Regex("""\\br="(\d+)"""").find(row.groupValues[1])?.groupValues?.get(1) ?: "?"
                val rowCells = Regex("<c\\b([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(row.groupValues[2])
                rowCells.forEach { cell ->
                    if (++cellsSeen > MAX_CELLS) throw IllegalArgumentException("Spreadsheet exceeds the 20,000-cell extraction limit.")
                    val attrs = cell.groupValues[1]
                    val body = cell.groupValues[2]
                    val address = Regex("""\\br="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: "row$rowNumber"
                    val type = Regex("""\\bt="([^"]+)"""").find(attrs)?.groupValues?.get(1).orEmpty()
                    val rawValue = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1).orEmpty()
                    val value = when (type) {
                        "s" -> shared.getOrNull(rawValue.toIntOrNull() ?: -1).orEmpty()
                        "inlineStr" -> extractText(body)
                        "b" -> if (rawValue == "1") "TRUE" else "FALSE"
                        else -> decode(rawValue)
                    }
                    val formula = Regex("<f\\b[^>]*>(.*?)</f>", RegexOption.DOT_MATCHES_ALL)
                        .find(body)?.groupValues?.get(1)?.let { "=$it" }.orEmpty()
                    if (value.isNotBlank() || formula.isNotBlank()) {
                        output.append(address).append(" | ").append(value.ifBlank { "[formula result unavailable]" })
                            .append(" | ").append(formula).append('\n')
                    }
                    if (output.length > MAX_OUTPUT_CHARS) throw IllegalArgumentException("Spreadsheet text exceeds the 100,000-character extraction limit.")
                }
            }
            if (sheetIndex == sheetPaths.lastIndex) output.append("\n[End of workbook]")
        }
        if (output.isBlank()) QnetDocument(name, "XLSX", warning = "No worksheet cells were found.")
        else QnetDocument(name, "XLSX", output.toString().take(MAX_OUTPUT_CHARS))
    }.getOrElse { QnetDocument(name, "XLSX", warning = "Could not read spreadsheet: ${it.message ?: it.javaClass.simpleName}") }

    fun readOds(context: Context, uri: Uri, name: String): QnetDocument = runCatching {
        val xml = readEntries(context, uri)["content.xml"].orEmpty()
        if (xml.isBlank()) return@runCatching QnetDocument(name, "ODS", warning = "No spreadsheet content was found.")
        val output = StringBuilder("SHEET: Sheet 1\n")
        var rowIndex = 0
        var cellsSeen = 0
        Regex("<table:table-row\\b[^>]*>(.*?)</table:table-row>", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach { row ->
            rowIndex++
            val values = mutableListOf<String>()
            Regex("<table:table-cell\\b([^>]*)>(.*?)</table:table-cell>|<table:table-cell\\b([^>]*)/>|<table:covered-table-cell\\b[^>]*/?>", RegexOption.DOT_MATCHES_ALL)
                .findAll(row.groupValues[1]).forEach { cell ->
                    if (++cellsSeen > MAX_CELLS) throw IllegalArgumentException("Spreadsheet exceeds the 20,000-cell extraction limit.")
                    val attrs = cell.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() }
                        ?: cell.groupValues.getOrNull(3).orEmpty()
                    val body = cell.groupValues.getOrNull(2).orEmpty()
                    val repeatCount = Regex("""table:number-columns-repeated="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 100) ?: 1
                    val value = Regex("""(?:office:string-value|office:value)="([^"]+)"""").find(attrs)?.groupValues?.get(1)?.let(::decode)
                        ?: extractText(body)
                    repeat(repeatCount.coerceAtMost(100)) { values += value }
                }
            if (values.any { it.isNotBlank() }) {
                output.append("ROW ").append(rowIndex).append(": ").append(values.joinToString(" | ")).append('\n')
            }
            if (output.length > MAX_OUTPUT_CHARS) throw IllegalArgumentException("Spreadsheet text exceeds the 100,000-character extraction limit.")
        }
        if (rowIndex == 0) QnetDocument(name, "ODS", warning = "No table rows were found.")
        else QnetDocument(name, "ODS", output.toString().take(MAX_OUTPUT_CHARS))
    }.getOrElse { QnetDocument(name, "ODS", warning = "Could not read spreadsheet: ${it.message ?: it.javaClass.simpleName}") }

    fun readCsv(context: Context, uri: Uri, name: String): QnetDocument = runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val delimiter = listOf(',', ';', '\t').maxByOrNull { candidate -> raw.lineSequence().take(10).sumOf { it.count { c -> c == candidate } } } ?: ','
        val rows = parseCsv(raw, delimiter)
        val output = StringBuilder("TABLE: ").append(name).append("\n")
        rows.take(5_000).forEachIndexed { index, row ->
            output.append("ROW ").append(index + 1).append(": ").append(row.joinToString(" | ")).append('\n')
            if (output.length > MAX_OUTPUT_CHARS) throw IllegalArgumentException("CSV text exceeds the 100,000-character extraction limit.")
        }
        QnetDocument(name, "CSV", output.toString().take(MAX_OUTPUT_CHARS))
    }.getOrElse { QnetDocument(name, "CSV", warning = "Could not read CSV: ${it.message ?: it.javaClass.simpleName}") }

    private fun readEntries(context: Context, uri: Uri): Map<String, String> {
        val result = linkedMapOf<String, String>()
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".xml")) {
                        val bytes = zip.readBytesBounded(MAX_XML_BYTES)
                        result[entry.name] = bytes.toString(Charsets.UTF_8)
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        return result
    }

    private fun java.util.zip.ZipInputStream.readBytesBounded(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val n = read(buffer, 0, minOf(buffer.size, limit + 1 - total))
            if (n <= 0) break
            total += n
            if (total > limit) throw IllegalArgumentException("An XML entry exceeds the 4 MB safety limit.")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun parseSharedStrings(xml: String): List<String> =
        Regex("<si\\b[^>]*>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { extractText(it.groupValues[1]) }.toList()

    private fun parseRelationships(xml: String): Map<String, String> =
        Regex("<Relationship\\b([^>]*)/?>").findAll(xml).mapNotNull { match ->
            val attrs = match.groupValues[1]
            val id = Regex("""Id="([^"]+)"""").find(attrs)?.groupValues?.get(1)
            val target = Regex("""Target="([^"]+)"""").find(attrs)?.groupValues?.get(1)
            if (id != null && target != null) id to target else null
        }.toMap()

    private fun parseSheetNames(xml: String): List<Pair<String, String>> =
        Regex("<sheet\\b([^>]*)/?>").findAll(xml).mapNotNull { match ->
            val attrs = match.groupValues[1]
            val name = Regex("""name="([^"]+)"""").find(attrs)?.groupValues?.get(1)
            val rel = Regex("""r:id="([^"]+)"""").find(attrs)?.groupValues?.get(1)
            if (name != null && rel != null) decode(name) to rel else null
        }.toList()

    private fun normalizeWorkbookPath(target: String): String {
        val normalized = target.replace('\\', '/').removePrefix("/")
        return if (normalized.startsWith("xl/")) normalized else "xl/" + normalized.removePrefix("./")
    }

    private fun parseCsv(source: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < source.length) {
            val c = source[i]
            when {
                c == '"' && quoted && i + 1 < source.length && source[i + 1] == '"' -> { field.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == delimiter && !quoted -> { row += field.toString(); field.setLength(0) }
                (c == '\n' || c == '\r') && !quoted -> {
                    row += field.toString(); field.setLength(0)
                    if (row.any { it.isNotBlank() }) rows += row
                    row = mutableListOf()
                    if (c == '\r' && i + 1 < source.length && source[i + 1] == '\n') i++
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row += field.toString(); rows += row }
        return rows
    }

    private fun extractText(xml: String): String =
        Regex("<(?:[A-Za-z0-9_]+:)?t\\b[^>]*>(.*?)</(?:[A-Za-z0-9_]+:)?t>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).joinToString(" ") { decode(it.groupValues[1].replace(Regex("<[^>]+>"), "")) }
            .replace(Regex("\\s+"), " ").trim()

    private fun decode(value: String): String =
        Html.fromHtml(value.replace("&apos;", "&#39;"), Html.FROM_HTML_MODE_LEGACY).toString()
}
