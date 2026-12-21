package app.folio.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.preferences.Theme

@RunWith(AndroidJUnit4::class)
class SettingsTransferTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun copiesAndRestoresGlobalSettingsAfterConfirmation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "settings-transfer-${UUID.randomUUID()}"
        val isolated = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                context.getSharedPreferences("$prefix-$name", mode)
        }
        val books = BookStorage(isolated)
        val settings = GlobalSettingsStore(isolated, books)
        val perBook = PronunciationStore(isolated)
        val local = GlobalSettings(listOf(Pronunciation("Siobhan", "shi vawn")), setOf(heartVoice.id), EbookAppearance())
        val incoming = GlobalSettings(
            listOf(Pronunciation("Niamh", "neev")),
            setOf(kokoroVoices.first().id),
            EbookAppearance(Theme.DARK, 140),
        )
        val bookPronunciations = listOf(Pronunciation("Niamh", "nee uv"))
        val position = BookPosition(passage = 1, offsetMs = 1234)
        settings.save(local)
        perBook.save(sampleBook.id, bookPronunciations)
        books.save(sampleBook, position)

        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        FolioTheme {
                            CompositionLocalProvider(LocalContext provides isolated) {
                                SettingsTransferDialog(books, close = {})
                            }
                        }
                    }
                }
                fun click(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
                fun setClipboard(text: String) = scenario.onActivity {
                    it.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Folio settings test", text))
                }

                click("Copy settings")
                scenario.onActivity {
                    val text = it.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
                    assertEquals(local, GlobalSettings.fromJson(text))
                }

                setClipboard(incoming.toJson().replace("\"neev\"", "\"invalid!\""))
                click("Paste settings")
                compose.onNodeWithText("Pronunciation 1 isn’t valid.").assertExists()
                assertEquals(local, settings.load())

                setClipboard(incoming.toJson())
                click("Paste settings")
                click("All-books pronunciations")
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(local, settings.load())

                click("Paste settings")
                click("All-books pronunciations")
                click("Favorite narrators")
                click("Ebook appearance")
                compose.onNodeWithText("Import").assertIsNotEnabled()
                click("Ebook appearance")
                compose.onNodeWithText("Import").performClick()
                compose.onNodeWithText("Imported Folio settings.").assertExists()
                assertEquals(local.copy(ebookAppearance = incoming.ebookAppearance), settings.load())

                click("Paste settings")
                compose.onNodeWithText("Import").performClick()
                compose.onNodeWithText("Imported Folio settings.").assertExists()
                assertEquals(incoming, settings.load())
                assertEquals(bookPronunciations, perBook.entries(sampleBook.id))
                assertEquals(position, books.position(sampleBook))
            }
        } finally {
            for (name in listOf("books", "pronunciations", "ebookReader")) {
                context.deleteSharedPreferences("$prefix-$name")
            }
        }
    }
}
