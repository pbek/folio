package app.folio.reader

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi

@OptIn(ExperimentalReadiumApi::class)
@RunWith(AndroidJUnit4::class)
class EbookReaderTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun rendersOriginalEpubAndResumesWithoutSeekingAudio() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val books = BookStorage(instrumentation.targetContext)
        val book = runBlocking {
            books.import {
                demoEpub(
                    UUID.randomUUID().toString(), "Illustrated EPUB", "Folio",
                    listOf("The harbor" to listOf("Boats rested at anchor."),
                        "The lighthouse" to listOf("A light swept the cliffs.")),
                    listOf("THE HARBOR"), "#51445F", "#17182C", illustrated = true,
                ).inputStream()
            }
        }
        val initial = Playback(chapter = 1, passageOffsetMs = 1_000)
        books.save(book, BookPosition(chapter = 1, offsetMs = 1_000))
        ListeningRoom.book.value = book
        ListeningRoom.playback.value = initial
        fun openReader(): EbookReaderActivity {
            val monitor = instrumentation.addMonitor(EbookReaderActivity::class.java.name, null, false)
            compose.onNodeWithText("Read ebook").performScrollTo().performClick()
            return checkNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 10_000)) as EbookReaderActivity
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithContentDescription("App menu").performClick()
                compose.onNodeWithText("Pronunciations").performClick()
                compose.onNodeWithText("All books").assertIsSelected()
                compose.onNodeWithText("This book").performClick().assertIsSelected()
                compose.onNodeWithText(book.title).assertExists()
                compose.onNodeWithText("Back").performClick()

                val readAlong = compose.onNodeWithText("Read along").performScrollTo().getUnclippedBoundsInRoot()
                val readEbook = compose.onNodeWithText("Read ebook").getUnclippedBoundsInRoot()
                assertTrue(readAlong.right <= readEbook.left || readEbook.right <= readAlong.left)
                assertTrue(readAlong.top < readEbook.bottom && readEbook.top < readAlong.bottom)

                val reader = openReader()
                try {
                    compose.waitForEbookPage(reader, """
                        (() => {
                          const image = document.querySelector('img[alt="Harbor illustration"]');
                          const emphasis = document.querySelector('em');
                          return !!image && image.naturalWidth > 0 &&
                            !!emphasis && getComputedStyle(emphasis).fontStyle === 'italic';
                        })()
                    """.trimIndent())
                    compose.onNodeWithContentDescription("Next page").performClick()
                    compose.waitForEbookPage(reader, "document.body.textContent.includes('A light swept the cliffs.')")
                    compose.waitUntil(timeoutMillis = 10_000) {
                        books.readingLocation(book.id)?.href?.toString()?.endsWith("ch1.xhtml") == true
                    }
                    assertEquals(initial, ListeningRoom.playback.value)
                } finally {
                    instrumentation.runOnMainSync { reader.finish() }
                }
                val reopened = openReader()
                try {
                    compose.waitForEbookPage(reopened, "document.body.textContent.includes('A light swept the cliffs.')")
                    compose.onNodeWithText("Contents").performClick()
                    compose.onNodeWithText("The harbor").performClick()
                    compose.waitForEbookPage(reopened, "document.body.textContent.includes('Boats rested at anchor.')")
                    compose.onNodeWithContentDescription("Jump to listening position").performClick()
                    compose.waitForEbookPage(reopened, "document.body.textContent.includes('A light swept the cliffs.')")
                    assertEquals(initial, ListeningRoom.playback.value)
                } finally {
                    instrumentation.runOnMainSync { reopened.finish() }
                }
            }
        } finally {
            ListeningRoom.book.value = null
            ListeningRoom.playback.value = Playback()
        }
    }

    @Test fun jumpsToTheSavedPassageInTheFormattedPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val books = BookStorage(context)
        val repeated = "A light swept the cliffs."
        val book = runBlocking {
            books.import {
                demoEpub(
                    UUID.randomUUID().toString(), "The cliff path", "Folio",
                    listOf("Front matter" to emptyList(), "The lighthouse" to (
                        listOf(repeated) + List(70) {
                            "Waves broke below the path as the keeper made his way toward the tower."
                        } + repeated
                    )),
                    listOf("THE CLIFF PATH"), "#51445F", "#17182C",
                ).inputStream()
            }
        }
        val saved = BookPosition(chapter = 0, passage = 71, offsetMs = 1_000)
        books.save(book, saved)
        val intent = Intent(context, EbookReaderActivity::class.java).putExtra("bookId", book.id)
        ActivityScenario.launch<EbookReaderActivity>(intent).use { scenario ->
            lateinit var reader: EbookReaderActivity
            scenario.onActivity { reader = it }
            compose.waitForEbookPage(reader, "document.title === 'Front matter'")
            compose.onNodeWithContentDescription("Jump to listening position").performClick()
            compose.waitForEbookPage(reader, """
                (() => {
                    const target = document.querySelectorAll('p')[71];
                    if (!target) return false;
                    const bounds = target.getBoundingClientRect();
                    return bounds.left < innerWidth && bounds.right > 0 &&
                        bounds.top < innerHeight && bounds.bottom > 0;
                })()
            """.trimIndent())
            assertEquals(saved, books.savedPosition(book.id))
        }
    }

    @Test fun fullScreenExpandsThePageAndBackRestoresTheReader() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val books = BookStorage(context)
        val book = runBlocking {
            books.import {
                demoEpub(
                    UUID.randomUUID().toString(), "Full screen EPUB", "Folio",
                    listOf("The shore" to listOf("The tide came in just before dawn.")),
                    listOf("THE SHORE"), "#51445F", "#17182C",
                ).inputStream()
            }
        }
        val intent = Intent(context, EbookReaderActivity::class.java).putExtra("bookId", book.id)
        ActivityScenario.launch<EbookReaderActivity>(intent).use { scenario ->
            lateinit var reader: EbookReaderActivity
            lateinit var originalPages: View
            var originalHeight = 0
            scenario.onActivity { reader = it }
            val textIsVisible = "document.body.textContent.includes('The tide came in just before dawn.')"
            compose.waitForEbookPage(reader, textIsVisible)
            scenario.onActivity {
                originalPages = it.findViewById(R.id.ebook_pages)
                originalHeight = originalPages.height
            }
            compose.onNodeWithContentDescription("Full screen").performClick()
            compose.onNodeWithText("Contents").assertDoesNotExist()
            compose.waitUntil(timeoutMillis = 10_000) {
                var expanded = false
                scenario.onActivity {
                    val insets = ViewCompat.getRootWindowInsets(it.window.decorView)
                    expanded = originalPages.height > originalHeight &&
                        insets?.isVisible(WindowInsetsCompat.Type.statusBars()) == false &&
                        insets.isVisible(WindowInsetsCompat.Type.navigationBars()) == false
                }
                expanded
            }
            compose.waitForEbookPage(reader, textIsVisible)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithContentDescription("Full screen").assertExists()
            compose.waitForEbookPage(reader, textIsVisible)
        }
    }

    @Test fun ebookAndListeningBookmarksAreAvailableInBothReaders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val books = BookStorage(context)
        val book = runBlocking {
            books.import {
                demoEpub(
                    UUID.randomUUID().toString(), "Two shores", "Folio",
                    listOf("The harbor" to listOf("Boats rested at anchor."),
                        "The lighthouse" to listOf("A light swept the cliffs.")),
                    listOf("TWO SHORES"), "#51445F", "#17182C",
                ).inputStream()
            }
        }
        val listeningNote = "At anchor"
        val readingNote = "Watch for the lighthouse"
        books.addBookmark(book, BookBookmark(BookPosition(), heartVoice.id, 1, listeningNote))
        val intent = Intent(context, EbookReaderActivity::class.java).putExtra("bookId", book.id)
        fun withReader(block: (EbookReaderActivity) -> Unit) {
            ActivityScenario.launch<EbookReaderActivity>(intent).use { scenario ->
                lateinit var reader: EbookReaderActivity
                scenario.onActivity { reader = it }
                block(reader)
            }
        }
        val firstPage = "document.body.textContent.includes('Boats rested at anchor.')"
        val secondPage = "document.body.textContent.includes('A light swept the cliffs.')"
        withReader { reader ->
            compose.waitForEbookPage(reader, firstPage)
            compose.onNodeWithContentDescription("Next page").performClick()
            compose.waitForEbookPage(reader, secondPage)
            compose.onNodeWithContentDescription("Bookmarks").performClick()
            compose.onNodeWithText(listeningNote).assertExists()
            compose.onNodeWithText("Add bookmark").performClick()
            compose.onNodeWithText("Note (optional)").performTextInput(readingNote)
            compose.onNodeWithText("Save bookmark").performClick()
            compose.onNodeWithText(readingNote).assertExists()
            compose.waitUntil(timeoutMillis = 10_000) {
                books.readingLocation(book.id)?.href?.toString()?.endsWith("ch1.xhtml") == true
            }
        }
        withReader { reader ->
            compose.waitForEbookPage(reader, secondPage)
            compose.onNodeWithContentDescription("Bookmarks").performClick()
            compose.onNodeWithText(listeningNote).performClick()
            compose.waitForEbookPage(reader, firstPage)
            compose.onNodeWithContentDescription("Bookmarks").performClick()
            compose.onNodeWithText(readingNote).performClick()
            compose.waitForEbookPage(reader, secondPage)
            assertEquals(null, books.savedPosition(book.id))
        }
        ListeningRoom.book.value = book
        ListeningRoom.playback.value = Playback()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.onNodeWithText("Read along").performScrollTo().performClick()
                compose.onNodeWithText("Bookmarks").performClick()
                compose.onNodeWithText(readingNote).performClick()
                compose.waitUntil(timeoutMillis = 10_000) {
                    books.savedPosition(book.id)?.chapter == 1
                }
            }
        } finally {
            context.stopService(Intent(context, NarrationService::class.java))
            compose.waitUntil(timeoutMillis = 5_000) { ListeningRoom.service == null }
            ListeningRoom.book.value = null
            ListeningRoom.playback.value = Playback()
        }
    }

    @Test fun restoresRtlPageMarginsAfterRotatingInFullScreen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val books = BookStorage(context)
        val firstChapter = "في الصباح."
        val text = "استيقظت المدينة على ضوء الصباح. كان النهر هادئًا والمراكب تنتظر عند الشاطئ."
        val book = runBlocking {
            books.import {
                demoEpub(
                    UUID.randomUUID().toString(), "رحلة", "Folio",
                    listOf("البداية" to listOf(firstChapter), "المكتبة" to List(3) { text }),
                    listOf("Folio"), "#51445F", "#17182C", rightToLeft = true,
                ).inputStream()
            }
        }
        val intent = Intent(context, EbookReaderActivity::class.java).putExtra("bookId", book.id)
        ActivityScenario.launch<EbookReaderActivity>(intent).use { scenario ->
            lateinit var reader: EbookReaderActivity
            fun rotate(request: Int, orientation: Int) {
                scenario.onActivity { it.requestedOrientation = request }
                compose.waitUntil(timeoutMillis = 15_000) {
                    var rotated = false
                    scenario.onActivity {
                        reader = it
                        rotated = it.resources.configuration.orientation == orientation
                    }
                    rotated
                }
            }

            rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
            compose.waitForEbookPage(reader, "document.querySelector('p')?.textContent === '$firstChapter'")
            compose.onNodeWithText("Contents").performClick()
            compose.onNodeWithText("المكتبة").performClick()
            val pageHasMargins = """
                (() => {
                    const paragraph = document.querySelector('p');
                    if (paragraph?.textContent !== '$text' || getComputedStyle(paragraph).direction !== 'rtl') return false;
                    const bounds = paragraph.getBoundingClientRect();
                    return bounds.left >= 12 && bounds.right <= innerWidth - 12;
                })()
            """.trimIndent()
            compose.waitForEbookPage(reader, pageHasMargins)
            compose.waitUntil(timeoutMillis = 10_000) {
                books.readingLocation(book.id)?.href?.toString()?.endsWith("ch1.xhtml") == true
            }
            compose.onNodeWithContentDescription("Full screen").performClick()
            rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
            compose.waitForEbookPage(reader, "document.querySelector('p')?.textContent === '$text'")
            rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
            compose.waitForEbookPage(reader, "document.querySelector('p')?.textContent === '$text'")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithContentDescription("Full screen").assertExists()
            compose.waitForEbookPage(reader, pageHasMargins)
        }
    }
}

@OptIn(ExperimentalReadiumApi::class)
internal fun ComposeTestRule.waitForEbookPage(activity: EbookReaderActivity, condition: String) {
    waitUntil(timeoutMillis = 15_000) {
        runBlocking {
            withContext(Dispatchers.Main) {
                val navigator = activity.supportFragmentManager.fragments.filterIsInstance<EpubNavigatorFragment>()
                    .firstOrNull()
                navigator?.evaluateJavascript(condition) == "true"
            }
        }
    }
}
