package com.tunemate.app.core.net

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer
import java.io.File
import java.net.URLEncoder

/**
 * Typed calls for every backend route (research/01-backend.md §1, 77 routes). Every function
 * throws [ApiException] on failure. Paths are relative to /api/v1 unless noted.
 */
class Api(val client: ApiClient) {

    // ================================================================ health (no prefix)

    /** GET /health */
    suspend fun health(): HealthOut = client.get(client.baseRoot + "/health", auth = false)

    // ================================================================ auth (16)

    /** POST /auth/register/start (202 code sent, or 201 with a token when mail is off) */
    suspend fun registerStart(body: RegisterRequest): SignupStarted = client.post("/auth/register/start", body, auth = false)

    /** POST /auth/register/verify */
    suspend fun registerVerify(email: String, code: String): TokenResponse =
        client.post("/auth/register/verify", VerifyRequest(email, code), auth = false)

    /** POST /auth/register/resend */
    suspend fun registerResend(email: String): SignupStarted =
        client.post("/auth/register/resend", ResendRequest(email), auth = false)

    /** POST /auth/register (one step; 403 VERIFICATION_REQUIRED when mail is on) */
    suspend fun register(body: RegisterRequest): TokenResponse = client.post("/auth/register", body, auth = false)

    /** GET /auth/methods */
    suspend fun authMethods(): AuthMethods = client.get("/auth/methods", auth = false, cached = true)

    /** POST /auth/code/start */
    suspend fun codeStart(body: CodeStart): CodeSent = client.post("/auth/code/start", body, auth = false)

    /** POST /auth/code/verify */
    suspend fun codeVerify(body: CodeVerify): TokenResponse = client.post("/auth/code/verify", body, auth = false)

    /** POST /auth/me/phone/start */
    suspend fun phoneStart(phone: String, channel: String = "sms"): CodeSent =
        client.post("/auth/me/phone/start", PhoneStart(phone, channel))

    /** POST /auth/me/phone/verify */
    suspend fun phoneVerify(phone: String, code: String): UserOut =
        client.post("/auth/me/phone/verify", PhoneVerify(phone, code))

    /** PUT /auth/me/avatar (data URL, jpeg/png/webp, at most 400 000 chars) */
    suspend fun setAvatar(dataUrl: String): UserOut = client.put("/auth/me/avatar", AvatarIn(dataUrl))

    /** DELETE /auth/me/avatar */
    suspend fun removeAvatar(): UserOut = client.delete("/auth/me/avatar")

    /** DELETE /auth/me/phone */
    suspend fun removePhone(): UserOut = client.delete("/auth/me/phone")

    /** POST /auth/login */
    suspend fun login(email: String, password: String): TokenResponse =
        client.post("/auth/login", LoginRequest(email, password), auth = false)

    /** GET /auth/me */
    suspend fun me(): UserOut = client.get("/auth/me")

    /** PATCH /auth/me */
    suspend fun updateMe(body: UserUpdate): UserOut = client.patch("/auth/me", body)

    /** PATCH /auth/push-subscription (web push only; listed for completeness, 204) */
    suspend fun setPushSubscription(subscription: JsonObject?) {
        client.patch<PushSubscriptionRequest, Unit>("/auth/push-subscription", PushSubscriptionRequest(subscription))
    }

    // ================================================================ hobbies (5)

    /** POST /hobbies/analyze (saves nothing) */
    suspend fun analyzeHobbies(text: String): AnalyzeResponse = client.post("/hobbies/analyze", AnalyzeRequest(text))

    /** POST /hobbies/confirm */
    suspend fun confirmHobbies(hobbies: List<HobbyIn>, rawText: String? = null): ConfirmResponse =
        client.post("/hobbies/confirm", ConfirmRequest(hobbies, rawText))

    /** GET /hobbies */
    suspend fun hobbies(): List<HobbyOut> = client.get("/hobbies", cached = true)

    /** PATCH /hobbies/{id} */
    suspend fun patchHobby(id: Long, patch: HobbyPatch): HobbyOut = client.patch("/hobbies/$id", patch)

    /** DELETE /hobbies/{id} */
    suspend fun deleteHobby(id: Long) {
        client.delete<Unit>("/hobbies/$id")
    }

    // ================================================================ hobby playlists (3)

    /** GET /playlists */
    suspend fun hobbyPlaylists(fresh: Boolean = false): List<PlaylistOut> = client.get("/playlists", cached = true, fresh = fresh)

    /** GET /playlists/{id} */
    suspend fun hobbyPlaylist(id: Long, fresh: Boolean = false): PlaylistDetail = client.get("/playlists/$id", cached = true, fresh = fresh)

    /** POST /playlists/{id}/refresh */
    suspend fun refreshHobbyPlaylist(id: Long): PlaylistDetail = client.postEmpty("/playlists/$id/refresh")

    // ================================================================ tracks (2, legacy)

    /** GET /tracks/{id}/stream: returns the 302 Location (the player streams audio_url directly). */
    suspend fun trackStreamLocation(trackId: Long): String? = client.redirectLocation("/tracks/$trackId/stream")

    /** GET /search?q=&limit= (legacy title/artist search) */
    suspend fun legacySearch(q: String, limit: Int = 30): List<TrackOut> =
        client.get("/search", mapOf("q" to q, "limit" to limit))

    // ================================================================ feedback (2)

    /** POST /feedback/track */
    suspend fun trackFeedback(body: TrackFeedback) {
        client.post<TrackFeedback, Unit>("/feedback/track", body)
    }

    /** POST /feedback/notification */
    suspend fun notificationFeedback(hobbyId: Long?, response: String) {
        client.post<NotificationFeedback, Unit>("/feedback/notification", NotificationFeedback(hobbyId, response))
    }

    // ================================================================ catalogue (4)

    /** GET /catalogue/tracks */
    suspend fun catalogueTracks(
        q: String? = null,
        genre: String? = null,
        sort: String = "recent",
        playableOnly: Boolean = false,
        limit: Int = 50,
        offset: Int = 0,
    ): TrackPage = client.get(
        "/catalogue/tracks",
        mapOf(
            "q" to q?.takeIf { it.isNotBlank() }, "genre" to genre, "sort" to sort,
            "playable_only" to playableOnly, "limit" to limit, "offset" to offset,
        ),
        cached = true,
    )

    /** GET /catalogue/genres */
    suspend fun genres(playableOnly: Boolean = true, minimum: Int = 3): List<GenreOut> =
        client.get("/catalogue/genres", mapOf("playable_only" to playableOnly, "minimum" to minimum), cached = true)

    /** GET /catalogue/mood/{mood} */
    suspend fun moodTracks(mood: String, limit: Int = 50): List<TrackOut> =
        client.get("/catalogue/mood/${enc(mood)}", mapOf("limit" to limit))

    /** GET /catalogue/search/all */
    suspend fun searchAll(q: String, limit: Int = 20): SearchResults =
        client.get("/catalogue/search/all", mapOf("q" to q, "limit" to limit))

    // ================================================================ library (15)

    /** GET /library/likes */
    suspend fun likes(limit: Int = 500, offset: Int = 0): List<TrackOut> =
        client.get("/library/likes", mapOf("limit" to limit, "offset" to offset))

    /** PUT /library/likes/{id} */
    suspend fun like(trackId: Long) {
        client.putEmpty<Unit>("/library/likes/$trackId")
    }

    /** DELETE /library/likes/{id} */
    suspend fun unlike(trackId: Long) {
        client.delete<Unit>("/library/likes/$trackId")
    }

    /** GET /library/playlists */
    suspend fun userPlaylists(fresh: Boolean = false): List<UserPlaylistOut> = client.get("/library/playlists", cached = true, fresh = fresh)

    /** POST /library/playlists */
    suspend fun createPlaylist(body: UserPlaylistCreate): UserPlaylistDetail = client.post("/library/playlists", body)

    /** GET /library/playlists/{id} */
    suspend fun userPlaylist(id: Long, fresh: Boolean = false): UserPlaylistDetail = client.get("/library/playlists/$id", cached = true, fresh = fresh)

    /** PATCH /library/playlists/{id} */
    suspend fun patchPlaylist(id: Long, patch: UserPlaylistPatch): UserPlaylistDetail =
        client.patch("/library/playlists/$id", patch)

    /** DELETE /library/playlists/{id} */
    suspend fun deletePlaylist(id: Long) {
        client.delete<Unit>("/library/playlists/$id")
    }

    /** POST /library/playlists/{id}/tracks (duplicates skipped) */
    suspend fun addPlaylistTracks(id: Long, trackIds: List<Long>): UserPlaylistDetail =
        client.post("/library/playlists/$id/tracks", TrackIds(trackIds))

    /** DELETE /library/playlists/{id}/tracks/{trackId} */
    suspend fun removePlaylistTrack(id: Long, trackId: Long): UserPlaylistDetail =
        client.delete("/library/playlists/$id/tracks/$trackId")

    /** PUT /library/playlists/{id}/order */
    suspend fun reorderPlaylist(id: Long, trackIds: List<Long>): UserPlaylistDetail =
        client.put("/library/playlists/$id/order", TrackIds(trackIds))

    /** POST /library/playlists/{id}/share */
    suspend fun sharePlaylist(id: Long): ShareOut = client.postEmpty("/library/playlists/$id/share")

    /** DELETE /library/playlists/{id}/share */
    suspend fun revokeShare(id: Long) {
        client.delete<Unit>("/library/playlists/$id/share")
    }

    /** GET /library/recent (limit 1-50) */
    suspend fun recent(limit: Int = 50): List<TrackOut> = client.get("/library/recent", mapOf("limit" to limit.coerceIn(1, 50)))

    /** POST /library/recent/{id} (play start) */
    suspend fun logRecentPlay(trackId: Long) {
        client.postEmpty<Unit>("/library/recent/$trackId")
    }

    // ================================================================ shared (1)

    /** GET /shared/{token} (no auth) */
    suspend fun sharedPlaylist(token: String): SharedPlaylistOut = client.get("/shared/${enc(token)}", auth = false)

    // ================================================================ me (15)

    /** GET /me/preferences */
    suspend fun preferences(): PreferencesOut = client.get("/me/preferences")

    /** PATCH /me/preferences (only sent fields change) */
    suspend fun updatePreferences(body: PreferencesUpdate): PreferencesOut = client.patch("/me/preferences", body)

    /** PATCH /me/preferences with a raw object, for sending explicit nulls (null clears an answer). */
    suspend fun updatePreferencesRaw(body: JsonObject): PreferencesOut =
        client.request("PATCH", "/me/preferences", client.jsonBody(body), serializer<PreferencesOut>())

    /** POST /me/listening-events (1-100 per batch) */
    suspend fun postListeningEvents(events: List<ListeningEventIn>): ListeningEventsOut =
        client.post("/me/listening-events", ListeningEventsIn(events))

    /** GET /me/recommendations */
    suspend fun recommendations(): RecommendationsOut = client.get("/me/recommendations", cached = true)

    /** POST /me/recommendations/feedback */
    suspend fun recoFeedback(trackId: Long, signal: String, undo: Boolean = false) {
        client.post<RecoFeedbackIn, Unit>("/me/recommendations/feedback", RecoFeedbackIn(trackId, signal, undo))
    }

    /** DELETE /me/recommendations */
    suspend fun resetRecommendations(): RecoReset = client.delete("/me/recommendations")

    /** GET /me/daily */
    suspend fun daily(): DailyOut = client.get("/me/daily", cached = true)

    /** GET /me/insights?period=7d|30d|365d|all */
    suspend fun insights(period: String = "30d"): InsightsOut = client.get("/me/insights", mapOf("period" to period))

    /** GET /me/insights/recap/{YYYY-MM} (404 NO_RECAP under 5 plays) */
    suspend fun recap(month: String): RecapOut = client.get("/me/insights/recap/${enc(month)}")

    /** GET /me/notifications */
    suspend fun notifications(): NotificationsOut = client.get("/me/notifications")

    /** GET /me/notifications/unread */
    suspend fun unreadCount(): UnreadOut = client.get("/me/notifications/unread")

    /** POST /me/notifications/{id}/read */
    suspend fun markNotificationRead(id: Long): UnreadOut = client.postEmpty("/me/notifications/$id/read")

    /** POST /me/notifications/read-all */
    suspend fun markAllNotificationsRead(): UnreadOut = client.postEmpty("/me/notifications/read-all")

    /** GET /me/recent-items ("Jump back in", up to 8) */
    suspend fun recentItems(): List<RecentItem> = client.get("/me/recent-items")

    /** DELETE /me/listening-history */
    suspend fun clearListeningHistory(): HistoryCleared = client.delete("/me/listening-history")

    // ================================================================ reference (1)

    /** GET /reference (static lists for onboarding) */
    suspend fun reference(): ReferenceOut = client.get("/reference", auth = false, cached = true)

    // ================================================================ regional (4)

    /** GET /regional/{country}/overview */
    suspend fun regionalOverview(country: String = "IN", region: String? = null): RegionalOverview =
        client.get("/regional/$country/overview", mapOf("region" to region?.takeIf { it.isNotBlank() }), cached = true)

    /** GET /regional/{country}/tracks */
    suspend fun regionalTracks(
        country: String = "IN",
        region: String? = null,
        language: String? = null,
        style: String? = null,
        q: String? = null,
        limit: Int = 40,
        offset: Int = 0,
    ): TrackPage = client.get(
        "/regional/$country/tracks",
        mapOf(
            "region" to region?.takeIf { it.isNotBlank() }, "language" to language?.takeIf { it.isNotBlank() },
            "style" to style?.takeIf { it.isNotBlank() }, "q" to q?.takeIf { it.isNotBlank() },
            "limit" to limit, "offset" to offset,
        ),
        cached = true,
    )

    /** GET /regional/{country}/search */
    suspend fun regionalSearch(q: String, country: String = "IN"): RegionalSearch =
        client.get("/regional/$country/search", mapOf("q" to q))

    /** GET /regional/for-you */
    suspend fun regionalForYou(): List<RegionalSection> = client.get("/regional/for-you", cached = true)

    // ================================================================ internal (2)

    /** GET /push/vapid-public-key (web push only) */
    suspend fun vapidPublicKey(): VapidKeyOut = client.get("/push/vapid-public-key", auth = false)

    /** POST /internal/tick (needs the X-Tick-Secret; not used by the app, listed for completeness) */
    suspend fun internalTick(secret: String): TickOut {
        return client.request(
            "POST", "/internal/tick", ApiClient.EMPTY_BODY, serializer<TickOut>(), auth = false,
            client = client.http.newBuilder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("X-Tick-Secret", secret).build())
            }.build(),
        )
    }

    // ================================================================ recordings (6)

    /** GET /me/recordings */
    suspend fun recordings(): RecordingsOut = client.get("/me/recordings")

    /** POST /me/recordings (metadata first, then upload each version) */
    suspend fun createRecording(body: RecordingIn): RecordingOut = client.post("/me/recordings", body)

    /** PUT /me/recordings/{id}/files/{original|cleaned} with a raw audio body and progress. */
    suspend fun uploadRecordingFile(
        id: Long,
        version: String,
        file: File,
        contentType: String = "audio/mp4",
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): RecordingOut = client.upload("PUT", "/me/recordings/$id/files/$version", file, contentType, serializer(), onProgress)

    /** PATCH /me/recordings/{id} */
    suspend fun patchRecording(id: Long, patch: RecordingPatch): RecordingOut = client.patch("/me/recordings/$id", patch)

    /** DELETE /me/recordings/{id} */
    suspend fun deleteRecording(id: Long) {
        client.delete<Unit>("/me/recordings/$id")
    }

    /**
     * GET /recordings/{id}/audio/{version}?t=<signed> : the server returns a relative signed URL in
     * RecordingOut.versions.*.url; this makes it absolute for the player.
     */
    fun recordingAudioUrl(signedRelativeUrl: String): String = client.url(signedRelativeUrl)

    /** GET /recordings/{id}/audio/{version}?t=... downloaded to a file (e.g. for sharing or caching). */
    suspend fun downloadRecordingAudio(signedRelativeUrl: String, dest: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): Long =
        client.downloadTo(signedRelativeUrl, dest, auth = false, onProgress = onProgress)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        /** Every backend route this class covers (method + path). Checked by ApiCoverageTest. */
        val ENDPOINTS: List<String> = listOf(
            "GET /health",
            // auth
            "POST /auth/register/start", "POST /auth/register/verify", "POST /auth/register/resend",
            "POST /auth/register", "GET /auth/methods", "POST /auth/code/start", "POST /auth/code/verify",
            "POST /auth/me/phone/start", "POST /auth/me/phone/verify", "PUT /auth/me/avatar",
            "DELETE /auth/me/avatar", "DELETE /auth/me/phone", "POST /auth/login", "GET /auth/me",
            "PATCH /auth/me", "PATCH /auth/push-subscription",
            // hobbies
            "POST /hobbies/analyze", "POST /hobbies/confirm", "GET /hobbies", "PATCH /hobbies/{id}",
            "DELETE /hobbies/{id}",
            // hobby playlists
            "GET /playlists", "GET /playlists/{id}", "POST /playlists/{id}/refresh",
            // tracks
            "GET /tracks/{id}/stream", "GET /search",
            // feedback
            "POST /feedback/track", "POST /feedback/notification",
            // catalogue
            "GET /catalogue/tracks", "GET /catalogue/genres", "GET /catalogue/mood/{mood}", "GET /catalogue/search/all",
            // library
            "GET /library/likes", "PUT /library/likes/{id}", "DELETE /library/likes/{id}",
            "GET /library/playlists", "POST /library/playlists", "GET /library/playlists/{id}",
            "PATCH /library/playlists/{id}", "DELETE /library/playlists/{id}",
            "POST /library/playlists/{id}/tracks", "DELETE /library/playlists/{id}/tracks/{trackId}",
            "PUT /library/playlists/{id}/order", "POST /library/playlists/{id}/share",
            "DELETE /library/playlists/{id}/share", "GET /library/recent", "POST /library/recent/{id}",
            // shared
            "GET /shared/{token}",
            // me
            "GET /me/preferences", "PATCH /me/preferences", "POST /me/listening-events",
            "GET /me/recommendations", "POST /me/recommendations/feedback", "DELETE /me/recommendations",
            "GET /me/daily", "GET /me/insights", "GET /me/insights/recap/{month}", "GET /me/notifications",
            "GET /me/notifications/unread", "POST /me/notifications/{id}/read", "POST /me/notifications/read-all",
            "GET /me/recent-items", "DELETE /me/listening-history",
            // reference
            "GET /reference",
            // regional
            "GET /regional/{country}/overview", "GET /regional/{country}/tracks",
            "GET /regional/{country}/search", "GET /regional/for-you",
            // internal
            "GET /push/vapid-public-key", "POST /internal/tick",
            // recordings
            "GET /me/recordings", "POST /me/recordings", "PUT /me/recordings/{id}/files/{version}",
            "PATCH /me/recordings/{id}", "DELETE /me/recordings/{id}", "GET /recordings/{id}/audio/{version}",
        )
    }
}
