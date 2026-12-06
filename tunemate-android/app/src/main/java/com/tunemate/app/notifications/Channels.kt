package com.tunemate.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.tunemate.app.R

/** Notification channels. Playback uses Media3's own "Now playing" channel. */
object Channels {
    /** Same id as the old app, so a user's channel setting survives the upgrade. */
    const val REMINDERS = "hobby-reminders"
    const val UPDATES = "updates"

    fun create(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(REMINDERS, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_reminders_desc)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(UPDATES, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_updates_desc)
            }
        )
    }
}
