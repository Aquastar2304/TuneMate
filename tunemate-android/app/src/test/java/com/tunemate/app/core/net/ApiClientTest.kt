package com.tunemate.app.core.net

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ApiClientTest {
    private lateinit var server: MockWebServer
    private var token: String? = "tok-123"
    private var endedReason: String? = null
    private var endedToken: String? = null

    private fun client(waker: ServerWake? = null, readTimeoutMs: Long = 2_000) = ApiClient(
        baseUrl = server.url("/").toString(),
        tokenProvider = { token },
        onSessionEnded = { reason, sent -> endedReason = reason; endedToken = sent },
        http = OkHttpClient.Builder().readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS).build(),
        waker = waker,
    )

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        server.shutdown()
    }

    @Test fun sendsBearerTokenAndPrefixesPath() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":1,"email":"a@b.c","timezone":"Asia/Kolkata"}"""))
        val user = Api(client()).me()
        assertEquals(1L, user.id)
        val req = server.takeRequest()
        assertEquals("/api/v1/auth/me", req.path)
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))
    }

    @Test fun noAuthHeaderForPublicCalls() = runTest {
        server.enqueue(MockResponse().setBody("""{"password":true,"email_code":true,"phone_code":false}"""))
        val methods = Api(client()).authMethods()
        assertTrue(methods.emailCode)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun unknownFieldsAreIgnoredAndMissingDefaulted() = runTest {
        server.enqueue(MockResponse().setBody("""[{"id":9,"title":"Song","artist":"A","brand_new_field":1}]"""))
        val tracks = Api(client()).recent()
        assertEquals(1, tracks.size)
        assertFalse(tracks[0].liked)
    }

    @Test fun errorEnvelopeBecomesApiException() = runTest {
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":{"code":"EMAIL_TAKEN","message":"That email is taken","status":409}}"""))
        try {
            Api(client()).register(RegisterRequest("a@b.c", "password1", "A"))
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals("EMAIL_TAKEN", e.code)
            assertEquals(409, e.status)
            assertTrue(e.message.isNotBlank())
        }
    }

    @Test fun sessionCodesSignOut() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"code":"TOKEN_EXPIRED","message":"expired","status":401}}"""))
        try {
            Api(client()).me()
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.isSessionEnded)
            assertEquals(ApiException.SESSION_ENDED_MESSAGE, e.message)
        }
        assertEquals(ApiException.SESSION_ENDED_MESSAGE, endedReason)
        assertEquals("tok-123", endedToken)
    }

    @Test fun a401ForARequestWithoutATokenNeverEndsTheSession() = runTest {
        // Sent before the sign-in finished storing its token (QA screens D1): the 401 is about no
        // session at all and must not wipe the one that was just saved.
        token = null
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"code":"NOT_AUTHENTICATED","message":"no","status":401}}"""))
        try {
            Api(client()).hobbies()
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals(401, e.status)
        }
        assertNull(endedReason)
    }

    @Test fun bodyThatBreaksMidReadIsAnApiExceptionNotARawIoException() = runTest {
        server.enqueue(
            MockResponse().setBody("[" + "{\"id\":1,\"title\":\"x\"},".repeat(20_000) + "]")
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )
        try {
            Api(client()).recent()
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.toString(), e.isOffline || e.isWaking || e.code == ApiException.UNEXPECTED)
        }
    }

    @Test fun invalidCredentialsDoNotSignOut() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"code":"INVALID_CREDENTIALS","message":"Wrong","status":401}}"""))
        try {
            Api(client()).login("a@b.c", "nope")
            fail()
        } catch (e: ApiException) {
            assertFalse(e.isSessionEnded)
        }
        assertNull(endedReason)
    }

    @Test fun bare503IsServerWaking() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("<html>Service Unavailable</html>"))
        try {
            Api(client()).me()
            fail()
        } catch (e: ApiException) {
            assertTrue(e.isWaking)
        }
    }

    @Test fun other5xxWithoutEnvelopeIsUnexpected() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("oops"))
        try {
            Api(client()).me()
            fail()
        } catch (e: ApiException) {
            assertEquals(ApiException.UNEXPECTED, e.code)
            assertEquals(500, e.status)
        }
    }

    @Test fun wakingRetriesOnceAfterWake() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setBody("Bad gateway"))
        server.enqueue(MockResponse().setBody("""{"unread":3}"""))
        var checks = 0
        val waker = ServerWake(check = { checks++; true })
        val result = Api(client(waker)).unreadCount()
        assertEquals(3, result.unread)
        assertEquals(1, checks)
        assertEquals(2, server.requestCount)
    }

    @Test fun timeoutIsWaking() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        try {
            Api(client(readTimeoutMs = 300)).me()
            fail()
        } catch (e: ApiException) {
            assertTrue(e.isWaking)
        }
    }

    @Test fun connectionFailureIsOffline() = runTest {
        val c = client()
        server.shutdown()
        try {
            Api(c).me()
            fail()
        } catch (e: ApiException) {
            assertTrue(e.isOffline)
        }
    }

    @Test fun noContentDecodesUnit() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        Api(client()).like(5)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/v1/library/likes/5", req.path)
    }

    @Test fun queryParametersAndNullsDropped() = runTest {
        server.enqueue(MockResponse().setBody("""{"tracks":[],"total":0,"limit":50,"offset":0}"""))
        Api(client()).catalogueTracks(q = "rain", genre = null)
        val path = server.takeRequest().path!!
        assertTrue(path, path.startsWith("/api/v1/catalogue/tracks?"))
        assertTrue(path.contains("q=rain"))
        assertFalse(path.contains("genre="))
    }

    @Test fun nullFieldsAreNotSentInBodies() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":1,"email":"a","timezone":"UTC"}"""))
        Api(client()).updateMe(UserUpdate(displayName = "Asha"))
        val body = server.takeRequest().body.readUtf8()
        assertEquals("""{"display_name":"Asha"}""", body)
    }

    @Test fun cachedGetIsServedFromMemoryUntilMutation() = runTest {
        server.enqueue(MockResponse().setBody("[]"))
        server.enqueue(MockResponse().setBody("""{"id":1,"name":"Mine","tracks":[]}"""))
        server.enqueue(MockResponse().setBody("""[{"id":1,"name":"Mine"}]"""))
        val api = Api(client())
        api.userPlaylists()
        api.userPlaylists()
        assertEquals(1, server.requestCount)
        api.createPlaylist(UserPlaylistCreate("Mine"))
        val after = api.userPlaylists()
        assertEquals(3, server.requestCount)
        assertEquals(1, after.size)
    }

    @Test fun healthIsOutsideThePrefix() = runTest {
        server.enqueue(MockResponse().setBody("""{"status":"ok","tracks":10}"""))
        assertEquals("ok", Api(client()).health().status)
        assertEquals("/health", server.takeRequest().path)
    }

    @Test fun recordingAudioUrlIsAbsolute() {
        val api = Api(client())
        val url = api.recordingAudioUrl("/api/v1/recordings/3/audio/cleaned?t=abc")
        assertEquals(server.url("/api/v1/recordings/3/audio/cleaned?t=abc").toString(), url)
    }

    // ---------------------------------------------------------------- replay safety

    @Test fun mutationThatTimedOutAfterSendingIsNotRepeated() = runTest {
        // The first POST reached the server (which was slow); repeating it would create twice.
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.enqueue(MockResponse().setBody("""{"id":1,"name":"Mine","tracks":[]}"""))
        var checks = 0
        val waker = ServerWake(check = { checks++; true })
        try {
            Api(client(waker, readTimeoutMs = 300)).createPlaylist(UserPlaylistCreate("Mine"))
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.isWaking)
        }
        assertEquals(1, server.requestCount)
        assertEquals(0, checks)
    }

    @Test fun mutationAnsweredByASleepingGatewayIsRepeatedAfterWake() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("<html>Service Unavailable</html>"))
        server.enqueue(MockResponse().setBody("""{"id":1,"name":"Mine","tracks":[]}"""))
        val waker = ServerWake(check = { true })
        val created = Api(client(waker)).createPlaylist(UserPlaylistCreate("Mine"))
        assertEquals(1L, created.id)
        assertEquals(2, server.requestCount)
    }

    @Test fun readThatTimedOutIsRepeatedAfterWake() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.enqueue(MockResponse().setBody("""{"unread":2}"""))
        var checks = 0
        val waker = ServerWake(check = { checks++; true })
        assertEquals(2, Api(client(waker, readTimeoutMs = 300)).unreadCount().unread)
        assertEquals(1, checks)
        assertEquals(2, server.requestCount)
    }

    @Test fun replayRules() {
        val timeout = ApiException.waking()
        val gateway = ApiException.waking(503)
        assertTrue(ApiClient.canReplay("GET", timeout, sent = true))
        assertTrue(ApiClient.canReplay("POST", timeout, sent = false))
        assertFalse(ApiClient.canReplay("POST", timeout, sent = true))
        assertFalse(ApiClient.canReplay("PUT", timeout, sent = true))
        assertFalse(ApiClient.canReplay("DELETE", timeout, sent = true))
        assertTrue(ApiClient.canReplay("PATCH", gateway, sent = true))
    }

    @Test fun anyServerAnswerClearsDown() = runTest {
        val waker = ServerWake(check = { false }, giveUpMs = 1)
        assertFalse(waker.wake())
        assertEquals(ServerWake.State.Down, waker.state.value)
        server.enqueue(MockResponse().setBody("""{"unread":0}"""))
        Api(client(waker)).unreadCount()
        assertEquals(ServerWake.State.Ready, waker.state.value)
    }

    @Test fun aSleepingGatewayAnswerDoesNotCountAsReady() = runTest {
        val waker = ServerWake(check = { false }, giveUpMs = 1)
        server.enqueue(MockResponse().setResponseCode(502).setBody("Bad gateway"))
        try {
            Api(client(waker)).unreadCount()
            fail()
        } catch (e: ApiException) {
            assertEquals(ApiException.SERVER_DOWN, e.code)
        }
        assertEquals(ServerWake.State.Down, waker.state.value)
    }
}
