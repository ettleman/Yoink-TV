package app.yoink.tv

import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** The phone owns the final file. TV disk use remains one rolling 32 MiB window. */
class PhoneDownloads(private val app: YoinkApp) : AutoCloseable {
    private data class Download(val job: Transfers.Job, val ticket: String, @Volatile var highWater: Long = 0, @Volatile var active: Int = 0, val ranges: java.util.TreeMap<Long, Long> = java.util.TreeMap())
    private val downloads = ConcurrentHashMap<String, Download>()
    private val directory = File(app.cacheDir, "PhoneDownloads/${UUID.randomUUID()}").also { it.mkdirs() }
    private val reaper = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    @Volatile internal var testAllowLocalSeeds = false
    init { reaper.scheduleWithFixedDelay({ downloads.values.filter { it.active == 0 && System.currentTimeMillis() - it.job.touched > 30 * 60_000 }.forEach { cancel(it.job.id) } }, 1, 1, TimeUnit.MINUTES) }
    @Synchronized fun create(args: JSONObject): JSONObject {
        downloads.values.filter { d -> d.active == 0 && (d.job.snapshot().optString("state") == "failed" || d.job.snapshot().optLong("size") > 0 && d.highWater >= d.job.snapshot().optLong("size")) }.forEach { cancel(it.job.id) }
        check(downloads.isEmpty()) { "Finish or cancel the current phone download first." }
        val id = UUID.randomUUID().toString()
        val job = Transfers.Job(json("id" to id, "state" to "finding", "name" to args.optJSONObject("meta")?.optString("name").orEmpty().ifBlank { "Video" }, "season" to args.optInt("season"), "episode" to args.optInt("episode"), "created" to System.currentTimeMillis(), "progress" to 0, "fileIndex" to -1))
        val download = Download(job, ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) })
        downloads[id] = download
        app.io.execute {
            runCatching {
                val explicit = args.optString("uri")
                val uri = if (explicit.isNotBlank()) explicit else {
                    val source = args.optJSONObject("source") ?: app.catalog.sources(JSONObject(args.toString()).put("quality", args.optInt("quality", 1080))).getJSONArray("items").objects().firstOrNull { it.optInt("seeds") > 0 } ?: error("No available source. Try View sources.")
                    app.catalog.resolve(source)
                }
                check(!job.cancelled)
                require(uri.startsWith("magnet:?") || (android.net.Uri.parse(uri).scheme in listOf("http", "https") && android.net.Uri.parse(uri).path.orEmpty().endsWith(".torrent", true))) { "Choose a torrent source for this download." }
                val folder = File(directory, id)
                val metadata = if (!uri.startsWith("magnet:")) {
                    val out = File(directory, "$id.torrent")
                    app.catalog.http.newCall(okhttp3.Request.Builder().url(uri).build()).execute().use { response ->
                        check(response.isSuccessful) { "Source returned HTTP ${response.code}" }
                        val body = response.body ?: error("Empty torrent")
                        require(body.contentLength() <= 4_000_000)
                        body.byteStream().use { input -> out.outputStream().use { output ->
                            val bytes = ByteArray(16_384); var count = 0L
                            while (true) { val n = input.read(bytes); if (n < 0) break; count += n; require(count <= 4_000_000) { "Torrent metadata is too large" }; output.write(bytes, 0, n) }
                        } }
                    }; out
                } else null
                job.set("uri" to uri, "state" to "metadata")
                val stream = TorrentStream(job, folder, metadata).also { it.testAllowLocalWebSeeds = testAllowLocalSeeds }
                job.streaming = stream
                if (job.cancelled) stream.close() else {
                    stream.open()
                    check(!job.cancelled)
                    val snapshot = job.snapshot()
                    val file = snapshot.getJSONArray("files").objects().first { it.optInt("index") == snapshot.optInt("fileIndex") }
                    job.set("fileName" to file.getString("name"), "state" to "buffering")
                    stream.read(0, ByteArray(1), 0, 1) { job.cancelled }
                    job.set("downloadReady" to true, "state" to "ready")
                }
            }.onFailure { if (!job.cancelled) { job.set("state" to "failed", "error" to (it.message ?: "This source could not be prepared.")); job.streaming?.close() } }
        }
        return snapshot(download)
    }
    private fun snapshot(d: Download): JSONObject = d.job.snapshot().also {
        val name = it.optString("fileName", "Video")
        it.put("url", "/download/${d.job.id}/${d.ticket}/${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}")
        it.put("delivered", d.highWater)
        it.put("progress", if (it.optLong("size") > 0) d.highWater.toDouble() / it.optLong("size") else 0)
        // A completed HTTP response does not prove that the browser saved the file.
        it.put("receiving", d.active > 0)
    }
    fun list() = JSONArray(downloads.values.map { d -> runCatching { d.job.streaming?.update() }; snapshot(d) })
    fun cancel(id: String) { downloads.remove(id)?.job?.let { job -> job.cancelled = true; app.io.execute { job.streaming?.close(); File(directory, id).deleteRecursively(); File(directory, "$id.torrent").delete() } } }
    fun serve(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val parts = session.uri.split('/')
        val d = parts.getOrNull(2)?.let(downloads::get)
        if (d == null || !MessageDigest.isEqual(d.ticket.toByteArray(), parts.getOrNull(3).orEmpty().toByteArray())) return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "Download expired. Prepare it again in Yoink.")
        if (session.method !in listOf(NanoHTTPD.Method.GET, NanoHTTPD.Method.HEAD)) return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.METHOD_NOT_ALLOWED, "text/plain", "GET or HEAD required")
        val data = d.job.snapshot(); val total = data.optLong("size"); val stream = d.job.streaming
        if (data.optString("fileName").isBlank() || stream == null || total <= 0) return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.SERVICE_UNAVAILABLE, "text/plain", "Video is not ready. Return to Yoink.")
        val range = ByteRange.parse(session.headers["range"], total) ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "Invalid range").also { it.addHeader("Content-Range", "bytes */$total") }
        val input = if (session.method == NanoHTTPD.Method.HEAD) ByteArrayInputStream(ByteArray(0)) else object : InputStream() {
            var position = range.first
            @Volatile var closed = false
            init { synchronized(d) { d.active++ }; d.job.touched = System.currentTimeMillis() }
            override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 255 }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (closed || d.job.cancelled || position > range.last) return -1
                if (len == 0) return 0
                val n = stream.read(position, b, off, minOf(len.toLong(), range.last - position + 1).toInt()) { closed || d.job.cancelled }
                if (n > 0) { synchronized(d) {
                    var a = position; var z = position + n
                    d.ranges.floorEntry(a)?.takeIf { it.value >= a }?.let { a = it.key; z = maxOf(z, it.value); d.ranges.remove(it.key) }
                    while (true) { val next = d.ranges.ceilingEntry(a)?.takeIf { it.key <= z } ?: break; z = maxOf(z, next.value); d.ranges.remove(next.key) }
                    d.ranges[a] = z; d.highWater = d.ranges.entries.sumOf { it.value - it.key }
                }; position += n; d.job.touched = System.currentTimeMillis() }
                return n
            }
            override fun close() { synchronized(d) { if (!closed) { closed = true; d.active-- } }; d.job.touched = System.currentTimeMillis() }
        }
        val filename = data.getString("fileName").replace(Regex("[\\r\\n\\\"\\\\/]"), "_").take(220)
        val mime = when (filename.substringAfterLast('.').lowercase()) { "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "mov" -> "video/quicktime"; else -> "application/octet-stream" }
        val partial = session.headers["range"] != null
        return NanoHTTPD.newFixedLengthResponse(if (partial) NanoHTTPD.Response.Status.PARTIAL_CONTENT else NanoHTTPD.Response.Status.OK, mime, input, range.last - range.first + 1).also {
            it.addHeader("Content-Disposition", "attachment; filename=\"${filename.replace(Regex("[^ -~]"), "_")}\"; filename*=UTF-8''${URLEncoder.encode(filename, "UTF-8").replace("+", "%20")}")
            it.addHeader("Accept-Ranges", "bytes"); it.addHeader("Cache-Control", "no-store"); it.addHeader("X-Content-Type-Options", "nosniff")
            if (partial) it.addHeader("Content-Range", "bytes ${range.first}-${range.last}/$total")
            d.job.touched = System.currentTimeMillis()
        }
    }
    override fun close() { reaper.shutdownNow(); downloads.keys.toList().forEach(::cancel) }
}
