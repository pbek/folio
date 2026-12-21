package app.folio.reader

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession

@androidx.annotation.OptIn(UnstableApi::class)
internal class NarrationNotification(private val service: NarrationService) {
    private val manager = service.getSystemService(NotificationManager::class.java)
    val openApp = PendingIntent.getActivity(service, 0, Intent(service, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
    var foreground = false
        private set
    private data class Display(val title: String, val chapter: String, val requested: Boolean, val preparing: Boolean)
    private var display: Display? = null

    init {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Audiobook playback",
            NotificationManager.IMPORTANCE_LOW))
    }

    private fun action(icon: Int, label: String, command: String, argument: Int = 0): Notification.Action {
        val intent = Intent(service, NarrationService::class.java).setAction(command).putExtra("argument", argument)
        val pending = PendingIntent.getService(service, argument, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(service, icon),
            label, pending).build()
    }

    // MediaSession notifications are exempt from the Android 13 notification permission.
    @SuppressLint("NotificationPermission")
    fun update(session: MediaSession, title: String, chapter: String, requested: Boolean, preparing: Boolean) {
        if (display == null && !requested) return
        val state = Display(title, chapter, requested, preparing)
        if (display == state) return
        val notification = Notification.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.folio_mark)
            .setContentTitle(title)
            .setContentText(if (preparing) "$chapter · Preparing audio…" else chapter)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(requested)
            .addAction(action(android.R.drawable.ic_media_previous, "Back a passage", "skip", -1))
            .addAction(if (requested) action(android.R.drawable.ic_media_pause, "Pause", "toggle")
                else action(android.R.drawable.ic_media_play, "Play", "toggle"))
            .addAction(action(android.R.drawable.ic_media_next, "Skip passage", "skip", 1))
            .setStyle(Notification.MediaStyle().setMediaSession(session.platformToken).setShowActionsInCompactView(0, 1, 2))
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .build()
        if (requested && !foreground) {
            ServiceCompat.startForeground(service, ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            foreground = true
        } else {
            if (!requested && foreground) {
                service.stopForeground(android.app.Service.STOP_FOREGROUND_DETACH)
                foreground = false
            }
            manager.notify(ID, notification)
        }
        display = state
    }

    fun close() {
        if (foreground) service.stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE)
        foreground = false
        display = null
        manager.cancel(ID)
    }

    private companion object {
        const val ID = 1001
        const val CHANNEL = "folio_playback"
    }
}
