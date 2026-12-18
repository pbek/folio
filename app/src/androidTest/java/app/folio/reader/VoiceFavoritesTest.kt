package app.folio.reader

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceFavoritesTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun favoritesSurviveOpeningAnotherBookAndIgnoreItsLanguageFilter() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = "voice-favorites-test-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(preferences, mode)
        }
        val storage = BookStorage(isolated)
        val alloy = kokoroVoices.first()
        val french = narrationVoices.first { it.language == "fr" && it.name == "F1" }
        val book = mutableStateOf(sampleBook)
        fun star(voice: NarrationVoice) = compose.onNodeWithContentDescription("Favorite ${voice.name},", substring = true)

        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {
                    it.setContent {
                        FolioTheme {
                            key(book.value.id) { VoicePicker(book.value, Playback(), storage, close = {}) }
                        }
                    }
                }
                compose.onNodeWithText("Favorites").performClick()
                compose.onNodeWithText("No favorite narrators yet").assertIsDisplayed()
                compose.onNodeWithText("Browse voices").performClick()
                star(alloy).assertIsOff().performClick().assertIsOn()
                assertNull(storage.requestedVoice(sampleBook))

                compose.runOnIdle {
                    BookStorage(isolated).setVoiceFavorite(french, true)
                    book.value = sampleBook.copy(id = "another-book")
                }
                star(alloy).assertIsOn()
                star(french).assertIsOn()
                compose.onNodeWithText("Aoede").assertDoesNotExist()

                star(alloy).performClick()
                star(french).performClick()
                compose.onNodeWithText("No favorite narrators yet").assertIsDisplayed()
                assertEquals(emptySet<String>(), BookStorage(isolated).favoriteVoiceIds())
            }
        } finally {
            context.deleteSharedPreferences(preferences)
        }
    }
}
