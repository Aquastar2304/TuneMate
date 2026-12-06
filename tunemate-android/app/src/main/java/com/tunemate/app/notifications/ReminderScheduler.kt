package com.tunemate.app.notifications

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.prefs.ReminderCache
import com.tunemate.app.core.prefs.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

/**
 * Hobby reminders as local alarms (ARCHITECTURE.md §7.3). One alarm per hobby: its next
 * occurrence in the account timezone (falling back to the device zone). Each firing re-arms the
 * next one. Exact when allowed (canScheduleExactAlarms), otherwise a 10-minute window.
 */
class ReminderScheduler(
    private val context: Context,
    private val settings: SettingsStore,
    private val covers: ReminderCovers? = null,
) {
    private val alarms: AlarmManager? = context.getSystemService(AlarmManager::class.java)

    /** A reminder whose alarm never fired (RM-03), for Home's in-app notice. */
    data class Missed(val hobbyId: Long, val playlistId: Long, val activity: String, val atMs: Long)

    private val _missed = MutableStateFlow<Missed?>(null)

    /**
     * The latest reminder that was due within the last hour but never fired, found at app start
     * (a force-stop cancels alarms with no broadcast, so the phone cannot post it in time). Home
     * shows it once; [clearMissed] when the user acts on it or closes it.
     */
    val missed: StateFlow<Missed?> = _missed.asStateFlow()

    fun clearMissed() {
        _missed.value = null
    }

    /** True when exact alarms are allowed (always below Android 12). */
    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms?.canScheduleExactAlarms() == true

    /** Saves [hobbies]/[playlists] for offline re-arming and schedules every enabled reminder. */
    suspend fun sync(hobbies: List<HobbyOut>, playlists: List<PlaylistOut>, timezone: String?) {
        val previous = settings.reminderCache()
        val cache = ReminderCache(hobbies, playlists, timezone.orEmpty())
        settings.saveReminderCache(cache)
        previous.hobbies.mapNotNull { it.id }.forEach { cancelHobby(it) }
        // Fetch the covers first (only new or changed ones touch the network), so each alarm
        // carries its saved picture; a failed fetch just means no picture.
        try {
            covers?.prepare(hobbies, playlists)
        } catch (_: java.io.IOException) {
        }
        scheduleAll(cache)
    }

    /**
     * Boot, time change, package update, exact-alarm permission granted, and every app start (a
     * force-stop cancels all alarms without any broadcast): re-arm from the cached hobbies. Local
     * and cheap; picks exact alarms when they are allowed now.
     */
    suspend fun rescheduleFromCache(detectMissed: Boolean = false) {
        val cache = settings.reminderCache()
        if (detectMissed) _missed.value = findMissed(cache, Instant.now())
        cache.hobbies.mapNotNull { it.id }.forEach { cancelHobby(it) }
        scheduleAll(cache)
    }

    /** The most recent armed occurrence that passed within the hour without its alarm firing. */
    private suspend fun findMissed(cache: ReminderCache, now: Instant): Missed? {
        if (settings.isRemindersOff()) return null
        val zone = ReminderMath.zoneOrDefault(cache.timezone)
        return cache.hobbies.mapNotNull { hobby ->
            val hobbyId = hobby.id ?: return@mapNotNull null
            if (!hobby.notificationsOn) return@mapNotNull null
            val previous = ReminderMath.previousOccurrence(hobby.days, hobby.startTime, zone, now) ?: return@mapNotNull null
            // The alarm would have stayed silent in quiet hours too: nothing was missed.
            if (ReminderMath.inQuietHours(previous.toLocalTime())) return@mapNotNull null
            val at = previous.toInstant().toEpochMilli()
            if (!ReminderMath.isMissed(settings.armedFor(hobbyId), settings.firedAt(hobbyId), at, now.toEpochMilli())) return@mapNotNull null
            Missed(hobbyId, cache.playlists.firstOrNull { it.hobbyId == hobbyId }?.id ?: 0L, hobby.activity, at)
        }.maxByOrNull { it.atMs }
    }

    /** Re-arms one hobby after its alarm fired. */
    suspend fun rescheduleHobby(hobbyId: Long) {
        if (settings.isRemindersOff()) return
        val cache = settings.reminderCache()
        val hobby = cache.hobbies.firstOrNull { it.id == hobbyId } ?: return
        schedule(hobby, cache, Instant.now().plusSeconds(60))?.let { settings.setArmedFor(mapOf(hobbyId to it)) }
    }

    /** Sign-out / reminders off: cancel every alarm and remove posted reminders. */
    suspend fun cancelAll() {
        _missed.value = null
        val cache = settings.reminderCache()
        cache.hobbies.mapNotNull { it.id }.forEach { hobbyId ->
            cancelHobby(hobbyId)
            context.getSystemService(NotificationManager::class.java)?.cancel(ReminderReceiver.notificationId(hobbyId))
        }
    }

    /** Sign-out: also forget the saved reminder covers of this account. */
    suspend fun forgetAccount() {
        cancelAll()
        covers?.clear()
    }

    private suspend fun scheduleAll(cache: ReminderCache) {
        if (settings.isRemindersOff()) return
        val now = Instant.now()
        val armed = cache.hobbies.mapNotNull { hobby -> hobby.id?.let { id -> schedule(hobby, cache, now)?.let { id to it } } }
        settings.setArmedFor(armed.toMap())
    }

    /** Arms [hobby]'s next reminder; returns its time (epoch ms), or null when none was armed. */
    private fun schedule(hobby: HobbyOut, cache: ReminderCache, now: Instant): Long? {
        val hobbyId = hobby.id ?: return null
        if (!hobby.notificationsOn || hobby.startTime == null) return null
        val zone = ReminderMath.zoneOrDefault(cache.timezone)
        val at = ReminderMath.nextOccurrence(hobby.days, hobby.startTime, zone, now) ?: return null
        val playlist = cache.playlists.firstOrNull { it.hobbyId == hobbyId }
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_REMIND)
            .putExtra(ReminderReceiver.EXTRA_HOBBY_ID, hobbyId)
            .putExtra(ReminderReceiver.EXTRA_PLAYLIST_ID, playlist?.id ?: 0L)
            .putExtra(ReminderReceiver.EXTRA_ACTIVITY, hobby.activity)
            .putExtra(ReminderReceiver.EXTRA_COVER, covers?.file(hobbyId)?.absolutePath)
        val code = ReminderMath.alarmId(hobbyId, at.dayOfWeek)
        val pi = PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val am = alarms ?: return null
        val trigger = at.toInstant().toEpochMilli()
        try {
            if (canScheduleExact()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            } else {
                am.setWindow(AlarmManager.RTC_WAKEUP, trigger, WINDOW_MS, pi)
            }
        } catch (_: SecurityException) {
            am.setWindow(AlarmManager.RTC_WAKEUP, trigger, WINDOW_MS, pi)
        }
        return trigger
    }

    private fun cancelHobby(hobbyId: Long) {
        val am = alarms ?: return
        ReminderMath.alarmIds(hobbyId).forEach { code ->
            val intent = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_REMIND)
            val pi = PendingIntent.getBroadcast(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    private companion object {
        const val WINDOW_MS = 10 * 60 * 1000L
    }
}
