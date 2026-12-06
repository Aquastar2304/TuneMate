package com.tunemate.app.core.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tunemate.app.core.config.AppConfig
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.TuneJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "prefs")

/** Full-player artwork style. */
enum class ArtworkMode { Turntable, Disc, Square }

/** Hobbies + playlists kept on the phone so the boot receiver can re-arm reminders offline. */
@Serializable
data class ReminderCache(
    val hobbies: List<HobbyOut> = emptyList(),
    val playlists: List<PlaylistOut> = emptyList(),
    /** Account IANA timezone (users.timezone); empty = device zone. */
    val timezone: String = "",
)

/** App preferences in DataStore (file prefs.preferences_pb). */
class SettingsStore(context: Context) {

    private val store = context.applicationContext.settingsDataStore

    private val data: Flow<Preferences> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    val artworkMode: Flow<ArtworkMode> = data.map { p ->
        p[ARTWORK]?.let { name -> ArtworkMode.entries.firstOrNull { it.name == name } } ?: ArtworkMode.Turntable
    }.distinctUntilChanged()

    val volume: Flow<Float> = data.map { it[VOLUME] ?: 1f }.distinctUntilChanged()

    /** 3-second countdown before recording starts. */
    val countdown: Flow<Boolean> = data.map { it[COUNTDOWN] ?: true }.distinctUntilChanged()

    val hideRemindersCard: Flow<Boolean> = data.map { it[HIDE_REMINDERS_CARD] ?: false }.distinctUntilChanged()

    /** The user turned reminders off on this phone. */
    val remindersOff: Flow<Boolean> = data.map { it[REMINDERS_OFF] ?: false }.distinctUntilChanged()

    /** "Not now" on the notification permission card (epoch ms; 0 = never). Per account. */
    val notifyLaterAt: Flow<Long> = data.map { it[NOTIFY_LATER] ?: 0L }.distinctUntilChanged()

    suspend fun setNotifyLaterAt(ms: Long) = store.edit { it[NOTIFY_LATER] = ms }

    /** The one-time "Get hobby reminders?" prompt after onboarding was shown (F-034). Per account. */
    suspend fun reminderPromptShown(): Boolean = data.first()[REMINDER_PROMPT] ?: false

    suspend fun setReminderPromptShown() = store.edit { it[REMINDER_PROMPT] = true }

    suspend fun setArtworkMode(mode: ArtworkMode) = store.edit { it[ARTWORK] = mode.name }
    suspend fun setVolume(v: Float) = store.edit { it[VOLUME] = v.coerceIn(0f, 1f) }
    suspend fun setCountdown(on: Boolean) = store.edit { it[COUNTDOWN] = on }
    suspend fun setHideRemindersCard(hide: Boolean) = store.edit { it[HIDE_REMINDERS_CARD] = hide }
    suspend fun setRemindersOff(off: Boolean) = store.edit { it[REMINDERS_OFF] = off }
    suspend fun isRemindersOff(): Boolean = data.first()[REMINDERS_OFF] ?: false

    // ------------------------------------------------------------------ notification dedupe

    /** Ids of in-app notifications already shown as system notifications (newest last, capped). */
    suspend fun notifiedIds(): List<Long> = data.first()[NOTIFIED]?.let {
        runCatching { TuneJson.decodeFromString(ListSerializer(Long.serializer()), it) }.getOrNull()
    } ?: emptyList()

    suspend fun addNotifiedIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val merged = (notifiedIds() + ids).distinct().takeLast(AppConfig.NOTIFIED_IDS_CAP)
        store.edit { it[NOTIFIED] = TuneJson.encodeToString(ListSerializer(Long.serializer()), merged) }
    }

    // ------------------------------------------------------------------ reminders cache

    suspend fun reminderCache(): ReminderCache = data.first()[REMINDER_CACHE]?.let {
        runCatching { TuneJson.decodeFromString(ReminderCache.serializer(), it) }.getOrNull()
    } ?: ReminderCache()

    suspend fun saveReminderCache(cache: ReminderCache) =
        store.edit { it[REMINDER_CACHE] = TuneJson.encodeToString(ReminderCache.serializer(), cache) }

    /** Reminder dismissals: hobbyId -> epoch ms (2-hour local cooldown). */
    suspend fun dismissedAt(hobbyId: Long): Long = data.first()[longPreferencesKey("dismissed_$hobbyId")] ?: 0L

    suspend fun setDismissedAt(hobbyId: Long, at: Long) = store.edit { it[longPreferencesKey("dismissed_$hobbyId")] = at }

    /**
     * Missed-reminder bookkeeping (RM-03): the occurrence each hobby's alarm was last armed for,
     * and when its alarm last fired (posted or suppressed), both epoch ms. An armed occurrence
     * that passed without a firing means the alarm was cancelled (force-stop) or never ran.
     */
    suspend fun armedFor(hobbyId: Long): Long = data.first()[longPreferencesKey("armed_$hobbyId")] ?: 0L

    suspend fun setArmedFor(armed: Map<Long, Long>) = store.edit { prefs ->
        armed.forEach { (hobbyId, at) -> prefs[longPreferencesKey("armed_$hobbyId")] = at }
    }

    suspend fun firedAt(hobbyId: Long): Long = data.first()[longPreferencesKey("fired_$hobbyId")] ?: 0L

    suspend fun setFiredAt(hobbyId: Long, at: Long) = store.edit { it[longPreferencesKey("fired_$hobbyId")] = at }

    /** Reminders posted on a given local date "YYYY-MM-DD" (daily cap). */
    suspend fun remindersShown(date: String): Int =
        if (data.first()[REMINDER_DAY] == date) (data.first()[REMINDER_COUNT] ?: 0L).toInt() else 0

    suspend fun incrementRemindersShown(date: String) = store.edit {
        val count = if (it[REMINDER_DAY] == date) (it[REMINDER_COUNT] ?: 0L) else 0L
        it[REMINDER_DAY] = date
        it[REMINDER_COUNT] = count + 1
    }

    // ------------------------------------------------------------------ app usage

    suspend fun markAppOpened(now: Long = System.currentTimeMillis()) = store.edit { it[LAST_OPEN] = now }
    suspend fun lastAppOpen(): Long = data.first()[LAST_OPEN] ?: 0L

    /** Clears everything tied to the signed-in account (sign-out). Device-level choices stay. */
    suspend fun clearAccountScoped() = store.edit { prefs ->
        prefs.remove(NOTIFIED)
        prefs.remove(REMINDER_CACHE)
        prefs.remove(HIDE_REMINDERS_CARD)
        prefs.remove(NOTIFY_LATER)
        prefs.remove(REMINDER_PROMPT)
        prefs.remove(REMINDER_DAY)
        prefs.remove(REMINDER_COUNT)
        prefs.asMap().keys.filter { k -> ACCOUNT_PREFIXES.any { k.name.startsWith(it) } }.forEach {
            @Suppress("UNCHECKED_CAST")
            prefs.remove(it as Preferences.Key<Any>)
        }
    }

    private companion object {
        /** Per-hobby keys of the signed-in account, removed at sign-out. */
        val ACCOUNT_PREFIXES = listOf("dismissed_", "armed_", "fired_")
        val ARTWORK = stringPreferencesKey("artwork_mode")
        val VOLUME = floatPreferencesKey("volume")
        val COUNTDOWN = booleanPreferencesKey("record_countdown")
        val HIDE_REMINDERS_CARD = booleanPreferencesKey("hide_reminders_card")
        val REMINDERS_OFF = booleanPreferencesKey("reminders_off")
        val NOTIFIED = stringPreferencesKey("notified_ids")
        val REMINDER_CACHE = stringPreferencesKey("reminder_cache")
        val REMINDER_DAY = stringPreferencesKey("reminder_day")
        val REMINDER_COUNT = longPreferencesKey("reminder_count")
        val LAST_OPEN = longPreferencesKey("last_open")
        val NOTIFY_LATER = longPreferencesKey("notify_later_at")
        val REMINDER_PROMPT = booleanPreferencesKey("reminder_prompt_shown")
    }
}
