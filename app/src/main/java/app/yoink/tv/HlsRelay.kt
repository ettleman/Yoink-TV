package app.yoink.tv

import fi.iki.elonen.NanoHTTPD
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.URI
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A bounded RAM pipe keeps changing public TS playlists out of VLC's adaptive demuxer. */
internal class HlsRelay(private val source: String, private val agent: String, private val referrer: String, private val validate: (String) -> Unit) : Closeable {
    private val http = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val worker = Executors.newSingleThreadExecutor()
    private val key = UUID.randomUUID().toString()
    @Volatile private var closed = false
    @Volatile private var input: PipedInputStream? = null
    @Volatile private var output: PipedOutputStream? = null
    private val server = object : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response {
            if (session.uri != "/$key/live.ts" || closed) return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Unavailable")
            if (session.method == Method.HEAD) return newFixedLengthResponse(Response.Status.OK, "video/mp2t", "")
            if (session.method != Method.GET || input != null) return newFixedLengthResponse(Response.Status.CONFLICT, "text/plain", "Already playing")
            val pipe = PipedInputStream(512 * 1024); val sink = PipedOutputStream(pipe)
            input = pipe; output = sink
            worker.execute { pump(sink) }
            return newChunkedResponse(Response.Status.OK, "video/mp2t", pipe).also { it.addHeader("Cache-Control", "no-store"); it.addHeader("Accept-Ranges", "none") }
        }
    }.also { it.start(30_000, true) }
    val url get() = "http://127.0.0.1:${server.listeningPort}/$key/live.ts"
    private fun open(url: String): okhttp3.Response {
        var target = url
        repeat(4) {
            check(!closed); validate(target)
            val b = Request.Builder().url(target).header("User-Agent", agent.ifBlank { "Mozilla/5.0" })
            if (referrer.isNotBlank()) b.header("Referer", referrer)
            val r = http.newCall(b.build()).execute()
            if (r.code in 300..399) {
                val location = r.header("Location"); r.close(); target = URI(target).resolve(location ?: error("Missing redirect")).toString()
            } else { if (!r.isSuccessful) { r.close(); error("Channel unavailable") }; return r }
        }
        error("Too many redirects")
    }
    private fun manifest(): HlsPlaylist {
        var target = source
        repeat(4) {
            val (base, text) = open(target).use { r ->
                val stream = r.body?.byteStream() ?: error("Empty playlist")
                val bytes = stream.readBytesLimited(128 * 1024)
                r.request.url.toString() to bytes.toString(Charsets.UTF_8)
            }
            val p = HlsPlaylist.parse(base, text)
            if (p.variant != null) target = p.variant else return p
        }
        error("Too many nested playlists")
    }
    private fun pump(sink: PipedOutputStream) {
        var last = -1L; var lastNew = System.nanoTime(); var failures = 0
        try {
            while (!closed) {
                try {
                    val p = manifest()
                    val segments = if (last < 0) p.segments.takeLast(3) else p.segments.filter { it.sequence > last }
                    for (segment in segments) {
                        check(!closed)
                        open(segment.url).use { r ->
                            val stream = r.body?.byteStream() ?: error("Empty segment")
                            val buffer = ByteArray(16 * 1024); var count = 0L
                            while (!closed) { val n = stream.read(buffer); if (n < 0) break; count += n; check(count <= 32L * 1024 * 1024) { "Segment too large" }; sink.write(buffer, 0, n) }
                            check(count > 0)
                        }
                        last = segment.sequence; lastNew = System.nanoTime()
                    }
                    failures = 0
                    if (p.ended) break
                    check(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - lastNew) < 20) { "Channel stopped updating" }
                    Thread.sleep((p.target * 400).toLong().coerceIn(400, 2000))
                } catch (e: Exception) { if (closed || ++failures >= 3) throw e; Thread.sleep(500) }
            }
        } catch (_: Exception) { /* EOF lets the native player report failure and select a backup. */ }
        finally { runCatching { sink.close() } }
    }
    override fun close() {
        closed = true; http.dispatcher.cancelAll(); runCatching { output?.close() }; runCatching { input?.close() }; worker.shutdownNow(); server.stop()
    }
}

internal fun java.io.InputStream.readBytesLimited(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16384)
    while (out.size() <= max) { val n = read(b, 0, minOf(b.size, max + 1 - out.size())); if (n < 0) break; out.write(b, 0, n) }
    require(out.size() <= max) { "Playlist too large" }; return out.toByteArray()
}
