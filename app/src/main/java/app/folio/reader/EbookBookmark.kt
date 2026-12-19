package app.folio.reader

import org.readium.r2.shared.publication.Locator

internal data class EbookBookmark(val id: String, val locator: Locator, val note: String, val createdAt: Long)

internal sealed interface BookmarkTarget {
    data class Listening(val bookmark: BookBookmark) : BookmarkTarget
    data class Reading(val locator: Locator) : BookmarkTarget
}

internal data class SharedBookmark(
    val id: String,
    val target: BookmarkTarget,
    val note: String,
    val createdAt: Long,
)
