package com.tunemate.app.core.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/*
 * DTOs mirroring backend/app/schemas.py. Field names follow the server (snake_case via
 * @SerialName). Unknown server fields are ignored (TuneJson.ignoreUnknownKeys) and nulls are
 * not sent (explicitNulls = false), so the server can grow without breaking the app.
 */

// ---------------------------------------------------------------- health / errors

@Serializable
data class HealthOut(
    val status: String = "",
    val tracks: Int = 0,
    @SerialName("models_loaded") val modelsLoaded: Boolean = false,
    @SerialName("jwt_secret_set") val jwtSecretSet: Boolean = false,
    @SerialName("email_verification") val emailVerification: Boolean = false,
    val database: String? = null,
)

@Serializable
data class ErrorBody(val code: String = "", val message: String = "", val status: Int = 0)

@Serializable
data class ErrorEnvelope(val error: ErrorBody? = null)

// ---------------------------------------------------------------- auth

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    @SerialName("display_name") val displayName: String,
    val timezone: String = "Asia/Kolkata",
)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class UserOut(
    val id: Long,
    val email: String = "",
    @SerialName("display_name") val displayName: String? = null,
    val timezone: String = "Asia/Kolkata",
    @SerialName("created_at") val createdAt: String? = null,
    val phone: String? = null,
    val avatar: String? = null,
    @SerialName("push_enabled") val pushEnabled: Boolean = false,
    @SerialName("onboarding_completed") val onboardingCompleted: Boolean = false,
)

@Serializable
data class UserUpdate(
    @SerialName("display_name") val displayName: String? = null,
    val timezone: String? = null,
)

@Serializable
data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String = "bearer",
    val user: UserOut,
)

@Serializable
data class SignupStarted(
    @SerialName("verification_required") val verificationRequired: Boolean,
    val email: String,
    @SerialName("expires_in") val expiresIn: Int? = null,
    @SerialName("resend_after") val resendAfter: Int? = null,
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("token_type") val tokenType: String = "bearer",
    val user: UserOut? = null,
)

@Serializable
data class VerifyRequest(val email: String, val code: String)

@Serializable
data class ResendRequest(val email: String)

@Serializable
data class AuthMethods(
    val password: Boolean = true,
    @SerialName("email_code") val emailCode: Boolean = false,
    @SerialName("phone_code") val phoneCode: Boolean = false,
)

@Serializable
data class CodeStart(
    /** "email" | "sms" | "call" */
    val channel: String,
    val email: String? = null,
    val phone: String? = null,
)

@Serializable
data class CodeSent(
    val channel: String,
    @SerialName("sent_to") val sentTo: String,
    @SerialName("resend_after") val resendAfter: Int = 30,
    @SerialName("expires_in") val expiresIn: Int = 600,
)

@Serializable
data class CodeVerify(val email: String? = null, val phone: String? = null, val code: String)

@Serializable
data class PhoneStart(val phone: String, val channel: String = "sms")

@Serializable
data class PhoneVerify(val phone: String, val code: String)

@Serializable
data class AvatarIn(val image: String)

@Serializable
data class PushSubscriptionRequest(val subscription: JsonObject? = null)

// ---------------------------------------------------------------- hobbies

@Serializable
data class HobbyIn(
    val activity: String,
    val mood: String,
    val confidence: Double = 1.0,
    val days: List<String> = listOf("DAILY"),
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    @SerialName("source_sentence") val sourceSentence: String = "",
    @SerialName("notifications_on") val notificationsOn: Boolean = true,
)

@Serializable
data class HobbyOut(
    val id: Long? = null,
    val activity: String,
    val mood: String,
    val confidence: Double = 1.0,
    val days: List<String> = listOf("DAILY"),
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    @SerialName("source_sentence") val sourceSentence: String = "",
    @SerialName("notifications_on") val notificationsOn: Boolean = true,
    @SerialName("user_confirmed") val userConfirmed: Boolean = false,
) {
    fun toInput(): HobbyIn = HobbyIn(
        activity, mood, confidence, days, startTime, endTime, sourceSentence, notificationsOn,
    )
}

@Serializable
data class HobbyPatch(
    val activity: String? = null,
    val mood: String? = null,
    val days: List<String>? = null,
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    @SerialName("notifications_on") val notificationsOn: Boolean? = null,
)

@Serializable
data class AnalyzeRequest(val text: String)

@Serializable
data class AnalyzeResponse(
    val hobbies: List<HobbyOut> = emptyList(),
    val unresolved: List<String> = emptyList(),
    @SerialName("processing_ms") val processingMs: Int = 0,
)

@Serializable
data class ConfirmRequest(
    val hobbies: List<HobbyIn>,
    @SerialName("raw_text") val rawText: String? = null,
)

@Serializable
data class ConfirmResponse(
    val hobbies: List<HobbyOut> = emptyList(),
    val playlists: List<PlaylistOut> = emptyList(),
)

// ---------------------------------------------------------------- tracks

@Serializable
data class Reason(val code: String = "", val text: String = "", val share: Double? = null)

/**
 * A catalogue song. Also used for RecommendedTrack (schemas.py subclasses TrackOut and adds
 * reason + factors), so those two fields are optional here.
 */
@Serializable
data class TrackOut(
    val id: Long,
    val title: String = "",
    val artist: String = "",
    val genre: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("audio_url") val audioUrl: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val playable: Boolean = false,
    val liked: Boolean = false,
    val source: String? = null,
    @SerialName("liked_at") val likedAt: String? = null,
    @SerialName("added_at") val addedAt: String? = null,
    @SerialName("played_at") val playedAt: String? = null,
    val languages: List<String> = emptyList(),
    val regions: List<String> = emptyList(),
    val styles: List<String> = emptyList(),
    val license: String? = null,
    val downloadable: Boolean = false,
    @SerialName("download_reason") val downloadReason: String? = null,
    @SerialName("license_url") val licenseUrl: String? = null,
    @SerialName("attribution_url") val attributionUrl: String? = null,
    val credit: String? = null,
    // RecommendedTrack extras
    val reason: Reason? = null,
    val factors: List<Reason> = emptyList(),
) {
    /** Playable means the server marked it so and there is an audio URL to stream. */
    val canPlay: Boolean get() = playable && !audioUrl.isNullOrBlank()

    /** Allowed to be saved on the phone. */
    val canDownload: Boolean get() = downloadable && !audioUrl.isNullOrBlank()
}

typealias RecommendedTrack = TrackOut

@Serializable
data class TrackPage(
    val tracks: List<TrackOut> = emptyList(),
    val total: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
)

@Serializable
data class GenreOut(val genre: String, @SerialName("track_count") val trackCount: Int = 0)

@Serializable
data class SearchResults(
    val tracks: List<TrackOut> = emptyList(),
    val artists: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val playlists: List<UserPlaylistOut> = emptyList(),
)

// ---------------------------------------------------------------- hobby playlists

@Serializable
data class PlaylistOut(
    val id: Long,
    @SerialName("hobby_id") val hobbyId: Long,
    val name: String,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("generated_at") val generatedAt: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
)

@Serializable
data class PlaylistDetail(
    val id: Long,
    @SerialName("hobby_id") val hobbyId: Long,
    val name: String,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("generated_at") val generatedAt: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val tracks: List<TrackOut> = emptyList(),
)

// ---------------------------------------------------------------- user playlists

@Serializable
data class UserPlaylistCreate(
    val name: String,
    val description: String? = null,
    @SerialName("track_ids") val trackIds: List<Long> = emptyList(),
)

@Serializable
data class UserPlaylistPatch(
    val name: String? = null,
    val description: String? = null,
    /** data:image/(jpeg|png|webp);base64,... ; "" clears the cover. */
    @SerialName("cover_image") val coverImage: String? = null,
)

@Serializable
data class UserPlaylistOut(
    val id: Long,
    val name: String,
    val description: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class UserPlaylistDetail(
    val id: Long,
    val name: String,
    val description: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val tracks: List<TrackOut> = emptyList(),
    @SerialName("share_token") val shareToken: String? = null,
)

@Serializable
data class TrackIds(@SerialName("track_ids") val trackIds: List<Long>)

@Serializable
data class ShareOut(val token: String)

@Serializable
data class SharedPlaylistOut(
    val name: String,
    val description: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("owner_name") val ownerName: String? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    val tracks: List<TrackOut> = emptyList(),
)

// ---------------------------------------------------------------- feedback

@Serializable
data class TrackFeedback(
    @SerialName("track_id") val trackId: Long,
    @SerialName("hobby_id") val hobbyId: Long? = null,
    /** like | dislike | skip | complete */
    val event: String,
    @SerialName("position_ms") val positionMs: Long? = null,
)

@Serializable
data class NotificationFeedback(
    @SerialName("hobby_id") val hobbyId: Long? = null,
    /** accepted | dismissed | ignored */
    val response: String,
)

// ---------------------------------------------------------------- preferences / me

@Serializable
data class PreferencesUpdate(
    @SerialName("age_group") val ageGroup: String? = null,
    val country: String? = null,
    @SerialName("region_code") val regionCode: String? = null,
    val city: String? = null,
    val languages: List<String>? = null,
    val genres: List<String>? = null,
    val artists: List<String>? = null,
    @SerialName("regional_styles") val regionalStyles: List<String>? = null,
    @SerialName("listening_times") val listeningTimes: List<String>? = null,
    @SerialName("listening_contexts") val listeningContexts: List<String>? = null,
    @SerialName("personalisation_on") val personalisationOn: Boolean? = null,
    @SerialName("onboarding_step") val onboardingStep: Int? = null,
    val complete: Boolean = false,
)

@Serializable
data class ListeningTotals(val plays: Int = 0, val seconds: Long = 0, val since: String? = null)

@Serializable
data class PreferencesOut(
    @SerialName("age_group") val ageGroup: String? = null,
    val country: String? = null,
    @SerialName("region_code") val regionCode: String? = null,
    val city: String? = null,
    val languages: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    @SerialName("regional_styles") val regionalStyles: List<String> = emptyList(),
    @SerialName("listening_times") val listeningTimes: List<String> = emptyList(),
    @SerialName("listening_contexts") val listeningContexts: List<String> = emptyList(),
    @SerialName("personalisation_on") val personalisationOn: Boolean = true,
    @SerialName("personalisation_effective") val personalisationEffective: Boolean = true,
    @SerialName("personalisation_locked") val personalisationLocked: String? = null,
    @SerialName("onboarding_step") val onboardingStep: Int = 0,
    @SerialName("onboarding_completed") val onboardingCompleted: Boolean = false,
    val listening: ListeningTotals = ListeningTotals(),
)

@Serializable
data class ListeningEventIn(
    @SerialName("client_id") val clientId: String,
    @SerialName("track_id") val trackId: Long,
    /** ISO-8601 with offset. */
    @SerialName("started_at") val startedAt: String,
    val seconds: Int,
    /** complete | skip | partial | stopped */
    val outcome: String,
    val context: String? = null,
    val offline: Boolean = false,
)

@Serializable
data class ListeningEventsIn(val events: List<ListeningEventIn>)

@Serializable
data class ListeningEventsOut(val received: Int = 0, val stored: Int = 0, val reason: String? = null)

@Serializable
data class HistoryCleared(
    @SerialName("listening_events") val listeningEvents: Int = 0,
    @SerialName("recently_played") val recentlyPlayed: Int = 0,
    val feedback: Int = 0,
    @SerialName("recommendation_runs") val recommendationRuns: Int = 0,
    @SerialName("daily_playlists") val dailyPlaylists: Int = 0,
)

// ---------------------------------------------------------------- recommendations

@Serializable
data class Mix(
    val key: String,
    val title: String = "",
    val subtitle: String = "",
    val now: Boolean = false,
    val tracks: List<RecommendedTrack> = emptyList(),
)

@Serializable
data class RecommendationsOut(
    @SerialName("for_date") val forDate: String = "",
    val personalised: Boolean = false,
    @SerialName("locked_reason") val lockedReason: String? = null,
    val needs: String? = null,
    val collections: List<Mix> = emptyList(),
)

@Serializable
data class DailyOut(
    @SerialName("for_date") val forDate: String = "",
    val playlists: List<Mix> = emptyList(),
)

@Serializable
data class RecoFeedbackIn(
    @SerialName("track_id") val trackId: Long,
    /** not_interested | more_like_this */
    val signal: String,
    val undo: Boolean = false,
)

@Serializable
data class RecoReset(
    @SerialName("recommendation_runs") val recommendationRuns: Int = 0,
    @SerialName("recommendation_feedback") val recommendationFeedback: Int = 0,
    @SerialName("daily_playlists") val dailyPlaylists: Int = 0,
)

// ---------------------------------------------------------------- insights

@Serializable
data class Share(val key: String = "", val label: String = "", val seconds: Long = 0, val share: Double = 0.0)

@Serializable
data class ArtistPlays(val name: String, val plays: Int = 0, val seconds: Long = 0)

@Serializable
data class TrackPlays(val track: TrackOut, val plays: Int = 0, val seconds: Long = 0)

@Serializable
data class MonthTotal(val month: String, val seconds: Long = 0, val plays: Int = 0)

@Serializable
data class InsightTotals(
    val seconds: Long = 0,
    val plays: Int = 0,
    val tracks: Int = 0,
    val artists: Int = 0,
    val completes: Int = 0,
    val skips: Int = 0,
    @SerialName("days_active") val daysActive: Int = 0,
)

@Serializable
data class InsightsOut(
    val period: String = "30d",
    val since: String? = null,
    val timezone: String = "",
    val totals: InsightTotals = InsightTotals(),
    @SerialName("top_tracks") val topTracks: List<TrackPlays> = emptyList(),
    @SerialName("top_artists") val topArtists: List<ArtistPlays> = emptyList(),
    val genres: List<Share> = emptyList(),
    val languages: List<Share> = emptyList(),
    @SerialName("untagged_language_seconds") val untaggedLanguageSeconds: Long = 0,
    val regions: List<Share> = emptyList(),
    @SerialName("untagged_region_seconds") val untaggedRegionSeconds: Long = 0,
    val hours: List<Long> = emptyList(),
    val weekdays: List<Long> = emptyList(),
    val months: List<MonthTotal> = emptyList(),
    @SerialName("recap_months") val recapMonths: List<String> = emptyList(),
)

@Serializable
data class RecapOut(
    val month: String,
    val label: String = "",
    val title: String = "",
    val totals: InsightTotals = InsightTotals(),
    @SerialName("top_tracks") val topTracks: List<TrackPlays> = emptyList(),
    @SerialName("top_artists") val topArtists: List<ArtistPlays> = emptyList(),
    val genres: List<Share> = emptyList(),
    val languages: List<Share> = emptyList(),
    val regions: List<Share> = emptyList(),
    val hours: List<Long> = emptyList(),
    val weekdays: List<Long> = emptyList(),
    @SerialName("new_artists") val newArtists: List<String> = emptyList(),
    @SerialName("new_artist_count") val newArtistCount: Int = 0,
    @SerialName("busiest_weekday") val busiestWeekday: String? = null,
    @SerialName("peak_hour") val peakHour: Int? = null,
    @SerialName("top_genre") val topGenre: String? = null,
    @SerialName("top_language") val topLanguage: String? = null,
    @SerialName("top_artist") val topArtist: String? = null,
    @SerialName("top_track_title") val topTrackTitle: String? = null,
)

// ---------------------------------------------------------------- notifications / recent items

@Serializable
data class NotificationOut(
    val id: Long,
    val kind: String = "",
    val title: String = "",
    val body: String? = null,
    val link: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("read_at") val readAt: String? = null,
) {
    val unread: Boolean get() = readAt == null
}

@Serializable
data class NotificationsOut(val unread: Int = 0, val items: List<NotificationOut> = emptyList())

@Serializable
data class UnreadOut(val unread: Int = 0)

@Serializable
data class RecentItem(
    /** track | collection */
    val type: String,
    val track: TrackOut? = null,
    val key: String? = null,
    val title: String? = null,
    val subtitle: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val link: String? = null,
    val icon: String? = null,
)

// ---------------------------------------------------------------- reference

@Serializable
data class RefOption(
    val key: String? = null,
    val code: String? = null,
    val label: String = "",
    val native: String? = null,
    val type: String? = null,
) {
    /** The value the server expects back (key for most lists, code for languages/regions). */
    val value: String get() = key ?: code ?: label
}

@Serializable
data class ReferenceOut(
    @SerialName("age_groups") val ageGroups: List<RefOption> = emptyList(),
    val countries: List<RefOption> = emptyList(),
    val regions: Map<String, List<RefOption>> = emptyMap(),
    val languages: List<RefOption> = emptyList(),
    val genres: List<RefOption> = emptyList(),
    @SerialName("regional_styles") val regionalStyles: List<RefOption> = emptyList(),
    @SerialName("listening_times") val listeningTimes: List<RefOption> = emptyList(),
    @SerialName("listening_contexts") val listeningContexts: List<RefOption> = emptyList(),
    @SerialName("onboarding_steps") val onboardingSteps: Int = 4,
)

// ---------------------------------------------------------------- regional

@Serializable
data class RegionCount(
    val code: String,
    val label: String = "",
    /** state | union_territory */
    val type: String = "state",
    val tracks: Int = 0,
)

@Serializable
data class TagCount(val key: String, val label: String = "", val tracks: Int = 0)

@Serializable
data class RegionalOverview(
    val country: String = "IN",
    val total: Int = 0,
    val regions: List<RegionCount> = emptyList(),
    val languages: List<TagCount> = emptyList(),
    val styles: List<TagCount> = emptyList(),
)

@Serializable
data class RegionalSearch(
    val regions: List<RegionCount> = emptyList(),
    val tracks: List<TrackOut> = emptyList(),
)

@Serializable
data class RegionalSection(
    val key: String,
    val title: String = "",
    val reason: String = "",
    val tracks: List<TrackOut> = emptyList(),
)

// ---------------------------------------------------------------- internal

@Serializable
data class VapidKeyOut(@SerialName("public_key") val publicKey: String = "")

@Serializable
data class TickOut(
    val checked: Int = 0,
    val sent: Int = 0,
    val suppressed: Int = 0,
    val failed: Int = 0,
    val reasons: List<JsonElement> = emptyList(),
)

// ---------------------------------------------------------------- recordings

@Serializable
data class RecordingIn(
    val title: String,
    @SerialName("duration_ms") val durationMs: Long,
    /** ISO-8601 with offset. */
    @SerialName("recorded_at") val recordedAt: String,
    /** cleaned | original */
    val preferred: String = "cleaned",
    val processing: JsonObject = JsonObject(emptyMap()),
    val peaks: List<Double> = emptyList(),
)

@Serializable
data class RecordingPatch(val title: String? = null, val preferred: String? = null)

@Serializable
data class RecordingFileOut(val mime: String = "", val size: Long = 0, val url: String = "")

@Serializable
data class RecordingOut(
    val id: Long,
    val title: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
    @SerialName("recorded_at") val recordedAt: String = "",
    @SerialName("created_at") val createdAt: String = "",
    val preferred: String = "cleaned",
    val processing: JsonObject = JsonObject(emptyMap()),
    val peaks: List<Double> = emptyList(),
    val versions: Map<String, RecordingFileOut> = emptyMap(),
    val ready: Boolean = false,
) {
    /** The version to play: the preferred one if uploaded, else whichever exists. */
    val playable: RecordingFileOut? get() = versions[preferred] ?: versions.values.firstOrNull()
}

@Serializable
data class RecordingsOut(
    val items: List<RecordingOut> = emptyList(),
    @SerialName("used_bytes") val usedBytes: Long = 0,
    @SerialName("quota_bytes") val quotaBytes: Long = 0,
    @SerialName("max_file_bytes") val maxFileBytes: Long = 0,
    @SerialName("max_minutes") val maxMinutes: Int = 10,
)
