package app.yoink.tv

import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.TorrentInfo
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture

/** Transient streaming only: there is no full-file download engine. */
class Transfers(private val app: YoinkApp) {
    data class Job(val data: JSONObject, @Volatile var cancelled: Boolean = false, @Volatile var touched: Long = System.currentTimeMillis(), @Volatile var streaming: TorrentStream? = null) {
        @Synchronized fun snapshot() = JSONObject(data.toString())
        @Synchronized fun set(vararg pairs: kotlin.Pair<String, Any?>) { pairs.forEach { data.put(it.first, it.second ?: JSONObject.NULL) } }
        val id get() = data.getString("id")
    }
    private val jobs = ConcurrentHashMap<String, Job>()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    val directory = File(app.filesDir, "Media").also { it.mkdirs() }
    private val server by lazy { PieceServer(this).also { it.start(60_000, true) } }
    @Volatile private var youtubeReady = false
    @Volatile private var streamCleanup = CompletableFuture.completedFuture<Void>(null)
    @Volatile internal var testAllowLocalStreamSeeds = false
    init {
        // The owner requested removal of all legacy saved media during this upgrade.
        directory.deleteRecursively(); directory.mkdirs()
        app.store.put("legacyDownloads", JSONArray())
        File(app.cacheDir, "Streams").deleteRecursively()
        persist()
        scheduler.scheduleWithFixedDelay({ jobs.values.forEach { job ->
            if (!job.cancelled && job.snapshot().optString("state") != "failed") runCatching { job.streaming?.update() }.onFailure { fail(job, it) }
        } }, 1, 1, TimeUnit.SECONDS)
    }
    fun list() = JSONArray(jobs.values.map { it.snapshot() }.sortedByDescending { it.optLong("created") })
    @Synchronized private fun persist() = app.store.put("transfers", list())
    fun add(args: JSONObject, cancelled: () -> Boolean = { false }): JSONObject {
        require(args.optString("mode", "stream") == "stream") { "Yoink is streaming only. Saving media to the TV is no longer supported." }
        var uri = args.optString("uri").trim()
        val source = args.optJSONObject("source")
        if (source != null) uri = app.catalog.resolve(source)
        require(uri.startsWith("magnet:?") || uri.startsWith("https://") || uri.startsWith("http://")) { "Enter a magnet link or a web address." }
        val torrentFile = if ((uri.startsWith("https://") || uri.startsWith("http://")) && android.net.Uri.parse(uri).path.orEmpty().endsWith(".torrent", true)) {
            app.catalog.http.newCall(okhttp3.Request.Builder().url(uri).build()).execute().use { response ->
                require(response.isSuccessful) { "Torrent file could not be downloaded." }
                val body = response.body ?: error("Empty torrent file")
                require(body.contentLength() in -1..4_000_000) { "Torrent file is too large." }
                val output = ByteArrayOutputStream()
                body.byteStream().use { stream -> val buffer = ByteArray(8192); while (output.size() <= 4_000_000) { val n = stream.read(buffer); if (n < 0) break; output.write(buffer, 0, n) } }
                require(output.size() <= 4_000_000) { "Torrent file is too large." }
                output.toByteArray()
            }
        } else null
        val info = torrentFile?.let { TorrentInfo(it) }
        val magnet = uri.startsWith("magnet:") || info != null
        if (uri.startsWith("magnet:")) AddTorrentParams.parseMagnetUri(uri)
        val hash = info?.infoHashes()?.best?.toHex() ?: if (magnet) AddTorrentParams.parseMagnetUri(uri).infoHashes.best.toHex() else ""
        require(magnet) { "Open this video using direct streaming." }
        return synchronized(this) {
        check(!cancelled()) { "Playback changed." }
        val mode = "stream"
        val existing = jobs.values.firstOrNull { it.snapshot().optString("hash") == hash && hash.isNotBlank() && it.snapshot().optString("mode") == mode && it.snapshot().optString("state") != "cancelled" }
        if (existing != null) {
            if (existing.snapshot().optString("state") in listOf("paused", "failed")) resume(existing.id)
            return@synchronized existing.snapshot()
        }
        if (mode == "stream") jobs.values.filter { it.snapshot().optString("mode") == "stream" }.forEach { endStream(it, true) }
        val id = UUID.randomUUID().toString()
        if (torrentFile != null) File(File(directory, id).also { it.mkdirs() }, "source.torrent").writeBytes(torrentFile)
        val meta = JSONObject(args.optJSONObject("meta")?.toString() ?: "{}").also { it.remove("videos") }
        val job = Job(json("id" to id, "uri" to uri, "hash" to hash, "kind" to if (magnet) "torrent" else "web", "mode" to "stream", "automatic" to args.optBoolean("automatic"), "source" to source, "name" to args.optString("name").ifBlank { meta.optString("name").ifBlank { source?.optString("name") ?: "Video" } }, "meta" to meta, "season" to args.optInt("season"), "episode" to args.optInt("episode"), "state" to "starting", "created" to System.currentTimeMillis(), "progress" to 0, "fileIndex" to -1, "quality" to args.optInt("quality", app.store.settings().optInt("quality", 1080))))
        jobs[id] = job
        persist()
        app.io.execute { runCatching { startStream(job) }.onFailure { fail(job, it) } }
        job.snapshot()
        }
    }
    private fun startStream(job: Job) {
        streamCleanup.get(30, TimeUnit.SECONDS)
        if (job.cancelled) return
        val metadata = File(File(directory, job.id), "source.torrent").takeIf { it.isFile }
        val stream = TorrentStream(job, File(app.cacheDir, "Streams/${job.id}"), metadata)
        stream.testAllowLocalWebSeeds = testAllowLocalStreamSeeds
        job.streaming = stream
        stream.open(job.snapshot().optInt("fileIndex", -1))
    }
    @Synchronized private fun endStream(job: Job, remove: Boolean) {
        job.cancelled = true
        val stream = job.streaming
        val previous = streamCleanup
        streamCleanup = CompletableFuture.runAsync({
            runCatching { previous.get(30, TimeUnit.SECONDS) }
            stream?.close()
            File(app.cacheDir, "Streams/${job.id}").deleteRecursively()
            if (remove) File(directory, job.id).deleteRecursively()
        }, app.io)
        if (remove) jobs.remove(job.id)
        persist()
    }
    fun chooseFile(args: JSONObject): JSONObject {
        val job = jobs[args.getString("id")] ?: error("Stream has stopped.")
        val stream = job.streaming ?: error("Waiting for source details.")
        stream.choose(args.getInt("index"))
        return job.snapshot()
    }
    fun pause(id: String) { jobs[id]?.let { endStream(it, true) } }
    fun resume(id: String) {
        val job = jobs[id] ?: error("Stream has stopped.")
        job.cancelled = false; job.touched = System.currentTimeMillis(); job.set("state" to "starting", "error" to "")
        app.io.execute { runCatching { startStream(job) }.onFailure { fail(job, it) } }
    }
    fun remove(id: String) { pause(id) }
    private fun fail(job: Job, error: Throwable) {
        if (job.cancelled) return
        android.util.Log.e("Yoink", "Streaming failed", error)
        job.set("state" to "failed", "error" to (error.message ?: "Choose another source."), "rate" to 0)
        endStream(job, false)
    }
    @Synchronized private fun youtube() {
        if (!youtubeReady) { YoutubeDL.getInstance().init(app); youtubeReady = true }
    }
    fun linkInfo(uri: String): JSONObject {
        require(uri.startsWith("https://") || uri.startsWith("http://"))
        youtube()
        val request = YoutubeDLRequest(uri).also { it.addOption("--dump-single-json"); it.addOption("--no-warnings"); it.addOption("--retries", 1); it.addOption("--extractor-retries", 1); it.addOption("--no-playlist"); it.addOption("--skip-download"); it.addOption("--no-cache-dir"); it.addOption("-f", "best[height<=?${app.store.settings().optInt("quality", 1080)}][vcodec!=?none][acodec!=?none]/best[vcodec!=?none][acodec!=?none]"); it.addOption("--socket-timeout", 15) }
        return try { JSONObject(YoutubeDL.getInstance().execute(request).out) } catch (e: Exception) { throw IllegalStateException("No directly playable stream was found on this page. Try a direct video link or another source.", e) }
    }
    fun stream(id: String): JSONObject {
        val job = jobs[id] ?: error("Stream has stopped.")
        val start = System.currentTimeMillis()
        while (!job.cancelled && System.currentTimeMillis() - start < 125_000) {
            val data = job.snapshot()
            if (data.optString("state") == "failed") error(data.optString("error"))
            val transient = job.streaming
            if (transient?.ready() == true) {
                transient.preroll()
                return json("url" to "http://127.0.0.1:${server.listeningPort}/video/${job.id}", "job" to job.snapshot())
            }
            Thread.sleep(100)
        }
        val data = job.snapshot()
        error(if (data.optString("state") == "failed") data.optString("error") else if (job.cancelled) "Playback stopped." else "The opening video buffer could not be received. Try another source.")
    }
    fun get(id: String) = jobs[id]
    fun close() { jobs.values.forEach { pause(it.id) }; server.stop(); scheduler.shutdown() }
}

/** Video bytes are accessible only through loopback, never through the phone remote. */
private class PieceServer(private val transfers: Transfers) : NanoHTTPD("127.0.0.1", 0) {
    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.GET && session.method != Method.HEAD) return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, "text/plain", "GET or HEAD required")
        if (!session.uri.startsWith("/video/")) return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Unavailable")
        val job = transfers.get(session.uri.removePrefix("/video/")) ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Video unavailable")
        val total = job.snapshot().optLong("size")
        val streaming = job.streaming
        if (total <= 0 || streaming == null) return newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "Buffering")
        val range = ByteRange.parse(session.headers["range"], total)
        if (range == null) return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "Invalid range").also { it.addHeader("Content-Range", "bytes */$total") }
        val partial = session.headers["range"] != null
        val input: InputStream = if (session.method == Method.HEAD) ByteArrayInputStream(ByteArray(0)) else StreamInput(streaming, range.first, range.last)
        return newFixedLengthResponse(if (partial) Response.Status.PARTIAL_CONTENT else Response.Status.OK, "application/octet-stream", input, range.last - range.first + 1).also {
            it.addHeader("Accept-Ranges", "bytes"); it.addHeader("Cache-Control", "no-store")
            if (partial) it.addHeader("Content-Range", "bytes ${range.first}-${range.last}/$total")
        }
    }
}

private class StreamInput(private val stream: TorrentStream, start: Long, private val end: Long) : InputStream() {
    private var position = start
    @Volatile private var closed = false
    override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255 }
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (closed || position > end) return -1
        if (length == 0) return 0
        val count = stream.read(position, bytes, offset, minOf(length.toLong(), end - position + 1).toInt()) { closed }
        if (count > 0) position += count
        return count
    }
    override fun close() { closed = true }
}

object ByteRange {
    fun parse(header: String?, size: Long): LongRange? {
        if (size <= 0) return null
        if (header == null) return 0L..size - 1
        val match = Regex("bytes=(\\d*)-(\\d*)").matchEntire(header) ?: return null
        val a = match.groupValues[1]; val b = match.groupValues[2]
        if (a.isBlank()) { val count = b.toLongOrNull()?.takeIf { it > 0 } ?: return null; return (size - count).coerceAtLeast(0)..size - 1 }
        val start = a.toLongOrNull() ?: return null
        val end = if (b.isBlank()) size - 1 else b.toLongOrNull() ?: return null
        return if (start < size && end >= start) start..minOf(end, size - 1) else null
    }
}
