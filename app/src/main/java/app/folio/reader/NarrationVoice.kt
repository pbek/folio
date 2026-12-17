package app.folio.reader

internal data class NarrationVoice(
    val id: String,
    val name: String,
    val language: String,
    val speaker: Int,
    val downloadable: Boolean = false,
) {
    val model get() = if (downloadable) "Supertonic 3" else "Kokoro"
    val cacheKey get() = when {
        id == "kokoro:heart" -> "kokoro-v1.0-heart-wav1"
        downloadable -> "supertonic-3-int8-2026-05-11:$id:wav1"
        else -> "kokoro-v1.0-fp32:$id:$language:wav1"
    }
}

private fun kokoro(language: String, firstSpeaker: Int, names: List<String>) =
    names.mapIndexed { index, name ->
        NarrationVoice("kokoro:${name.lowercase()}", name, language, firstSpeaker + index)
    }

internal val kokoroVoices =
    kokoro("en-US", 0, listOf(
        "Alloy", "Aoede", "Bella", "Heart", "Jessica", "Kore", "Nicole", "Nova", "River", "Sarah", "Sky",
        "Adam", "Echo", "Eric", "Fenrir", "Liam", "Michael", "Onyx", "Puck", "Santa",
    )) + kokoro("en-GB", 20, listOf("Alice", "Emma", "Isabella", "Lily", "Daniel", "Fable", "George", "Lewis"))

private val supertonicLanguages = listOf(
    "ar", "bg", "cs", "da", "de", "el", "en", "es", "et", "fi", "fr", "hi", "hr", "hu", "id",
    "it", "ja", "ko", "lt", "lv", "nl", "pl", "pt", "ro", "ru", "sk", "sl", "sv", "tr", "uk", "vi",
)

internal val narrationVoices = kokoroVoices + supertonicLanguages.flatMap { language ->
    ((1..5).map { "F$it" } + (1..5).map { "M$it" }).mapIndexed { speaker, name ->
        NarrationVoice("supertonic:$language:$name", name, language, speaker, downloadable = true)
    }
}
internal val heartVoice = kokoroVoices[3]
internal fun narrationVoice(id: String?) = narrationVoices.firstOrNull { it.id == id }
