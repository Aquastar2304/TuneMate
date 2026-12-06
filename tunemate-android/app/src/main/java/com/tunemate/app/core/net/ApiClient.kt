package com.tunemate.app.core.net

import com.tunemate.app.core.config.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin HTTP layer over OkHttp:
 * - adds `Authorization: Bearer <token>` from [tokenProvider],
 * - decodes JSON with [TuneJson] and the server error envelope into [ApiException],
 * - signs the user out ([onSessionEnded]) on 401 session codes, passing the token that request
 *   carried: a 401 for a token that is no longer the stored one (a request sent before a sign-in
 *   finished, or with the previous account's token) must not end the new session. A request that
 *   carried no token never ends a session. Body reads that fail mid-stream are mapped like any
 *   other network failure, so callers only ever see [ApiException],
 * - maps network failures to OFFLINE and timeouts / bare 502-504 to SERVER_WAKING, in which case it
 *   asks [waker] to wait for the server and retries once, but only when repeating the request is
 *   safe ([canReplay]): reads (GET/HEAD), or a request the server provably never processed (it was
 *   never sent, or the gateway answered a bare 502-504). A mutation that timed out after being sent
 *   may have been applied, so it is not repeated: SERVER_WAKING goes to the caller,
 * - tells [waker] the server is up after every successful response (clears Waking / Down),
 * - decodes JSON off the main thread (Dispatchers.Default),
 * - caches GETs that ask for it for [AppConfig.READ_CACHE_MS]; any mutation clears that area.
 */
class ApiClient(
    baseUrl: String,
    private val tokenProvider: suspend () -> String?,
    private val onSessionEnded: suspend (reason: String, sentToken: String) -> Unit,
    val http: OkHttpClient = defaultClient(),
    val json: Json = TuneJson,
    private val waker: ServerWake? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Server root without the API prefix (for /health). */
    val baseRoot: String = baseUrl.trimEnd('/')
    private val root: String get() = baseRoot
    val apiRoot: String = baseRoot + AppConfig.API_PREFIX
    private val cache = ResponseCache(AppConfig.READ_CACHE_MS, now)

    /** Absolute URL for an API path ("/auth/me"), or [path] itself when it is already absolute. */
    fun url(path: String): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith(AppConfig.API_PREFIX + "/") -> root + path
        else -> apiRoot + (if (path.startsWith("/")) path else "/$path")
    }

    fun clearCache() = cache.clear()

    // ------------------------------------------------------------------ typed helpers

    suspend inline fun <reified T> get(
        path: String,
        query: Map<String, Any?> = emptyMap(),
        auth: Boolean = true,
        cached: Boolean = false,
        fresh: Boolean = false,
    ): T = request("GET", path, null, serializer<T>(), query, auth, cached, fresh = fresh)

    suspend inline fun <reified B, reified T> post(path: String, body: B, auth: Boolean = true): T =
        request("POST", path, jsonBody(body), serializer<T>(), auth = auth)

    suspend inline fun <reified T> postEmpty(path: String, auth: Boolean = true): T =
        request("POST", path, EMPTY_BODY, serializer<T>(), auth = auth)

    suspend inline fun <reified B, reified T> put(path: String, body: B): T =
        request("PUT", path, jsonBody(body), serializer<T>())

    suspend inline fun <reified T> putEmpty(path: String): T =
        request("PUT", path, EMPTY_BODY, serializer<T>())

    suspend inline fun <reified B, reified T> patch(path: String, body: B): T =
        request("PATCH", path, jsonBody(body), serializer<T>())

    suspend inline fun <reified T> delete(path: String): T =
        request("DELETE", path, null, serializer<T>())

    inline fun <reified B> jsonBody(body: B): RequestBody =
        json.encodeToString(serializer<B>(), body).toRequestBody(JSON)

    // ------------------------------------------------------------------ core

    /** Sends one request and decodes the answer. Unit answers accept an empty body (204). */
    suspend fun <T> request(
        method: String,
        path: String,
        body: RequestBody?,
        deserializer: DeserializationStrategy<T>,
        query: Map<String, Any?> = emptyMap(),
        auth: Boolean = true,
        cached: Boolean = false,
        client: OkHttpClient = http,
        /** Skip the memory cache for this read (pull-to-refresh); the answer still refills it. */
        fresh: Boolean = false,
    ): T {
        val target = buildUrl(path, query)
        val cacheKey = target.toString()
        if (method == "GET" && cached && !fresh) {
            cache.get(cacheKey)?.let { return decodeOffMain(it, deserializer) }
        }
        val attempt = Attempt()
        val text = try {
            execute(method, target, body, auth, client, attempt)
        } catch (e: ApiException) {
            if (e.isWaking && waker != null && canReplay(method, e, attempt.sent)) {
                if (!waker.wake()) throw ApiException.down()
                execute(method, target, body, auth, client, Attempt())
            } else {
                throw e
            }
        }
        if (method == "GET") {
            if (cached) cache.put(cacheKey, text)
        } else {
            cache.invalidateArea(path)
        }
        return decodeOffMain(text, deserializer)
    }

    /** Large lists (search, recommendations) must not be parsed on the caller's (often main) thread. */
    private suspend fun <T> decodeOffMain(text: String, deserializer: DeserializationStrategy<T>): T =
        withContext(Dispatchers.Default) { decode(text, deserializer, 200) }

    /** Whether the request reached the wire (OkHttp started writing its headers). */
    private class Attempt {
        @Volatile var sent = false
    }

    /** Uploads [file] as the raw body with progress callbacks (bytesSent, total). */
    suspend fun <T> upload(
        method: String,
        path: String,
        file: File,
        contentType: String,
        deserializer: DeserializationStrategy<T>,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): T {
        val uploadClient = http.newBuilder()
            .writeTimeout(AppConfig.UPLOAD_WRITE_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(AppConfig.UPLOAD_WRITE_TIMEOUT_S, TimeUnit.SECONDS)
            .build()
        val body = ProgressRequestBody(file, contentType.toMediaType(), onProgress)
        return request(method, path, body, deserializer, client = uploadClient)
    }

    /** Streams a GET response to [dest] (atomic: .part then rename). Returns bytes written. */
    suspend fun downloadTo(
        path: String,
        dest: File,
        auth: Boolean = false,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Long = withContext(Dispatchers.IO) {
        val request = newRequest("GET", buildUrl(path, emptyMap()), null, auth)
        try {
            http.newCall(request).awaitUse { r -> writeBody(r, dest, onProgress) }
        } catch (e: IOException) {
            throw mapIo(e)
        }
    }

    private fun writeBody(r: Response, dest: File, onProgress: (Long, Long) -> Unit): Long {
            if (!r.isSuccessful) throw errorFrom(r.code, r.body?.string().orEmpty())
            val src = r.body ?: throw ApiException.unexpected(r.code)
            val total = src.contentLength()
            dest.parentFile?.mkdirs()
            val part = File(dest.path + ".part")
            var written = 0L
            part.sink().buffer().use { sink ->
                val source = src.source()
                val buffer = okio.Buffer()
                while (true) {
                    val read = source.read(buffer, 64 * 1024L)
                    if (read == -1L) break
                    sink.write(buffer, read)
                    written += read
                    onProgress(written, total)
                }
            }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) throw IOException("rename failed")
            return written
    }

    /** GET without following redirects; returns the Location header (used for the stream redirect). */
    suspend fun redirectLocation(path: String): String? = withContext(Dispatchers.IO) {
        val noRedirect = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
        val request = newRequest("GET", buildUrl(path, emptyMap()), null, true)
        try {
            noRedirect.newCall(request).awaitUse { r ->
                when {
                    r.code in 300..399 -> r.header("Location")
                    !r.isSuccessful -> throw errorFrom(r.code, r.body?.string().orEmpty())
                    else -> null
                }
            }
        } catch (e: IOException) {
            throw mapIo(e)
        }
    }

    // ------------------------------------------------------------------ internals

    private fun buildUrl(path: String, query: Map<String, Any?>): HttpUrl {
        val builder = url(path).toHttpUrl().newBuilder()
        query.forEach { (k, v) ->
            when (v) {
                null -> Unit
                is Iterable<*> -> v.filterNotNull().forEach { builder.addQueryParameter(k, it.toString()) }
                else -> builder.addQueryParameter(k, v.toString())
            }
        }
        return builder.build()
    }

    private suspend fun newRequest(method: String, url: HttpUrl, body: RequestBody?, auth: Boolean): Request =
        newRequest(method, url, body, if (auth) tokenProvider()?.takeIf { it.isNotBlank() } else null)

    private fun newRequest(method: String, url: HttpUrl, body: RequestBody?, token: String?): Request {
        val builder = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("User-Agent", AppConfig.userAgent)
            .method(method, body ?: if (method in BODY_METHODS) EMPTY_BODY else null)
        token?.let { builder.header("Authorization", "Bearer $it") }
        return builder.build()
    }

    private suspend fun execute(
        method: String,
        url: HttpUrl,
        body: RequestBody?,
        auth: Boolean,
        client: OkHttpClient,
        attempt: Attempt,
    ): String {
        val sentToken = if (auth) tokenProvider()?.takeIf { it.isNotBlank() } else null
        val request = newRequest(method, url, body, sentToken)
        // Shares the client's pools; only adds a listener that records whether the request was sent.
        val tracked = client.newBuilder()
            .eventListener(object : EventListener() {
                override fun requestHeadersStart(call: Call) {
                    attempt.sent = true
                }
            })
            .build()
        // Answer, body read and close all happen on IO in one non-suspending block, so a
        // cancellation can never leave the response open or close it on the main thread.
        // The body read can fail after the headers arrived (reset, stalled read): same mapping.
        val (code, text) = try {
            tracked.newCall(request).awaitUse { it.code to it.body?.string().orEmpty() }
        } catch (e: IOException) {
            throw mapIo(e)
        }
        // Any answer from the server itself (not a sleeping gateway) means it is awake.
        if (!isGatewayWaking(code, text)) waker?.markReady()
        if (code in 200..299) return text
        val error = errorFrom(code, text)
        if (error.isSessionEnded && sentToken != null) {
            onSessionEnded(ApiException.SESSION_ENDED_MESSAGE, sentToken)
            throw ApiException(error.code, ApiException.SESSION_ENDED_MESSAGE, 401)
        }
        throw error
    }

    private fun errorFrom(status: Int, text: String): ApiException {
        val envelope = try {
            if (text.isBlank()) null else json.decodeFromString(ErrorEnvelope.serializer(), text).error
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (envelope != null && envelope.code.isNotBlank()) {
            return ApiException(
                envelope.code,
                ApiException.friendly(envelope.code, envelope.message),
                if (envelope.status != 0) envelope.status else status,
            )
        }
        return if (status in WAKING_STATUSES) ApiException.waking(status) else ApiException.unexpected(status)
    }

    private fun isGatewayWaking(status: Int, text: String): Boolean =
        status in WAKING_STATUSES && errorFrom(status, text).isWaking

    private fun mapIo(e: IOException): ApiException = when (e) {
        is SocketTimeoutException -> ApiException.waking(cause = e)
        else -> ApiException.offline(e)
    }

    private fun <T> decode(text: String, deserializer: DeserializationStrategy<T>, status: Int): T {
        if (deserializer.descriptor.serialName == "kotlin.Unit") {
            @Suppress("UNCHECKED_CAST")
            return Unit as T
        }
        if (text.isBlank()) throw ApiException.unexpected(status)
        return try {
            json.decodeFromString(deserializer, text)
        } catch (e: SerializationException) {
            throw ApiException.unexpected(status, e)
        } catch (e: IllegalArgumentException) {
            throw ApiException.unexpected(status, e)
        }
    }

    companion object {
        val JSON: MediaType = "application/json; charset=utf-8".toMediaType()
        val EMPTY_BODY: RequestBody = ByteArray(0).toRequestBody(null)
        private val BODY_METHODS = setOf("POST", "PUT", "PATCH")
        private val WAKING_STATUSES = setOf(502, 503, 504)
        private val READ_METHODS = setOf("GET", "HEAD")

        /**
         * May a request that failed with SERVER_WAKING ([error]) be sent again after the wake?
         * Reads always; a mutation only when the server cannot have applied it: it was never
         * sent ([sent] false: connect failed or timed out), or the gateway answered a bare
         * 502/503/504 (Render's proxy, the app never saw it). A mutation that timed out while
         * waiting for its answer may have been applied (create, add, toggle), so it is not.
         */
        internal fun canReplay(method: String, error: ApiException, sent: Boolean): Boolean = when {
            method.uppercase() in READ_METHODS -> true
            !sent -> true
            error.status in WAKING_STATUSES -> true
            else -> false
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(AppConfig.CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(AppConfig.READ_TIMEOUT_S, TimeUnit.SECONDS)
            .writeTimeout(AppConfig.READ_TIMEOUT_S, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

/**
 * Suspends until the call answers; cancelling the coroutine cancels the call.
 *
 * Prefer [awaitUse], which also reads and closes the response off the main thread. Closing an
 * unread HTTP/1 body drains the socket, so a [Response] must never be closed on the main thread.
 */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            // Cancelled between the answer and the resume: close it, or the connection leaks.
            // The cancellation handler runs on the waiting coroutine's dispatcher (often Main),
            // and close() drains the unread body from the socket, so hand it to the IO pool.
            cont.resume(response) { _ -> closeOffMain(response) }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
}

/**
 * Runs the call and [block] on [Dispatchers.IO], always closing the response there. [block] runs
 * without suspending, so once the answer arrives it is read and closed whatever happens to the
 * caller; a cancellation before that closes it through [await]'s handler, also off the main thread.
 */
suspend fun <T> Call.awaitUse(block: (Response) -> T): T = withContext(Dispatchers.IO) { await().use(block) }

/** Closes [response] on the IO pool (never the caller's thread, which may be Main). */
internal fun closeOffMain(response: Response) {
    Dispatchers.IO.asExecutor().execute { runCatching { response.close() } }
}

/** Tiny in-memory GET cache keyed by URL; mutations clear the first path segment's area. */
internal class ResponseCache(private val ttlMs: Long, private val now: () -> Long) {
    private data class Item(val text: String, val at: Long)

    private val items = LinkedHashMap<String, Item>()

    @Synchronized
    fun get(key: String): String? {
        val item = items[key] ?: return null
        if (now() - item.at > ttlMs) {
            items.remove(key)
            return null
        }
        return item.text
    }

    @Synchronized
    fun put(key: String, text: String) {
        items[key] = Item(text, now())
        if (items.size > 200) items.remove(items.keys.first())
    }

    @Synchronized
    fun clear() = items.clear()

    /** "/library/playlists/5/tracks" clears every cached URL containing "/library/". */
    @Synchronized
    fun invalidateArea(path: String) {
        val area = path.removePrefix(AppConfig.API_PREFIX).trim('/').substringBefore('/')
        if (area.isBlank()) {
            items.clear()
            return
        }
        items.keys.removeAll { it.contains("/$area/") || it.contains("/$area?") || it.endsWith("/$area") }
    }
}
