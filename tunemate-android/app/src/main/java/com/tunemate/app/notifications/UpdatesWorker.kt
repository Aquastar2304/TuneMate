package com.tunemate.app.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tunemate.app.MainActivity
import com.tunemate.app.R
import com.tunemate.app.TuneMateApp
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.config.AppConfig
import com.tunemate.app.core.net.NotificationOut
import com.tunemate.app.navigation.DeepLinks
import com.tunemate.app.navigation.Route
import java.util.concurrent.TimeUnit

/**
 * Every ~15 minutes: GET /me/notifications/unread; when above zero, fetch the list and post a
 * system notification (channel "updates") for each unread item not shown before (ids kept in
 * DataStore). Reminder items are skipped (the local alarm already showed them). More than 3 at
 * once become one summary. Failures wait for the next run (no retry storms against a sleeping
 * server). Server web push is browser-only (no FCM project), so this is the Android path.
 */
class UpdatesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TuneMateApp).container
        if (container.session.awaitLoaded() !is SessionState.SignedIn) return Result.success()
        val idleMs = System.currentTimeMillis() - container.settings.lastAppOpen()
        if (idleMs > TimeUnit.DAYS.toMillis(AppConfig.UPDATES_ACTIVE_DAYS)) return Result.success()
        return try {
            if (container.api.unreadCount().unread <= 0) return Result.success()
            val shown = container.settings.notifiedIds().toSet()
            val fresh = container.api.notifications().items
                .filter { it.unread && it.kind != "reminder" && it.id !in shown }
            if (fresh.isNotEmpty()) {
                post(fresh)
                container.settings.addNotifiedIds(fresh.map { it.id })
            }
            Result.success()
        } catch (_: Exception) {
            Result.success()
        }
    }

    private fun post(items: List<NotificationOut>) {
        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) return
        try {
            if (items.size > 3) {
                manager.notify(
                    SUMMARY_ID,
                    base(applicationContext.getString(R.string.updates_summary, items.size), items.first().title)
                        .setContentIntent(open(DeepLinks.forRoute(Route.Notifications), SUMMARY_ID))
                        .build(),
                )
            } else {
                items.forEach { item ->
                    val link = item.link?.let { DeepLinks.forServerLink(it) } ?: DeepLinks.forRoute(Route.Notifications)
                    manager.notify(
                        (BASE_ID + item.id % 100_000).toInt(),
                        base(item.title, item.body).setContentIntent(open(link, (BASE_ID + item.id % 100_000).toInt())).build(),
                    )
                }
            }
        } catch (_: SecurityException) {
        }
    }

    private fun base(title: String, body: String?) = NotificationCompat.Builder(applicationContext, Channels.UPDATES)
        .setSmallIcon(R.drawable.ic_stat_tunemate)
        .setColor(0xFF00638E.toInt())
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setAutoCancel(true)

    private fun open(link: String, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        requestCode,
        Intent(applicationContext, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(link))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val WORK_NAME = "tm-updates"
        private const val SUMMARY_ID = 810_000
        private const val BASE_ID = 820_000

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdatesWorker>(AppConfig.UPDATES_PERIOD_MIN, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
