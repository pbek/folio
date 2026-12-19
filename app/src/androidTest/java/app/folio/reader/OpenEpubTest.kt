package app.folio.reader

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class OpenEpubTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun opensEpubFromAndroidOnColdAndWarmLaunches() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val files = mutableListOf<Uri>()
        fun openIntent(title: String): Intent {
            val metadata = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "$title.epub")
                put(MediaStore.Downloads.MIME_TYPE, "application/epub+zip")
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, metadata))
            files += uri
            checkNotNull(resolver.openOutputStream(uri)).use {
                it.write(demoEpub(title, title, "Folio", listOf("Chapter one" to listOf("An open book.")),
                    listOf(title), "#51445F", "#17182C"))
            }
            return Intent(Intent.ACTION_VIEW).setPackage(context.packageName)
                .setDataAndType(uri, "application/epub+zip")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        try {
            val cold = openIntent("Cold EPUB")
            val warm = openIntent("Warm EPUB")
            assertEquals(MainActivity::class.java.name, cold.resolveActivity(context.packageManager)?.className)
            ActivityScenario.launch<MainActivity>(cold).use { activity ->
                compose.waitUntil(timeoutMillis = 15_000) { ListeningRoom.book.value?.title == "Cold EPUB" }
                activity.onActivity { it.startActivity(warm) }
                compose.waitUntil(timeoutMillis = 15_000) { ListeningRoom.book.value?.title == "Warm EPUB" }
            }
        } finally {
            files.forEach { resolver.delete(it, null, null) }
            context.stopService(Intent(context, NarrationService::class.java))
            ListeningRoom.book.value = null
            ListeningRoom.playback.value = Playback()
        }
    }
}
