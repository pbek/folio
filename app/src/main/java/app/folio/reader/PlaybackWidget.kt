package app.folio.reader

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.os.BundleCompat
import java.io.File

class PlaybackWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateWidgets(context, manager, ids, ListeningRoom.playback.value)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        manager.updateAppWidget(id, sizedViews(views(context, ListeningRoom.playback.value), options))
    }

    internal companion object {
        const val ACTION = "app.folio.reader.WIDGET_CONTROL"
        private const val COVER = "widget-cover.webp"
        private fun prefs(context: Context) = context.getSharedPreferences("playbackWidget", Context.MODE_PRIVATE)

        private data class Display(val id: String, val title: String, val chapter: String,
            val requested: Boolean, val waiting: Boolean, val back: Boolean, val forward: Boolean)

        private var last: Display? = null
        private var cover: Bitmap? = null

        fun clear(context: Context, bookId: String) {
            val saved = prefs(context)
            if (saved.getString("id", null) != bookId) return
            last = null
            cover = null
            File(context.filesDir, COVER).delete()
            saved.edit().clear().apply()
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlaybackWidget::class.java))
            updateWidgets(context, manager, ids, Playback())
        }

        fun publish(context: Context, book: Book, state: Playback) {
            val chapter = book.chapters[state.chapter].title
            val display = Display(book.id, book.title, chapter, state.playRequested, state.waiting,
                state.canSkipBack, state.canSkipForward)
            if (display == last) return
            val saved = prefs(context)
            if (last?.id != book.id && saved.getString("id", null) != book.id) {
                val file = File(context.filesDir, COVER)
                file.delete()
                cover = book.cover?.let { source ->
                    val scale = minOf(1f, 160f / maxOf(source.width, source.height))
                    Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1),
                        (source.height * scale).toInt().coerceAtLeast(1), true)
                }
                cover?.let { bitmap ->
                    val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    runCatching { file.outputStream().use { bitmap.compress(format, 86, it) } }
                }
            }
            last = display
            saved.edit().putString("id", book.id).putString("title", book.title).putString("chapter", chapter)
                .putBoolean("back", display.back).putBoolean("forward", display.forward).apply()
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlaybackWidget::class.java))
            updateWidgets(context, manager, ids, state)
        }

        private fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray, state: Playback) {
            if (ids.isEmpty()) return
            val base = views(context, state)
            for (id in ids) manager.updateAppWidget(id, sizedViews(base, manager.getAppWidgetOptions(id)))
        }

        private fun sizedViews(base: RemoteViews, options: Bundle): RemoteViews {
            fun forSize(width: Float, height: Float): RemoteViews = RemoteViews(base).apply {
                val tall = height >= 120
                // Leave at least 40dp for text before showing the cover beside the controls.
                val coverWidth = if (tall) 232 else 216
                val showCover = width <= 0 || width >= coverWidth
                setViewVisibility(R.id.widget_cover, if (showCover && !tall) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.widget_cover_large, if (showCover && tall) View.VISIBLE else View.GONE)
                setInt(R.id.widget_title, "setMaxLines", if (tall) 2 else 1)
                setInt(R.id.widget_chapter, "setMaxLines", if (tall) 2 else 1)
            }

            if (Build.VERSION.SDK_INT >= 31) {
                val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                // RemoteViews accepts up to sixteen size-specific layouts.
                if (sizes != null && sizes.size in 1..16) {
                    return RemoteViews(sizes.associateWith { forSize(it.width, it.height) })
                }
            }

            val landscape = forSize(
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat(),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat(),
            )
            val portrait = forSize(
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat(),
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat(),
            )
            return RemoteViews(landscape, portrait)
        }

        private fun views(context: Context, state: Playback): RemoteViews {
            val saved = prefs(context)
            val title = saved.getString("title", null)
            val app = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            fun control(command: Int) = PendingIntent.getForegroundService(context, command,
                Intent(context, NarrationService::class.java).setAction(ACTION).putExtra("argument", command),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return RemoteViews(context.packageName, R.layout.playback_widget).apply {
                setTextViewText(R.id.widget_title, title ?: context.getString(R.string.widget_title))
                setTextViewText(R.id.widget_chapter, if (state.waiting) context.getString(R.string.widget_preparing)
                    else saved.getString("chapter", null) ?: context.getString(R.string.widget_empty))
                val bitmap = cover ?: BitmapFactory.decodeFile(File(context.filesDir, COVER).path)?.also { cover = it }
                for (id in listOf(R.id.widget_cover, R.id.widget_cover_large)) {
                    if (bitmap != null) setImageViewBitmap(id, bitmap)
                    else setImageViewResource(id, R.drawable.folio_mark)
                    setContentDescription(id, title)
                    setOnClickPendingIntent(id, app)
                }
                setOnClickPendingIntent(R.id.widget_root, app)
                setViewVisibility(R.id.widget_previous, if (saved.getBoolean("back", false)) View.VISIBLE else View.INVISIBLE)
                setViewVisibility(R.id.widget_next, if (saved.getBoolean("forward", false)) View.VISIBLE else View.INVISIBLE)
                setOnClickPendingIntent(R.id.widget_previous, control(-1))
                setOnClickPendingIntent(R.id.widget_next, control(1))
                setOnClickPendingIntent(R.id.widget_toggle, if (title == null) app else control(0))
                setImageViewResource(R.id.widget_toggle,
                    if (state.playRequested) R.drawable.playback_widget_pause else R.drawable.playback_widget_play)
                setContentDescription(R.id.widget_toggle, context.getString(
                    if (state.playRequested) R.string.widget_pause else R.string.widget_play))
            }
        }
    }
}
