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
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Locator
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
    private val appearanceStore by lazy { EbookAppearanceStore(this) }
    private var publication by mutableStateOf<Publication?>(null)
    private var navigator by mutableStateOf<EpubNavigatorFragment?>(null)
    private var error by mutableStateOf<String?>(null)
    private var externalLink by mutableStateOf<Uri?>(null)
    private var appearance by mutableStateOf(EbookAppearance())
    private var jumpingToListening by mutableStateOf(false)
    private val notices = SnackbarHostState()
    private var fullScreen by mutableStateOf(false)
    private var showFullScreenExit by mutableStateOf(false)
    private var requestedLocation: Locator? = null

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
        val savedLocation = if (savedInstanceState == null) intent.getStringExtra(OPEN_BOOKMARK)
        else savedInstanceState.getString(OPEN_BOOKMARK)
        requestedLocation = savedLocation?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (savedInstanceState?.getBoolean(FULL_SCREEN) == true) updateFullScreen(true)
        appearance = appearanceStore.load()
        val fallbackTitle = intent.getStringExtra(BOOK_TITLE) ?: "Read ebook"
        setContent {
            FolioTheme {
                val opened = publication
                val pages = navigator
                val locator = pages?.currentLocator?.collectAsState()?.value
                val title = opened?.metadata?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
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
                    title = title,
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
                    bookmarks = { dismiss ->
                        EbookBookmarks(bookId, title, listeningBook?.takeIf { it.id == bookId }, dismiss)
                    },
                ) {
                    if (opened != null && error == null) {
                        val container = remember { FragmentContainerView(this).apply { id = R.id.ebook_pages } }
                        AndroidView(factory = { container }, modifier = Modifier.fillMaxSize())
                        LaunchedEffect(opened, container, fullScreen) {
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
        (navigator?.currentLocator?.value ?: requestedLocation)?.let {
            outState.putString(OPEN_BOOKMARK, it.toJSON().toString())
        }
        super.onSaveInstanceState(outState)
    }

    @Composable
    private fun EbookBookmarks(bookId: String, title: String, active: Book?, dismiss: () -> Unit) {
        var book by remember(bookId) { mutableStateOf(active) }
        var loading by remember(bookId) { mutableStateOf(active == null && books.hasListeningBookmarks(bookId)) }
        LaunchedEffect(bookId) {
            if (loading) {
                try {
                    book = books.openSaved(bookId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w("Folio", "Could not load listening bookmarks for the ebook", failure)
                    lifecycleScope.launch { notices.showSnackbar("Couldn’t load the listening bookmarks for this ebook.") }
                } finally {
                    loading = false
                }
            }
        }
        if (loading) {
            FolioDialog(
                onDismiss = dismiss,
                title = "Bookmarks",
                icon = FolioIcon.Bookmark,
                text = { FolioNotice("Loading bookmarks…") },
                confirmButton = {},
            )
        } else {
            SharedBookmarkDialog(
                id = bookId,
                title = title,
                book = book,
                books = books,
                emptyMessage = "Save your reading position to come back to it later.",
                capture = { captureReadingBookmark()?.let { BookmarkTarget.Reading(it) } },
                onDismiss = dismiss,
                onOpen = { openBookmark(it, book) },
            )
        }
    }

    private suspend fun captureReadingBookmark(): Locator? {
        val pages = navigator ?: return null
        val position = pages.currentLocator.value
        val anchor = try {
            pages.firstVisibleElementLocator()?.takeIf { it.href == position.href }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("Folio", "Could not anchor the ebook bookmark to the visible text", failure)
            null
        } ?: return position
        return position.copy(
            locations = position.locations.copy(otherLocations = position.locations.otherLocations + anchor.locations.otherLocations),
            text = anchor.text.takeIf { it.highlight.orEmpty().length in 1..500 } ?: position.text,
        )
    }

    private suspend fun openBookmark(bookmark: SharedBookmark, book: Book?) {
        val pages = navigator ?: return
        val jumped = try {
            val target = when (val destination = bookmark.target) {
                is BookmarkTarget.Reading -> destination.locator
                is BookmarkTarget.Listening -> {
                    val opened = publication ?: return
                    listeningLocator(opened, destination.bookmark.position, book)
                }
            }
            target != null && lifecycle.withResumed { pages.go(target) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("Folio", "Could not open the ebook bookmark", failure)
            false
        }
        if (!jumped) {
            lifecycleScope.launch { notices.showSnackbar("Couldn’t find this bookmark in the ebook.") }
        }
    }

    private suspend fun listeningLocator(book: Publication, position: BookPosition, listeningBook: Book?): Locator? =
        withContext(Dispatchers.IO) {
            val source = listeningBook?.chapters?.getOrNull(position.chapter)?.source
            book.listeningLocation(position, source)
        }

    private fun updateFullScreen(enabled: Boolean) {
        val pages = navigator
        if (fullScreen && !enabled && pages != null && publication?.metadata?.layout != Layout.FIXED) {
            val settings = pages.settings.value
            if (settings.readingProgression == ReadingProgression.RTL && !settings.scroll) {
                // Readium can retain the full-screen column width when a paginated RTL page shrinks.
                // Remount it in the framed reader at the same reading position.
                requestedLocation = pages.currentLocator.value
                supportFragmentManager.commitNow { remove(pages) }
                navigator = null
            }
        }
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
        jumpingToListening = true
        lifecycleScope.launch {
            val jumped = try {
                val target = listeningLocator(book, position, listeningBook)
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
                initialLocator = requestedLocation ?: books.readingLocation(bookId),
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
            requestedLocation = null
            pages.lifecycleScope.launch {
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
        appearanceStore.save(value)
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
        private const val OPEN_BOOKMARK = "ebookBookmark"

        internal fun open(context: Context, bookId: String, title: String, locator: Locator? = null) {
            context.startActivity(Intent(context, EbookReaderActivity::class.java)
                .putExtra(BOOK_ID, bookId)
                .putExtra(BOOK_TITLE, title)
                .putExtra(OPEN_BOOKMARK, locator?.toJSON()?.toString()))
        }
    }
}

internal data class EbookAppearance(val theme: Theme = Theme.SEPIA, val textSize: Int = 100) {
    @OptIn(ExperimentalReadiumApi::class)
    fun toPreferences() = EpubPreferences(theme = theme, fontSize = textSize / 100.0, scroll = false)
}

internal val ebookTextSizes = 80..200

internal class EbookAppearanceStore(context: Context) {
    private val preferences = context.getSharedPreferences("ebookReader", Context.MODE_PRIVATE)

    fun load() = EbookAppearance(
        theme = Theme.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: Theme.SEPIA,
        textSize = preferences.getInt("textSize", 100).coerceIn(ebookTextSizes),
    )

    fun save(value: EbookAppearance) {
        preferences.edit().putString("theme", value.theme.name).putInt("textSize", value.textSize).apply()
    }
}

internal object OfflineEpubClient : HttpClient {
    override suspend fun stream(request: HttpRequest): HttpTry<HttpStreamResponse> =
        Try.failure(HttpError.IO(IOException("Remote EPUB resources are unavailable in the offline reader.")))
}
