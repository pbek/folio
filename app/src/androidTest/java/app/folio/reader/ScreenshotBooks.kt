package app.folio.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal suspend fun seedScreenshotLibrary(storage: BookStorage): Book {
    val atlas = storage.import(BookOrigin.CalibreWeb) {
        demoEpub("small-hours", "A Map of Small Hours", "Iris Bell",
            listOf("The Night Train" to listOf("Every window along the night train held a small and passing world.")),
            listOf("A MAP OF", "SMALL HOURS"), "#51445F", "#17182C").inputStream()
    }
    storage.select(atlas)
    storage.save(atlas, BookPosition(offsetMs = 1500))
    val letters = storage.import {
        demoEpub("orchard", "Letters from the Orchard", "Rowan Vale",
            listOf("First Frost" to listOf("The first letter arrived just as the pears were being lifted into baskets.")),
            listOf("LETTERS FROM", "THE ORCHARD"), "#4A5947", "#1F2C24").inputStream()
    }
    storage.select(letters)
    storage.setFinished(letters.id, true)
    return storage.import {
        demoEpub("lantern", sampleBook.title, "A Folio original",
            sampleBook.chapters.mapIndexed { index, chapter ->
                val paragraphs = chapter.readingParagraphs.map { range ->
                    range.joinToString(" ") { chapter.passages[it].text }
                }
                chapter.title to if (index == 0) {
                    listOf(paragraphs.take(4).joinToString(" ")) + paragraphs.drop(4)
                } else paragraphs
            },
            listOf("THE LANTERN", "AT LOW TIDE"), "#384254", "#131726").inputStream()
    }
}

private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

internal fun demoEpub(id: String, title: String, author: String, chapters: List<Pair<String, List<String>>>,
    coverTitle: List<String>, sky: String, sea: String, illustrated: Boolean = false,
    rightToLeft: Boolean = false): ByteArray {
    val version = if (rightToLeft) "3.0" else "2.0"
    val language = if (rightToLeft) "ar" else "en"
    val direction = if (rightToLeft) """ dir="rtl"""" else ""
    val progression = if (rightToLeft) """ page-progression-direction="rtl"""" else ""
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        val mimetype = "application/epub+zip".toByteArray()
        zip.putNextEntry(ZipEntry("mimetype").apply {
            time = 0
            method = ZipEntry.STORED
            size = mimetype.size.toLong()
            crc = CRC32().apply { update(mimetype) }.value
        })
        zip.write(mimetype)
        zip.closeEntry()
        fun entry(path: String, content: ByteArray) {
            zip.putNextEntry(ZipEntry(path).apply { time = 0 })
            zip.write(content)
            zip.closeEntry()
        }
        fun text(path: String, body: String) = entry(path, body.trimIndent().toByteArray())
        text("META-INF/container.xml", """
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles>
            </container>
        """)
        val manifest = chapters.indices.joinToString("") {
            """<item id="ch$it" href="ch$it.xhtml" media-type="application/xhtml+xml"/>"""
        }
        val spine = chapters.indices.joinToString("") { """<itemref idref="ch$it"/>""" }
        text("book.opf", """
            <package xmlns="http://www.idpf.org/2007/opf" version="$version" unique-identifier="id">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="id">folio-demo-$id</dc:identifier>
                <dc:title>${escape(title)}</dc:title><dc:creator>${escape(author)}</dc:creator>
                <dc:language>$language</dc:language><meta name="cover" content="cover"/>
              </metadata>
              <manifest>
                <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                <item id="cover" href="cover.jpg" media-type="image/jpeg"/>$manifest
              </manifest>
              <spine toc="ncx"$progression>$spine</spine>
            </package>
        """)
        val navigation = chapters.mapIndexed { index, (label, paragraphs) ->
            val content = paragraphs.joinToString("") { "<p>${escape(it)}</p>" }
            val illustration = if (illustrated && index == 0) {
                """<p><em>Illustrated edition</em></p><img src="cover.jpg" alt="Harbor illustration" style="width: 8em;" />"""
            } else ""
            text("ch$index.xhtml", """
                <html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$language"$direction>
                  <head><title>${escape(label)}</title></head><body$direction>$content$illustration</body>
                </html>
            """)
            """<navPoint id="ch$index" playOrder="${index + 1}"><navLabel><text>${escape(label)}</text></navLabel><content src="ch$index.xhtml"/></navPoint>"""
        }.joinToString("")
        text("toc.ncx", """
            <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
              <head><meta name="dtb:uid" content="folio-demo-$id"/></head>
              <docTitle><text>${escape(title)}</text></docTitle><navMap>$navigation</navMap>
            </ncx>
        """)
        entry("cover.jpg", demoCover(coverTitle, sky, sea))
    }
    return bytes.toByteArray()
}

private fun demoCover(title: List<String>, sky: String, sea: String): ByteArray {
    val bitmap = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, 400f, 640f, Color.parseColor(sky), Color.parseColor(sea),
        Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, 480f, 640f, paint)
    paint.shader = null
    paint.color = Color.parseColor("#EFC294")
    paint.alpha = 115
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.5f
    canvas.drawRect(24f, 24f, 456f, 616f, paint)
    for (radius in 52..92 step 10) canvas.drawCircle(255f, 298f, radius.toFloat(), paint)
    for (line in 0..6) {
        val width = 80f + (line % 4) * 20f
        val y = 392f + 12f * line
        canvas.drawLine(255f - width, y, 255f + width, y, paint)
    }
    paint.style = Paint.Style.FILL
    paint.alpha = 255
    canvas.drawCircle(255f, 280f, 8f, paint)
    canvas.drawPath(Path().apply {
        moveTo(249f, 291f); lineTo(261f, 291f); lineTo(268f, 372f); lineTo(242f, 372f); close()
    }, paint)
    paint.textAlign = Paint.Align.CENTER
    paint.typeface = Typeface.create("serif", Typeface.NORMAL)
    paint.textSize = 37f
    title.forEachIndexed { index, line -> canvas.drawText(line, 240f, 117f + index * 48f, paint) }
    paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    paint.textSize = 15f
    canvas.drawText("F O L I O   /   D E M O   E D I T I O N", 240f, 565f, paint)
    return ByteArrayOutputStream().apply { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, this)) }.toByteArray()
}
