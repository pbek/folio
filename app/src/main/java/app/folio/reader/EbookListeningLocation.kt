package app.folio.reader

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

internal suspend fun Publication.listeningLocation(position: BookPosition, source: Link?): Locator? {
    var chapter = if (source == null) position.chapter else 0
    for (link in source?.let(::listOf) ?: readingOrder) {
        currentCoroutineContext().ensureActive()
        val body = narrationBody(link) ?: continue
        val ignored = body.ignoredNarrationElements()
        // Readium renders the original markup, including the siblings skipped during narration.
        val originalIndices = ignored.mapNotNull { it.parent() }.distinct().flatMap { parent ->
            parent.children().mapIndexed { index, child -> child to index + 1 }
        }.toMap()
        ignored.remove()
        val paragraphs = body.narrationParagraphs().map { paragraph ->
            paragraph to narrationPassages(paragraph.text())
        }
        val passageCount = paragraphs.sumOf { it.second.size }
        if (passageCount == 0) continue
        if (chapter > 0) {
            chapter--
            continue
        }

        val section = locatorFromLink(link) ?: return null
        val target = position.passage.coerceIn(0, passageCount - 1)
        var index = target
        for ((paragraph, passages) in paragraphs) {
            if (index >= passages.size) {
                index -= passages.size
                continue
            }
            val path = generateSequence(paragraph) { it.parent() }
                .takeWhile { it !== body }
                .map { ":nth-child(${originalIndices[it] ?: (it.elementSiblingIndex() + 1)})" }
                .toList().asReversed()
            val selector = (listOf("body") + path).joinToString(" > ")
            val text = normalizeNarrationText(paragraph.text())
            var start = 0
            for (passage in passages.take(index)) {
                val found = text.indexOf(passage.text, start)
                if (found >= 0) start = found + passage.text.length
            }
            val quote = passages[index].text.ifEmpty { text }
            val offset = text.indexOf(quote, start)
            return section.copy(
                locations = section.locations.copy(
                    fragments = listOfNotNull(paragraph.id().takeIf { it.isNotEmpty() }),
                    progression = target.toDouble() / passageCount,
                    otherLocations = mapOf("cssSelector" to selector),
                ),
                text = Locator.Text(
                    before = if (offset > 0) text.substring((offset - 80).coerceAtLeast(0), offset) else null,
                    highlight = quote,
                    after = if (offset >= 0) text.drop(offset + quote.length).take(80).ifEmpty { null } else null,
                ),
            )
        }
    }
    return null
}
