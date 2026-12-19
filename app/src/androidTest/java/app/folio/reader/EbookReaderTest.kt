package app.folio.reader

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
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
        ListeningRoom.book.value = book
        ListeningRoom.playback.value = initial
        fun openReader(): EbookReaderActivity {
            val monitor = instrumentation.addMonitor(EbookReaderActivity::class.java.name, null, false)
            compose.onNodeWithText("Read ebook").performScrollTo().performClick()
            return checkNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 10_000)) as EbookReaderActivity
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val reader = openReader()
                try {
                    waitForPage(reader, """
                        (() => {
                          const image = document.querySelector('img[alt="Harbor illustration"]');
                          const emphasis = document.querySelector('em');
                          return !!image && image.naturalWidth > 0 &&
                            !!emphasis && getComputedStyle(emphasis).fontStyle === 'italic';
                        })()
                    """.trimIndent())
                    compose.onNodeWithContentDescription("Next page").performClick()
                    waitForPage(reader, "document.body.textContent.includes('A light swept the cliffs.')")
                    compose.waitUntil(timeoutMillis = 10_000) {
                        books.readingLocation(book.id)?.href?.toString()?.endsWith("ch1.xhtml") == true
                    }
                    assertEquals(initial, ListeningRoom.playback.value)
                } finally {
                    instrumentation.runOnMainSync { reader.finish() }
                }
                val reopened = openReader()
                try {
                    waitForPage(reopened, "document.body.textContent.includes('A light swept the cliffs.')")
                    compose.onNodeWithText("Contents").performClick()
                    compose.onNodeWithText("The harbor").performClick()
                    waitForPage(reopened, "document.body.textContent.includes('Boats rested at anchor.')")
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

    private fun waitForPage(activity: EbookReaderActivity, condition: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            runBlocking {
                withContext(Dispatchers.Main) {
                    val navigator = activity.supportFragmentManager.fragments.filterIsInstance<EpubNavigatorFragment>()
                        .firstOrNull()
                    navigator?.evaluateJavascript(condition) == "true"
                }
            }
        }
    }
}
