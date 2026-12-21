package app.folio.reader

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.view.View
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.captureToBitmap
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.platform.io.PlatformTestStorageRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolioScreenshotTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun captureStoreScreenshots() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName.endsWith(".screenshots"))
        val storage = BookStorage(context)
        val book = runBlocking { seedScreenshotLibrary(storage) }
        assertNotNull("The player demo should use an EPUB cover", book.cover)
        storage.select(book)
        val position = BookPosition(chapter = 0, passage = 1, offsetMs = 2_400)
        storage.save(book, position)
        ListeningRoom.book.value = book
        val demoPlayback = Playback(chapter = 0, passage = 1, canSkipBack = true, canSkipForward = true,
            passageProgress = .4f)
        ListeningRoom.playback.value = demoPlayback
        try {
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                activity.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                waitFor(book.title)
                compose.onNodeWithText("Read along").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("Read ebook").assertIsDisplayed()
                capture("1.png")

                compose.onNodeWithText("Read along").performClick()
                waitFor("Follow audio")
                compose.onNode(hasText(book.chapters[0].passages[1].text, substring = true)).assertIsDisplayed()
                capture("2.png")

                // Follow playback into a different chapter without leaving the reader.
                compose.runOnIdle { ListeningRoom.playback.value = demoPlayback.copy(chapter = 1, passage = 0) }
                waitFor(book.chapters[1].title)
                compose.onNodeWithText("Follow audio").performClick()
                compose.runOnIdle { ListeningRoom.playback.value = demoPlayback }
                compose.onNodeWithText(book.chapters[1].title).assertIsDisplayed()
                compose.onNodeWithText("Follow audio").performClick()
                waitFor(book.chapters[0].title)
                compose.onNodeWithText("Player").performClick()

                compose.onNodeWithText("Library").performClick()
                waitFor("A Map of Small Hours")
                capture("4.png")

                compose.onNodeWithText("Add books").performClick()
                waitFor("Calibre-Web")
                capture("5.png")
            }

            val intent = Intent(context, EbookReaderActivity::class.java).putExtra("bookId", book.id)
            ActivityScenario.launch<EbookReaderActivity>(intent).use { scenario ->
                lateinit var reader: EbookReaderActivity
                scenario.onActivity {
                    reader = it
                    reader.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                val pageHasText = "document.body.textContent.includes('Mara stopped at the end of the pier.')"
                compose.waitForEbookPage(reader, pageHasText)
                var framedPageHeight = 0
                scenario.onActivity { framedPageHeight = it.findViewById<View>(R.id.ebook_pages).height }
                compose.onNodeWithContentDescription("Full screen").performClick()
                compose.onNodeWithText("Contents").assertDoesNotExist()
                compose.waitUntil(timeoutMillis = 10_000) {
                    var pageExpanded = false
                    scenario.onActivity {
                        val insets = ViewCompat.getRootWindowInsets(it.window.decorView)
                        pageExpanded = it.hasWindowFocus() &&
                            it.findViewById<View>(R.id.ebook_pages).height > framedPageHeight &&
                            insets?.isVisible(WindowInsetsCompat.Type.statusBars()) == false &&
                            !insets.isVisible(WindowInsetsCompat.Type.navigationBars())
                    }
                    pageExpanded
                }
                compose.waitForEbookPage(reader, pageHasText)
                compose.waitUntil(timeoutMillis = 10_000) {
                    compose.onAllNodesWithContentDescription("Exit full screen").fetchSemanticsNodes().isEmpty()
                }
                capture("3.png")
            }
        } finally {
            ListeningRoom.book.value = null
            ListeningRoom.playback.value = Playback()
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(timeoutMillis = 15_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        onView(isRoot()).perform(captureToBitmap { bitmap ->
            PlatformTestStorageRegistry.getInstance().openOutputFile("folio/$name").use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        })
    }
}
