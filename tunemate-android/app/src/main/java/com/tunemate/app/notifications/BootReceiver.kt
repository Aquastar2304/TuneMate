package com.tunemate.app.notifications

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tunemate.app.TuneMateApp
import com.tunemate.app.core.auth.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-arms hobby reminders from the cached hobbies after boot, an app update, a time/zone change,
 * or when exact-alarm access is granted. (A force-stop or a revoked exact-alarm grant sends no
 * broadcast; AppContainer.start() re-arms on the next app start instead.)
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED) return
        val pending = goAsync()
        val container = (context.applicationContext as TuneMateApp).container
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                if (container.session.awaitLoaded() is SessionState.SignedIn) {
                    container.reminders.rescheduleFromCache()
                    UpdatesWorker.schedule(context)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val HANDLED = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            // API 31+: the user granted "Alarms & reminders"; upgrade the 10-minute windows to exact.
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
