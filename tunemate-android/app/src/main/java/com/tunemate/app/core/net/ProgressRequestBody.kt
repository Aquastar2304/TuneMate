package com.tunemate.app.core.net

import okhttp3.MediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.File

/** A file body that reports (bytesSent, total) as OkHttp writes it. */
class ProgressRequestBody(
    private val file: File,
    private val mediaType: MediaType,
    private val onProgress: (Long, Long) -> Unit,
) : RequestBody() {

    override fun contentType(): MediaType = mediaType

    override fun contentLength(): Long = file.length()

    override fun writeTo(sink: BufferedSink) {
        val total = contentLength()
        var sent = 0L
        file.source().use { source ->
            val buffer = okio.Buffer()
            while (true) {
                val read = source.read(buffer, SEGMENT)
                if (read == -1L) break
                sink.write(buffer, read)
                sent += read
                onProgress(sent, total)
            }
        }
    }

    private companion object {
        const val SEGMENT = 32 * 1024L
    }
}
