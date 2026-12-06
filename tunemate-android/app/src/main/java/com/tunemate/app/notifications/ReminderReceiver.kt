package com.tunemate.app.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.widget.RemoteViews
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tunemate.app.MainActivity
import com.tunemate.app.R
import com.tunemate.app.TuneMateApp
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.prefs.LaunchToken
import com.tunemate.app.navigation.DeepLinks
import com.tunemate.app.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Fires at a hobby's start time: applies the on-device suppression rules (quiet hours, daily cap,
 * 2-hour dismissal cooldown), posts the reminder with "tap → playlist" and "Play now → playlist +
 * autoplay" (tunemate://hobby/{playlistId}?play=1), then re-arms the next occurrence.
 * Swiping the notification away records a dismissal (cooldown now; feedback "dismissed" through
 * [FeedbackWorker], because a broadcast must not wait on the network).
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as TuneMateApp
        val container = app.container
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val hobbyId = intent.getLongExtra(EXTRA_HOBBY_ID, 0L)
                when (intent.action) {
                    ACTION_REMIND -> {
                        if (hobbyId > 0 && container.session.awaitLoaded() is SessionState.SignedIn) {
                            // It fired (posted or suppressed): not a missed reminder (RM-03).
                            container.settings.setFiredAt(hobbyId, System.currentTimeMillis())
                            val cache = container.settings.reminderCache()
                            val zone = ReminderMath.zoneOrDefault(cache.timezone)
                            val nowLocal = ZonedDateTime.now(zone)
                            val today = LocalDate.now(zone).toString()
                            val hobby = cache.hobbies.firstOrNull { it.id == hobbyId }
                            val reason = ReminderMath.suppression(
                                localTime = nowLocal.toLocalTime(),
                                shownToday = container.settings.remindersShown(today),
                                dismissedAtMs = container.settings.dismissedAt(hobbyId),
                                nowMs = System.currentTimeMillis(),
                                notificationsOn = hobby?.notificationsOn ?: true,
                            )
                            if (reason == null && !container.settings.isRemindersOff()) {
                                val playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, 0L)
                                val playlist = cache.playlists.firstOrNull { it.id == playlistId }
                                val shown = post(
                                    context, hobbyId, playlistId,
                                    intent.getStringExtra(EXTRA_ACTIVITY) ?: hobby?.activity.orEmpty(),
                                    mood = hobby?.mood,
                                    trackCount = playlist?.trackCount ?: 0,
                                    // Alarms set by an older version carry a URL here: fall back to the saved file.
                                    coverPath = intent.getStringExtra(EXTRA_COVER)?.takeIf { File(it).isFile }
                                        ?: File(context.filesDir, "covers/$hobbyId.jpg").absolutePath,
                                )
                                // Only a reminder the user could see counts toward the daily cap.
                                if (shown) container.settings.incrementRemindersShown(today)
                            }
                            container.reminders.rescheduleHobby(hobbyId)
                        }
                    }
                    ACTION_DISMISSED -> if (hobbyId > 0) {
                        // From the "Not now" button the notification is still showing: remove it.
                        NotificationManagerCompat.from(context).cancel(notificationId(hobbyId))
                        // Local and quick. The network call (which can wait minutes for a sleeping
                        // server) goes to WorkManager, never inside this broadcast.
                        container.settings.setDismissedAt(hobbyId, System.currentTimeMillis())
                        FeedbackWorker.enqueue(context, hobbyId, "dismissed")
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * Posts the reminder; false when notifications are off (nothing was shown).
     *
     * Design: a TuneMate card inside the system frame (DecoratedCustomViewStyle, so the app header,
     * time and buttons stay native). Collapsed: rounded cover, "Time for <hobby>", what is ready.
     * Expanded: the cover as a wide rounded banner with a dark fade and the hobby in big type.
     * Buttons: Play now (opens the playlist and plays) and Not now (dismisses, same as a swipe).
     * Without a saved cover the app's generated art for the hobby is used, so it is never blank.
     */
    private fun post(
        context: Context,
        hobbyId: Long,
        playlistId: Long,
        activity: String,
        coverPath: String?,
        mood: String? = null,
        trackCount: Int = 0,
    ): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        val openLink = if (playlistId > 0) DeepLinks.forRoute(Route.HobbyPlaylist(playlistId)) else DeepLinks.forRoute(Route.ForYou)
        val tap = activityIntent(context, openLink, hobbyId, (hobbyId * 2).toInt())
        val hobbyName = activity.replaceFirstChar { it.uppercase() }
        val title = if (hobbyName.isBlank()) "Time for your hobby" else context.getString(R.string.reminder_title, hobbyName)
        val subtitle = ReminderDesign.subtitle(mood, trackCount, context.getString(R.string.reminder_body))
        val dismiss = PendingIntent.getBroadcast(
            context, (hobbyId * 2 + 1).toInt() + 50_000,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_DISMISSED).putExtra(EXTRA_HOBBY_ID, hobbyId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notNow = PendingIntent.getBroadcast(
            context, (hobbyId * 2 + 1).toInt() + 60_000,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_DISMISSED).putExtra(EXTRA_HOBBY_ID, hobbyId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        // F-031: the playlist's saved cover (decoded from the phone, so it works offline).
        val cover = ReminderCovers.load(coverPath) ?: com.tunemate.app.ui.components.renderGeneratedArt(hobbyId, mood, 512)
        val density = context.resources.displayMetrics.density
        val thumb = ReminderDesign.roundedSquare(cover, (52 * density).toInt(), 12 * density)
        val banner = ReminderDesign.banner(cover, (360 * density).toInt(), (176 * density).toInt(), 16 * density)

        val small = RemoteViews(context.packageName, R.layout.notif_reminder_small).apply {
            setImageViewBitmap(R.id.reminder_cover, thumb)
            setTextViewText(R.id.reminder_title, title)
            setTextViewText(R.id.reminder_subtitle, subtitle)
        }
        val big = RemoteViews(context.packageName, R.layout.notif_reminder_big).apply {
            setImageViewBitmap(R.id.reminder_banner, banner)
            setTextViewText(R.id.reminder_big_title, title)
            setTextViewText(R.id.reminder_big_subtitle, subtitle)
        }

        val builder = NotificationCompat.Builder(context, Channels.REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_tunemate)
            .setColor(0xFF00638E.toInt())
            // Plain text too: used by the lock screen, watches and accessibility.
            .setContentTitle(title)
            .setContentText(subtitle)
            // No large icon: the card already shows the cover, and the icon would squeeze the text.
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setCustomHeadsUpContentView(small)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .setDeleteIntent(dismiss)
        if (playlistId > 0) {
            val play = activityIntent(context, DeepLinks.forRoute(Route.HobbyPlaylist(playlistId), autoplay = true), hobbyId, (hobbyId * 2 + 1).toInt())
            builder.addAction(R.drawable.ic_notif_play, context.getString(R.string.reminder_play_now), play)
        }
        builder.addAction(0, context.getString(R.string.reminder_not_now), notNow)
        return try {
            manager.notify(notificationId(hobbyId), builder.build())
            true
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS revoked between the check and the call.
            false
        }
    }

    private fun activityIntent(context: Context, link: String, hobbyId: Long, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse(link))
                .putExtra(MainActivity.EXTRA_REMINDER_HOBBY, hobbyId)
                // Marks the intent as the app's own: only then does "Play now" autoplay.
                .putExtra(LaunchToken.EXTRA, LaunchToken.get(context))
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        const val ACTION_REMIND = "com.tunemate.app.action.REMIND"
        const val ACTION_DISMISSED = "com.tunemate.app.action.REMINDER_DISMISSED"
        const val EXTRA_HOBBY_ID = "hobbyId"
        const val EXTRA_PLAYLIST_ID = "playlistId"
        const val EXTRA_ACTIVITY = "activity"
        const val EXTRA_COVER = "cover"

        fun notificationId(hobbyId: Long): Int = (ReminderMath.ALARM_BASE + hobbyId).toInt()
    }
}
