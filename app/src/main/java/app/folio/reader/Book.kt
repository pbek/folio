package app.folio.reader

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.coverFitting
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.format.Specification
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser

internal data class Book(
    val title: String,
    val author: String,
    val chapters: List<Chapter>,
    val cover: Bitmap? = null,
    val id: String,
    val language: String? = null,
) {
    val timeline = BookTimeline(chapters.map { it.passages.size })
    private val chapterStartsMs = chapters.runningFold(0L) { total, chapter -> total + chapter.estimatedDurationMs }

    fun listeningTime(chapter: Int, elapsedInChapterMs: Long, speed: Float) = ListeningTime(
        chapterStartsMs.last() / speed.toDouble(),
        (chapterStartsMs[chapter] + elapsedInChapterMs) / speed.toDouble(),
    )
}

private val word = Regex("[\\p{L}\\p{N}]+(?:[’'][\\p{L}\\p{N}]+)*")
private val unspacedScript = Regex("[\\p{sc=Han}\\p{sc=Hiragana}\\p{sc=Katakana}]")
private const val ESTIMATED_WORD_MS = 375L // 160 words per minute at 1×.

private fun narrationWordCount(text: String, wordCount: Int): Int {
    if (!unspacedScript.containsMatchIn(text)) return wordCount
    // Japanese narration can contain whole sentences without spaces.
    val boundaries = BreakIterator.getWordInstance(Locale.JAPANESE).apply { setText(text) }
    var count = 0
    var start = boundaries.first()
    var end = boundaries.next()
    while (end != BreakIterator.DONE) {
        if (word.containsMatchIn(text.substring(start, end))) count++
        start = end
        end = boundaries.next()
    }
    return count
}

internal data class Chapter(val title: String, val passages: List<Passage>, val source: Link? = null) {
    private val wordStarts = passages.runningFold(0) { total, passage -> total + word.findAll(passage.text).count() }
    val words = wordStarts.last()
    private val passageStartsMs = passages.indices.runningFold(0L) { total, index ->
        val passage = passages[index]
        val passageWords = narrationWordCount(passage.text, wordStarts[index + 1] - wordStarts[index])
        total + passageWords * ESTIMATED_WORD_MS + passage.pauseMs
    }
    val estimatedDurationMs = passageStartsMs.last()

    val readingParagraphs: List<IntRange> by lazy {
        buildList {
            var start = 0
            for ((index, passage) in passages.withIndex()) {
                if (passage.endsParagraph || index == passages.lastIndex) {
                    add(start..index)
                    start = index + 1
                }
            }
        }
    }

    fun wordsThrough(passage: Int, fraction: Float): Int {
        val index = passage.coerceIn(passages.indices)
        return wordStarts[index] + ((wordStarts[index + 1] - wordStarts[index]) * fraction.coerceIn(0f, 1f)).toInt()
    }

    fun estimatedElapsedMs(passage: Int, fraction: Float?, offsetMs: Long): Long {
        val index = passage.coerceIn(passages.indices)
        val start = passageStartsMs[index]
        val durationMs = passageStartsMs[index + 1] - start
        val elapsedMs = fraction?.let { (durationMs * it.toDouble()).toLong() } ?: offsetMs
        return start + elapsedMs.coerceIn(0, durationMs)
    }
}
internal data class Passage(val text: String, val pauseMs: Int, val endsParagraph: Boolean = true)

internal suspend fun openEpubPublication(
    context: Context,
    uri: Uri,
    client: HttpClient = DefaultHttpClient(),
): Publication {
    val retriever = AssetRetriever(context.contentResolver, client)
    val url = AbsoluteUrl(uri.toString()) ?: error("This file could not be opened.")
    val asset = retriever.retrieve(url).getOrElse { error("This file could not be read.") }
    try {
        check(asset.format.conformsTo(Specification.Epub)) { "Choose a DRM-free EPUB file." }
        return PublicationOpener(EpubParser(client)).open(asset, allowUserInteraction = false)
            .getOrElse { error("This EPUB could not be opened. Check that it is DRM-free.") }
    } catch (failure: Exception) {
        asset.close()
        throw failure
    }
}

internal suspend fun openBook(context: Context, uri: Uri, id: String): Book = withContext(Dispatchers.IO) {
    val publication = openEpubPublication(context, uri)
    try {
        val titles = mutableMapOf<String, String>()
        fun collect(links: List<Link>) {
            for (link in links) {
                link.title?.takeIf { it.isNotBlank() }?.let {
                    titles.putIfAbsent(link.href.toString().substringBefore('#'), it)
                }
                collect(link.children)
            }
        }
        collect(publication.tableOfContents)
        val chapters = buildList {
            for (link in publication.readingOrder) {
                val body = publication.narrationBody(link) ?: continue
                body.ignoredNarrationElements().remove()
                val heading = body.selectFirst("h1,h2,h3")?.text()
                val passages = body.narrationParagraphs().flatMap { narrationPassages(it.text()) }
                if (passages.isEmpty()) continue
                val title = titles[link.href.toString()] ?: link.title ?: heading
                add(Chapter(title.orEmpty().ifBlank { "Section ${size + 1}" }, passages, link))
            }
        }
        require(chapters.isNotEmpty()) { "No readable text was found in this EPUB." }
        Book(
            publication.metadata.title.orEmpty().ifBlank { "Untitled book" },
            publication.metadata.authors.joinToString(", ") { it.name }.ifBlank { "Unknown author" },
            chapters,
            publication.coverFitting(Size(900, 900)),
            id,
            publication.metadata.languages.firstOrNull(),
        )
    } finally {
        publication.close()
    }
}

internal suspend fun Publication.narrationBody(link: Link): Element? {
    val bytes = get(link)?.read()?.getOrElse { return null } ?: return null
    return bytes.inputStream().use { Jsoup.parse(it, null, "").body() }
}

private const val LOCAL_LINK_FRAGMENT = "(?i)^(?![a-z][a-z0-9+.-]*:|//)[^#]*#"

internal fun Element.ignoredNarrationElements() = select(
    "script, style, nav, [hidden], [aria-hidden=true], " +
        "[role~=(^|\\s)doc-(noteref|footnote|pagebreak)(\\s|$)], " +
        "[epub:type~=(^|\\s)(noteref|footnote|pagebreak)(\\s|$)], " +
        ".noteref, .footnote-ref, .footnoteref, a.fnanchor, .pagenum, .page-number, " +
        // Older EPUBs may identify notes only through a numbered link and its target.
        "a[href~=${LOCAL_LINK_FRAGMENT}(?:note|endnote|footnote|fn|_?ftn)[_-]?\\d+(?:[_-]\\d+)*$]:matches(^\\d+$), " +
        ".endnotes a[href~=${LOCAL_LINK_FRAGMENT}mark\\d+_\\d+$]:matches(^\\d+\\.?$)",
)

internal fun Element.narrationParagraphs(): List<Element> =
    select("p,h1,h2,h3,h4,h5,h6,li,blockquote,pre,div,section")
        .filter { block -> block.children().none { it.isBlock } }
        .ifEmpty { listOf(this) }

internal fun normalizeNarrationText(text: String): String =
    text.replace("\u00ad", "").replace(Regex("[\\s\\u00a0]+"), " ").trim()

internal fun narrationPassages(paragraph: String): List<Passage> {
    val text = normalizeNarrationText(paragraph)
    if (text.isEmpty()) return emptyList()
    if (text.matches(Regex("[*·•—–_\\s]+"))) return listOf(Passage("", 900))
    val limit = 290
    val chunks = mutableListOf<String>()
    val sentences = BreakIterator.getSentenceInstance(Locale.US).apply { setText(text) }
    var start = sentences.first()
    var end = sentences.next()
    var pending = ""
    while (end != BreakIterator.DONE) {
        var sentence = text.substring(start, end).trim()
        if (pending.isNotEmpty() && pending.length + sentence.length + 1 > limit) {
            chunks += pending
            pending = ""
        }
        while (sentence.length > limit) {
            val boundary = sentence.lastIndexOf(' ', limit).takeIf { it > 0 } ?: limit
            chunks += sentence.take(boundary).trim()
            sentence = sentence.drop(boundary).trim()
        }
        pending = listOf(pending, sentence).filter(String::isNotBlank).joinToString(" ")
        start = end
        end = sentences.next()
    }
    if (pending.isNotEmpty()) chunks += pending
    return chunks.mapIndexed { index, part ->
        val last = index == chunks.lastIndex
        Passage(part, if (last) 330 else 65, endsParagraph = last)
    }
}

internal val sampleBook = Book(
    "The Lantern at Low Tide",
    "A Folio original",
    listOf(
        Chapter("The Light Across the Water", listOf(
            "The harbor was empty at that hour. A pale strip of moon lay across the water, and the tide, which had been climbing all evening, had finally begun to turn.",
            "Mara stopped at the end of the pier. Across the inlet, in the empty lighthouse, someone had lit a lantern.",
            "“It hasn't burned in years,” said Elias.",
            "She hadn't heard him come down the steps. His coat was wet at the shoulders, and he was holding two cups of tea as though this were an afternoon like any other.",
            "“Then I suppose,” she said, taking the warmer cup, “someone has been waiting a very long time.”",
            "For a while they watched in silence. The lantern didn't blink or swing. It shone steadily through the rain, small and gold, as if the dark around it had simply forgotten how to close.",
        ).flatMap(::narrationPassages)),
        Chapter("A Quiet Crossing", listOf(
            "By morning, the storm had moved inland. The two of them walked to the slipway, where a green boat rocked gently against its line.",
            "Elias handed her the oars. “If anyone asks,” he said, “we went out to check the nets.”",
            "“And if no one asks?”",
            "He looked across the brightening water. “Then we can take our time.”",
        ).flatMap(::narrationPassages)),
    ),
    id = "sample",
    language = "en",
)
