package app.folio.reader

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.shared.util.http.HttpTry

@OptIn(ExperimentalReadiumApi::class)
class EbookReaderActivity : FragmentActivity() {
    private val books by lazy { BookStorage(applicationContext) }
    private val preferences by lazy { getSharedPreferences("ebookReader", MODE_PRIVATE) }
    private var publication by mutableStateOf<Publication?>(null)
    private var navigator by mutableStateOf<EpubNavigatorFragment?>(null)
    private var error by mutableStateOf<String?>(null)
    private var externalLink by mutableStateOf<Uri?>(null)
    private var appearance by mutableStateOf(EbookAppearance())
    private var jumpingToListening by mutableStateOf(false)
    private val notices = SnackbarHostState()
    private var fullScreen by mutableStateOf(false)
    private var showFullScreenExit by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // A restored Fragment cannot render until its publication is reopened from disk.
        supportFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        super.onCreate(savedInstanceState)
        supportFragmentManager.findFragmentByTag(PAGES_TAG)?.let { stale ->
            supportFragmentManager.commitNow { remove(stale) }
        }
        val bookId = intent.getStringExtra(BOOK_ID)
        if (bookId == null) {
            finish()
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (savedInstanceState?.getBoolean(FULL_SCREEN) == true) updateFullScreen(true)
        appearance = EbookAppearance(
            theme = Theme.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: Theme.SEPIA,
            textSize = preferences.getInt("textSize", 100).coerceIn(80, 200),
        )
        val fallbackTitle = intent.getStringExtra(BOOK_TITLE) ?: "Read ebook"
        setContent {
            FolioTheme {
                val opened = publication
                val pages = navigator
                val locator = pages?.currentLocator?.collectAsState()?.value
                val listeningBook by ListeningRoom.book.collectAsState()
                val canJumpToListening = listeningBook?.id == bookId || books.savedPosition(bookId) != null
                val accessibility = LocalAccessibilityManager.current
                BackHandler(enabled = fullScreen) { updateFullScreen(false) }
                LaunchedEffect(showFullScreenExit, opened) {
                    if (showFullScreenExit && opened?.metadata?.layout != Layout.FIXED) {
                        delay(accessibility?.calculateRecommendedTimeoutMillis(3_000, containsControls = true) ?: 3_000)
                        showFullScreenExit = false
                    }
                }
                EbookReaderScreen(
                    title = opened?.metadata?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                    contents = opened?.let { it.tableOfContents.ifEmpty { it.readingOrder } }.orEmpty(),
                    locator = locator,
                    ready = pages != null,
                    appearance = appearance,
                    error = error,
                    externalLink = externalLink,
                    close = ::finish,
                    previous = { pages?.goBackward(animated = true) },
                    next = { pages?.goForward(animated = true) },
                    jump = { pages?.go(it) },
                    jumpToListening = if (canJumpToListening) {
                        { jumpToListening(bookId) }
                    } else null,
                    jumpingToListening = jumpingToListening,
                    notices = notices,
                    fullScreen = fullScreen,
                    showFullScreenExit = showFullScreenExit,
                    enterFullScreen = { updateFullScreen(true) },
                    exitFullScreen = { updateFullScreen(false) },
                    setAppearance = ::updateAppearance,
                    dismissLink = { externalLink = null },
                    openLink = ::openExternalLink,
                ) {
                    if (opened != null && error == null) {
                        val container = remember { FragmentContainerView(this).apply { id = R.id.ebook_pages } }
                        AndroidView(factory = { container }, modifier = Modifier.fillMaxSize())
                        LaunchedEffect(opened, container) {
                            lifecycle.withResumed { showPages(opened, bookId, container) }
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            var opened: Publication? = null
            try {
                withContext(Dispatchers.IO) {
                    opened = openEpubPublication(applicationContext, books.savedEpub(bookId), OfflineEpubClient)
                }
                val book = checkNotNull(opened)
                check(!book.isRestricted && book.readingOrder.isNotEmpty())
                publication = book
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                reportOpenFailure(failure)
            } finally {
                if (publication !== opened) opened?.close()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(FULL_SCREEN, fullScreen)
        super.onSaveInstanceState(outState)
    }

    private fun updateFullScreen(enabled: Boolean) {
        fullScreen = enabled
        showFullScreenExit = enabled
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = if (enabled) {
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        }
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun jumpToListening(bookId: String) {
        val book = publication ?: return
        val pages = navigator ?: return
        if (jumpingToListening) return
        val listeningBook = ListeningRoom.book.value?.takeIf { it.id == bookId }
        val position = ListeningRoom.service?.listeningPosition(bookId) ?: books.savedPosition(bookId)
            ?: BookPosition().takeIf { listeningBook != null } ?: return
        val chapter = listeningBook?.chapters?.getOrNull(position.chapter)
        jumpingToListening = true
        lifecycleScope.launch {
            val jumped = try {
                val target = withContext(Dispatchers.IO) { book.listeningLocation(position, chapter?.source) }
                target != null && lifecycle.withResumed { pages.go(target) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Folio", "Could not locate narration in saved EPUB", failure)
                false
            } finally {
                jumpingToListening = false
            }
            if (!jumped) notices.showSnackbar("Couldn’t find the listening position in this ebook.")
        }
    }

    private fun showPages(book: Publication, bookId: String, container: FragmentContainerView) {
        if (navigator != null) return
        try {
            val factory = EpubNavigatorFactory(book).createFragmentFactory(
                initialLocator = books.readingLocation(bookId),
                initialPreferences = appearance.toPreferences(),
                configuration = EpubNavigatorFragment.Configuration(shouldApplyInsetsPadding = false),
                listener = object : EpubNavigatorFragment.Listener {
                    override fun onExternalLinkActivated(url: AbsoluteUrl) {
                        val uri = Uri.parse(url.toString())
                        if (uri.scheme == "https" || uri.scheme == "http") externalLink = uri
                    }
                },
            )
            val pages = factory.instantiate(classLoader, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment
            supportFragmentManager.commitNow { add(container, pages, PAGES_TAG) }
            pages.addInputListener(object : InputListener {
                override fun onTap(event: TapEvent): Boolean {
                    val width = pages.publicationView.width
                    if (!fullScreen || event.point.x !in (width * .3f)..(width * .7f)) return false
                    showFullScreenExit = !showFullScreenExit
                    return true
                }
            })
            pages.addInputListener(DirectionalNavigationAdapter(pages, animatedTransition = true))
            navigator = pages
            lifecycleScope.launch {
                pages.currentLocator.collect { books.saveReadingLocation(bookId, it) }
            }
        } catch (failure: Exception) {
            reportOpenFailure(failure)
        }
    }

    private fun reportOpenFailure(failure: Exception) {
        Log.w("Folio", "Could not render saved EPUB", failure)
        error = "Folio couldn’t display this EPUB. Try importing the original file again."
    }

    private fun updateAppearance(value: EbookAppearance) {
        appearance = value
        preferences.edit().putString("theme", value.theme.name).putInt("textSize", value.textSize).apply()
        navigator?.submitPreferences(value.toPreferences())
    }

    private fun openExternalLink() {
        val uri = externalLink ?: return
        externalLink = null
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "No browser is available to open this link.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        try {
            super.onDestroy()
        } finally {
            publication?.close()
        }
    }

    companion object {
        private const val BOOK_ID = "bookId"
        private const val BOOK_TITLE = "title"
        private const val PAGES_TAG = "ebookPages"
        private const val FULL_SCREEN = "fullScreen"

        internal fun open(context: Context, bookId: String, title: String) {
            context.startActivity(Intent(context, EbookReaderActivity::class.java)
                .putExtra(BOOK_ID, bookId)
                .putExtra(BOOK_TITLE, title))
        }
    }
}

internal data class EbookAppearance(val theme: Theme = Theme.SEPIA, val textSize: Int = 100) {
    @OptIn(ExperimentalReadiumApi::class)
    fun toPreferences() = EpubPreferences(theme = theme, fontSize = textSize / 100.0, scroll = false)
}

private object OfflineEpubClient : HttpClient {
    override suspend fun stream(request: HttpRequest): HttpTry<HttpStreamResponse> =
        Try.failure(HttpError.IO(IOException("Remote EPUB resources are unavailable in the offline reader.")))
}
