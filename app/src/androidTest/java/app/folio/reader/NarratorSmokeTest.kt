package app.folio.reader

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NarratorSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun previewsAndSwitchesNarrators() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(context.packageName.endsWith(".screenshots"))
        val storage = BookStorage(context)
        storage.select(sampleBook)
        storage.requestVoice(sampleBook, heartVoice)
        ActivityScenario.launch(MainActivity::class.java).use {
            val narrator = compose.onNodeWithText("Narrator: Heart")
            waitFor("Narrator: Heart")
            narrator.performScrollTo().performClick()
            waitFor("Choose narrator")
            compose.onAllNodesWithText("Preview")[0].performClick()
            waitFor("Stop preview")
            compose.onNodeWithText("Stop preview").performClick()
            assertEquals(heartVoice, storage.voice(sampleBook))
            compose.onAllNodesWithText("Use voice")[0].performClick()
            waitFor("Selected")
            assertEquals("kokoro:alloy", storage.voice(sampleBook).id)

            if (InstrumentationRegistry.getArguments().getString("downloadModel") == "true") {
                compose.onNodeWithText("Supertonic 3").performClick()
                if (ModelDownloads.isInstalled(context)) {
                    compose.onAllNodesWithText("Use voice")[0].performClick()
                } else {
                    compose.onAllNodesWithText("Download & use")[0].performClick()
                    compose.onNodeWithText("Allow mobile data").performClick()
                    compose.onNodeWithText("Agree and download").performClick()
                    waitFor("Supertonic 3 installed", timeout = 180_000)
                }
                waitFor("Selected")
                assertEquals("supertonic:en:F1", storage.voice(sampleBook).id)
                compose.onNodeWithText("Preview this passage").performClick()
                compose.onAllNodesWithText("Preview")[0].performClick()
                waitFor("Stop preview")
                compose.onNodeWithText("Back").performClick()
                waitFor("Narrator: F1")
                compose.onNodeWithContentDescription("Play narration").performScrollTo().performClick()
                compose.waitUntil(timeoutMillis = 60_000) { ListeningRoom.playback.value.playing }
                compose.onNodeWithContentDescription("Pause narration").performClick()
            }
        }
    }

    private fun waitFor(text: String, timeout: Long = 15_000) = compose.waitUntil(timeoutMillis = timeout) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
}
