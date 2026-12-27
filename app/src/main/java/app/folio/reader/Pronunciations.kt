package app.folio.reader

import android.content.Context
import androidx.core.content.edit
import java.text.Normalizer
import org.json.JSONObject

private val word = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*(?:['’\-‐‑][\p{L}\p{N}][\p{L}\p{M}\p{N}]*)*""")
private val spokenWords = Regex("${word.pattern}(?: +${word.pattern})*")

internal data class Pronunciation(val written: String, val spoken: String) {
    val key get() = pronunciationKey(written)

    companion object {
        fun parse(written: String, spoken: String): Pronunciation? {
            val entry = Pronunciation(written.trim(), spoken.trim())
            return entry.takeIf {
                it.written.length in 1..80 && word.matches(it.written) &&
                    it.spoken.length in 1..120 && spokenWords.matches(it.spoken)
            }
        }
    }
}

internal fun pronunciationKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFC).lowercase()
        .replace('’', '\'').replace('‐', '-').replace('‑', '-')

internal fun pronunciationRules(global: List<Pronunciation>, book: List<Pronunciation> = emptyList()): Map<String, String> =
    (global + book).associate { it.key to it.spoken }

internal fun spokenText(text: String, rules: Map<String, String>): String =
    if (rules.isEmpty()) text else word.replace(text) { rules[pronunciationKey(it.value)] ?: it.value }

internal class PronunciationStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("pronunciations", Context.MODE_PRIVATE)

    fun entries(bookId: String?): List<Pronunciation> {
        val saved = prefs.getString(bookId ?: "global", null) ?: return emptyList()
        val json = runCatching { JSONObject(saved) }.getOrNull() ?: return emptyList()
        return json.keys().asSequence().mapNotNull { Pronunciation.parse(it, json.optString(it)) }
            .sortedBy { it.key }.toList()
    }

    fun rules(bookId: String): Map<String, String> = pronunciationRules(entries(null), entries(bookId))

    fun save(bookId: String?, entries: List<Pronunciation>) {
        saveSynced(bookId, entries)
        CalibreSync.schedule(context, bookId)
    }

    fun snapshot(bookId: String?): JSONObject = JSONObject().apply {
        for (entry in entries(bookId)) {
            put(entry.key, JSONObject().put("written", entry.written).put("spoken", entry.spoken))
        }
    }

    fun decode(json: JSONObject): List<Pronunciation> = json.keys().asSequence().map { key ->
        val value = json.getJSONObject(key)
        requireNotNull(Pronunciation.parse(value.getString("written"), value.getString("spoken"))?.takeIf { it.key == key }) {
            "A synced pronunciation isn’t valid."
        }
    }.toList()

    fun saveSynced(bookId: String?, entries: List<Pronunciation>) {
        val key = bookId ?: "global"
        prefs.edit {
            if (entries.isEmpty()) {
                remove(key)
            } else {
                val json = JSONObject()
                for (entry in entries) json.put(entry.written, entry.spoken)
                putString(key, json.toString())
            }
        }
        Narrator.invalidateCacheReadout()
    }
}
