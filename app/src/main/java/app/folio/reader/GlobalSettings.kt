package app.folio.reader

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import org.readium.r2.navigator.preferences.Theme

/** Portable app-wide preferences, independent of the on-device storage format. */
internal data class GlobalSettings(
    val pronunciations: List<Pronunciation>,
    val favoriteVoiceIds: Set<String>,
    val ebookAppearance: EbookAppearance,
) {
    fun toJson(): String {
        val entries = JSONArray()
        for (entry in pronunciations) {
            entries.put(JSONObject().put("written", entry.written).put("spoken", entry.spoken))
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("pronunciations", entries)
            .put("favoriteVoiceIds", JSONArray(favoriteVoiceIds.sorted()))
            .put("ebookAppearance", JSONObject()
                .put("theme", ebookAppearance.theme.name)
                .put("textSize", ebookAppearance.textSize))
            .toString(2)
            .also { require(it.length <= MAX_CLIPBOARD_LENGTH) { "These settings are too large to copy." } }
    }

    companion object {
        private const val FORMAT = "folio-global-settings"
        private const val VERSION = 1
        private const val MAX_CLIPBOARD_LENGTH = 128 * 1024

        fun fromJson(text: CharSequence): GlobalSettings {
            require(text.length <= MAX_CLIPBOARD_LENGTH) { "The clipboard text is too large to be Folio settings." }
            val json = try {
                val tokens = JSONTokener(text.toString())
                (tokens.nextValue() as? JSONObject)?.takeIf { tokens.nextClean() == '\u0000' }
            } catch (_: JSONException) {
                null
            } catch (_: StackOverflowError) {
                // Android's JSON parser can recurse through deeply nested clipboard text.
                null
            }
            require(json != null && json.opt("format") == FORMAT) { "The clipboard doesn’t contain Folio settings." }
            require(json.opt("version") == VERSION) { "This Folio settings version isn’t supported." }

            val entries = requireNotNull(json.optJSONArray("pronunciations")) { "Missing all-books pronunciations." }
            val pronunciations = List(entries.length()) { index ->
                val entry = entries.optJSONObject(index)
                val written = entry?.opt("written") as? String
                val spoken = entry?.opt("spoken") as? String
                requireNotNull(if (written != null && spoken != null) Pronunciation.parse(written, spoken) else null) {
                    "Pronunciation ${index + 1} isn’t valid."
                }
            }.sortedBy { it.key }
            require(pronunciations.distinctBy { it.key }.size == pronunciations.size) {
                "The settings contain more than one pronunciation for the same word."
            }

            val favorites = requireNotNull(json.optJSONArray("favoriteVoiceIds")) { "Missing favorite narrators." }
            val favoriteVoiceIds = (0 until favorites.length()).map { index ->
                val id = favorites.opt(index) as? String
                require(!id.isNullOrBlank()) { "Favorite narrator ${index + 1} isn’t valid." }
                id
            }.toSet()

            val appearance = json.optJSONObject("ebookAppearance")
            val theme = Theme.entries.firstOrNull { it.name == appearance?.opt("theme") }
            val textSize = appearance?.opt("textSize") as? Int
            require(theme != null && textSize != null && textSize in ebookTextSizes) {
                "The ebook appearance settings aren’t valid."
            }
            return GlobalSettings(pronunciations, favoriteVoiceIds, EbookAppearance(theme, textSize))
        }
    }
}

internal data class SettingsImportOptions(
    val pronunciations: Boolean = true,
    val favoriteNarrators: Boolean = true,
    val ebookAppearance: Boolean = true,
) {
    val hasSelection: Boolean get() = pronunciations || favoriteNarrators || ebookAppearance
}

internal class GlobalSettingsStore(context: Context, private val books: BookStorage) {
    private val pronunciations = PronunciationStore(context)
    private val ebookAppearance = EbookAppearanceStore(context)

    fun load() = GlobalSettings(pronunciations.entries(null), books.favoriteVoiceIds(), ebookAppearance.load())

    fun save(settings: GlobalSettings, options: SettingsImportOptions = SettingsImportOptions()) {
        if (options.favoriteNarrators) books.saveFavoriteVoiceIds(settings.favoriteVoiceIds)
        if (options.ebookAppearance) ebookAppearance.save(settings.ebookAppearance)
        if (options.pronunciations && settings.pronunciations != pronunciations.entries(null)) {
            pronunciations.save(null, settings.pronunciations)
            ListeningRoom.service?.refreshPronunciations(null)
        }
    }
}
