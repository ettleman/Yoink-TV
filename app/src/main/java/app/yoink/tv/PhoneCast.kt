package app.yoink.tv

import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.io.*
import java.util.UUID
import java.util.concurrent.*

/** Pulls small ranges from the selected phone file. No uploaded video is saved on TV. */
class PhoneCast : AutoCloseable {
    private data class Read(val id: String, val offset: Long, val length: Int, val result: CompletableFuture<ByteArray> = CompletableFuture())
    private data class Cast(val id: String, val size: Long, val name: String, val mime: String, val requests: LinkedBlockingQueue<Read> = LinkedBlockingQueue(4), val pending: ConcurrentHashMap<String, Read> = ConcurrentHashMap(), @Volatile var active: Boolean = true)
    @Volatile private var cast: Cast? = null
    private val server = object : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(s: IHTTPSession): Response {
            val c = cast?.takeIf { it.active && s.uri == "/${it.id}" } ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Casting stopped")
            if (s.method !in listOf(Method.GET, Method.HEAD)) return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, "text/plain", "GET required")
            val range = ByteRange.parse(s.headers["range"], c.size) ?: return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "Invalid range").also { it.addHeader("Content-Range", "bytes */${c.size}") }
            val input = if (s.method == Method.HEAD) ByteArrayInputStream(ByteArray(0)) else object : InputStream() {
                var position = range.first; var bytes = ByteArray(0); var start = 0L
                @Volatile var closed = false
                override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 255 }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (len == 0) return 0
                    if (closed || !c.active || position > range.last) return -1
                    if (bytes.isEmpty() || position !in start until start + bytes.size) {
                        val r = Read(UUID.randomUUID().toString(), position, minOf(CHUNK.toLong(), c.size - position).toInt())
                        c.pending[r.id] = r
                        try {
                            check(c.requests.offer(r, 5, TimeUnit.SECONDS)) { "Phone is busy" }
                            bytes = r.result.get(25, TimeUnit.SECONDS); start = position
                        } catch (e: Exception) { throw IOException("Keep Yoink open on the phone while casting.", e) }
                        finally { c.pending.remove(r.id); c.requests.remove(r) }
                    }
                    val index = (position - start).toInt()
                    val count = minOf(len, bytes.size - index, (range.last - position + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                    bytes.copyInto(b, off, index, index + count); position += count; return count
                }
                override fun close() { closed = true; bytes = ByteArray(0) }
            }
            val partial = s.headers["range"] != null
            return newFixedLengthResponse(if (partial) Response.Status.PARTIAL_CONTENT else Response.Status.OK, c.mime, input, range.last - range.first + 1).also { it.addHeader("Accept-Ranges", "bytes"); it.addHeader("Cache-Control", "no-store"); if (partial) it.addHeader("Content-Range", "bytes ${range.first}-${range.last}/${c.size}") }
        }
    }.also { it.start(30_000, true) }
    fun begin(args: JSONObject): JSONObject {
        stop()
        val size = args.getLong("size"); require(size in 1..100_000_000_000L)
        val mime = args.optString("mime").takeIf { it.matches(Regex("(video|audio)/[a-zA-Z0-9.+-]+")) } ?: "application/octet-stream"
        val c = Cast(UUID.randomUUID().toString(), size, args.optString("name").take(200), mime); cast = c
        return json("id" to c.id, "url" to "http://127.0.0.1:${server.listeningPort}/${c.id}", "name" to c.name, "cast" to true)
    }
    fun next(id: String): JSONObject {
        val c = cast?.takeIf { it.id == id && it.active } ?: return json("stopped" to true)
        val r = c.requests.poll(2, TimeUnit.SECONDS) ?: return json("waiting" to true)
        return json("id" to r.id, "offset" to r.offset, "length" to r.length)
    }
    fun receive(id: String, request: String, bytes: ByteArray) {
        val c = cast?.takeIf { it.id == id && it.active } ?: error("Casting stopped")
        val r = c.pending[request] ?: error("Request expired")
        require(bytes.size == r.length) { "Incomplete media chunk" }; r.result.complete(bytes)
    }
    fun stop() { cast?.let { c -> c.active = false; c.pending.values.forEach { it.result.completeExceptionally(IOException("Casting stopped")) }; c.pending.clear(); c.requests.clear() }; cast = null }
    override fun close() { stop(); server.stop() }
    companion object { const val CHUNK = 512 * 1024 }
}
