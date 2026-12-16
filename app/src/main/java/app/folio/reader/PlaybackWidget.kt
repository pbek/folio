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
import android.view.View
import android.widget.RemoteViews
import java.io.File

class PlaybackWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context, ListeningRoom.playback.value))
    }

    internal companion object {
        const val ACTION = "app.folio.reader.WIDGET_CONTROL"
        private const val COVER = "widget-cover.webp"
        private fun prefs(context: Context) = context.getSharedPreferences("playbackWidget", Context.MODE_PRIVATE)

        private data class Display(val id: String, val title: String, val chapter: String,
            val requested: Boolean, val waiting: Boolean, val back: Boolean, val forward: Boolean)

        private var last: Display? = null
        private var cover: Bitmap? = null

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
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context, state))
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
                if (bitmap != null) setImageViewBitmap(R.id.widget_cover, bitmap)
                else setImageViewResource(R.id.widget_cover, R.drawable.folio_mark)
                setContentDescription(R.id.widget_cover, title)
                setOnClickPendingIntent(R.id.widget_root, app)
                setOnClickPendingIntent(R.id.widget_cover, app)
                setViewVisibility(R.id.widget_previous, if (saved.getBoolean("back", false)) View.VISIBLE else View.INVISIBLE)
                setViewVisibility(R.id.widget_next, if (saved.getBoolean("forward", false)) View.VISIBLE else View.INVISIBLE)
                setOnClickPendingIntent(R.id.widget_previous, control(-1))
                setOnClickPendingIntent(R.id.widget_next, control(1))
                setOnClickPendingIntent(R.id.widget_toggle, if (title == null) app else control(0))
                setImageViewResource(R.id.widget_toggle,
                    if (state.playRequested) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
                setContentDescription(R.id.widget_toggle, context.getString(
                    if (state.playRequested) R.string.widget_pause else R.string.widget_play))
            }
        }
    }
}
