package app.qnet.mobile

import android.content.Context
import android.net.Uri
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Local document export. No content is sent to a conversion service. */
object DocumentExporter {
    fun write(context: Context, uri: Uri, text: String, format: String) {
        val output = context.contentResolver.openOutputStream(uri) ?: error("Android could not create the destination file.")
        output.use { stream ->
            when (format.lowercase()) {
                "docx" -> writeDocx(stream, text)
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
