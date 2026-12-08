package app.qnet.mobile

import android.content.Context
import android.net.Uri
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.Color
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Local document export. No content is sent to a conversion service. */
object DocumentExporter {
    fun write(context: Context, uri: Uri, text: String, format: String) {
        val output = context.contentResolver.openOutputStream(uri) ?: error("Android could not create the destination file.")
        output.use { stream ->
            when (format.lowercase()) {
                "docx" -> writeDocx(stream, text)
                "pdf" -> writePdf(stream, text)
                "txt", "md", "csv" -> stream.write(text.toByteArray(Charsets.UTF_8))
                else -> error("Unsupported export format: $format")
            }
        }
    }

    private fun writeDocx(output: java.io.OutputStream, text: String) {
        ZipOutputStream(output).use { zip ->
            fun entry(name: String, value: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>""")
            entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>""")
            val paragraphs = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').joinToString("") { line ->
                val safe = line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                "<w:p><w:r><w:t xml:space=\"preserve\">$safe</w:t></w:r></w:p>"
            }
            entry("word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs<w:sectPr/></w:body></w:document>""")
        }
    }
}

    private fun writePdf(output: java.io.OutputStream, text: String) {
        val document = PdfDocument()
        try {
            val pageWidth = 595
            val pageHeight = 842
            val margin = 48f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(28, 35, 48)
                textSize = 10.5f
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            }
            val lineHeight = 15f
            val maxWidth = pageWidth - margin * 2
            val lines = mutableListOf<String>()
            text.replace("\\r\\n", "\\n").replace('\\r', '\\n').split('\\n').forEach { paragraph ->
                if (paragraph.isEmpty()) { lines += ""; return@forEach }
                var current = StringBuilder()
                paragraph.split(Regex("\\s+")).forEach { word ->
                    val candidate = if (current.isEmpty()) word else current.toString() + " " + word
                    if (paint.measureText(candidate) > maxWidth && current.isNotEmpty()) {
                        lines += current.toString()
                        current = StringBuilder(word)
                    } else {
                        if (current.isNotEmpty()) current.append(' ')
                        current.append(word)
                    }
                }
                lines += current.toString()
            }
            val usableLines = ((pageHeight - margin * 2) / lineHeight).toInt().coerceAtLeast(1)
            lines.chunked(usableLines).forEachIndexed { index, pageLines ->
                val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = document.startPage(info)
                var y = margin + paint.textSize
                pageLines.forEach { line ->
                    page.canvas.drawText(line, margin, y, paint)
                    y += lineHeight
                }
                document.finishPage(page)
            }
            document.writeTo(output)
        } finally {
            document.close()
        }
    }
