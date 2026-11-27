package app.yoink.tv

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.*
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.*
import org.libtorrent4j.swig.torrent_flags_t
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.ffmpeg.FFmpeg
import java.io.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture

class Transfers(private val app: YoinkApp) {
    data class Job(val data: JSONObject, @Volatile var handle: TorrentHandle? = null, @Volatile var cancelled: Boolean = false, @Volatile var touched: Long = System.currentTimeMillis(), @Volatile var streaming: TorrentStream? = null) {
        @Synchronized fun snapshot() = JSONObject(data.toString())
        @Synchronized fun set(vararg pairs: kotlin.Pair<String, Any?>) { pairs.forEach { data.put(it.first, it.second ?: JSONObject.NULL) } }
        val id get() = data.getString("id")
    }
    private val jobs = ConcurrentHashMap<String, Job>()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val session by lazy { SessionManager().also { it.start(); it.startDht(); it.maxConnections(100); it.maxActiveDownloads(2); it.maxActiveSeeds(0) } }
    // Native torrent random I/O bypasses the shared-storage FUSE layer.
    val directory = File(app.filesDir, "Media").also { it.mkdirs() }
    private val server by lazy { PieceServer(this).also { it.start(60_000, true) } }
    @Volatile private var youtubeReady = false
    @Volatile private var streamCleanup = CompletableFuture.completedFuture<Void>(null)
    @Volatile internal var testAllowLocalStreamSeeds = false

    init {
        app.store.arrayAt("transfers").objects().forEach { value ->
            if (value.optString("mode") == "stream") {
                // Previous versions kept whole-film streaming caches in Media.
                // Remove only transient streams; explicit saved downloads remain intact.
                val id = value.optString("id")
                if (id.matches(Regex("[a-fA-F0-9-]{36}"))) File(directory, id).deleteRecursively()
                return@forEach
            }
            val state = value.optString("state")
            if (state !in listOf("complete", "failed", "cancelled")) value.put("state", "paused")
            jobs[value.getString("id")] = Job(value)
        }
        File(app.cacheDir, "Streams").deleteRecursively()
        persist()
        scheduler.scheduleWithFixedDelay({ runCatching { tick() } }, 1, 1, TimeUnit.SECONDS)
    }
    fun list() = JSONArray(jobs.values.map { it.snapshot() }.sortedByDescending { it.optLong("created") })
    fun active() = jobs.values.any { it.snapshot().optString("state") !in listOf("complete", "paused", "failed", "cancelled") }
    fun hasTasks() = jobs.isNotEmpty()
    @Synchronized private fun persist() = app.store.put("transfers", list())
    fun startService() = app.startForegroundService(Intent(app, TransferService::class.java))
    @Synchronized fun add(args: JSONObject): JSONObject {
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
        val mode = if (args.optString("mode") == "stream") "stream" else "download"
        val existing = jobs.values.firstOrNull { it.snapshot().optString("hash") == hash && hash.isNotBlank() && it.snapshot().optString("mode") == mode && it.snapshot().optString("state") != "cancelled" }
        if (existing != null) {
            if (existing.snapshot().optString("state") in listOf("paused", "failed")) resume(existing.id)
            return existing.snapshot()
        }
        if (mode == "stream") jobs.values.filter { it.snapshot().optString("mode") == "stream" }.forEach { endStream(it, true) }
        val id = UUID.randomUUID().toString()
        if (torrentFile != null) File(File(directory, id).also { it.mkdirs() }, "source.torrent").writeBytes(torrentFile)
        val meta = args.optJSONObject("meta") ?: JSONObject()
        val job = Job(json("id" to id, "uri" to uri, "hash" to hash, "kind" to if (magnet) "torrent" else "web", "mode" to args.optString("mode", "download"), "name" to args.optString("name").ifBlank { meta.optString("name").ifBlank { source?.optString("name") ?: "Video" } }, "meta" to meta, "season" to args.optInt("season"), "episode" to args.optInt("episode"), "state" to "starting", "created" to System.currentTimeMillis(), "progress" to 0, "fileIndex" to -1, "quality" to args.optInt("quality", app.store.settings().optInt("quality", 1080))))
        jobs[id] = job
        persist()
        startService()
        app.io.execute { runCatching { if (magnet && mode == "stream") startStream(job) else if (magnet) startTorrent(job) else startWeb(job) }.onFailure { fail(job, it) } }
        return job.snapshot()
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
    private fun startTorrent(job: Job) {
        val folder = File(directory, job.id).also { it.mkdirs() }
        if (job.cancelled) return
        job.set("state" to "metadata", "error" to "")
        val data = job.snapshot()
        val hash = Sha1Hash.parseHex(data.getString("hash"))
        val torrentFile = File(folder, "source.torrent")
        if (torrentFile.isFile) {
            // libtorrent 2.1 keeps trackers and web seeds on add_torrent_params, outside torrent_info.
            val params = org.libtorrent4j.swig.libtorrent.load_torrent_file(torrentFile.path)
            params.save_path = folder.path
            params.flags = params.flags.or_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            session.swig().async_add_torrent(params)
        }
        else session.download(data.getString("uri"), folder, TorrentFlags.SEQUENTIAL_DOWNLOAD)
        val started = System.currentTimeMillis()
        while (!job.cancelled && System.currentTimeMillis() - started < 120_000) {
            val handle = session.find(hash)
            if (handle != null && handle.isValid) {
                job.handle = handle
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                handle.resume()
                if (handle.status().hasMetadata()) { selectFile(job, data.optInt("fileIndex", -1)); return }
            }
            Thread.sleep(300)
        }
        if (!job.cancelled) error("No torrent metadata arrived after two minutes. Try another source or check the connection.")
    }
    private fun selectFile(job: Job, requested: Int) {
        val handle = job.handle ?: error("Torrent is not connected.")
        val info = handle.torrentFile() ?: error("Torrent metadata is unavailable.")
        val files = info.files()
        val data = job.snapshot()
        val options = (0 until files.numFiles()).filter { Regex("(?i)\\.(mp4|mkv|avi|mov|m4v|webm|ts|m2ts|mp3|flac|m4a|aac|ogg|wav)$").containsMatchIn(files.filePath(it)) && !Regex("(?i)(^|[/._ -])sample([/._ -]|$)").containsMatchIn(files.filePath(it)) }
        require(options.isNotEmpty()) { "This torrent contains no playable video or audio files." }
        val episodePattern = "(?i)(S%02dE%02d|%dx%02d)(?![0-9])".format(data.optInt("season"), data.optInt("episode"), data.optInt("season"), data.optInt("episode")).toRegex()
        val index = requested.takeIf { it in options } ?: options.filter { data.optInt("episode") > 0 && episodePattern.containsMatchIn(files.filePath(it)) }.maxByOrNull { files.fileSize(it) } ?: options.maxBy { files.fileSize(it) }
        val downloaded = runCatching { handle.fileProgress()[index] }.getOrDefault(0)
        val size = files.fileSize(index)
        require(size - downloaded < directory.usableSpace - 150_000_000) { "There is not enough free space on the TV. Remove a download or choose a smaller source." }
        val target = File(File(directory, job.id), files.filePath(index)).canonicalFile
        require(target.path.startsWith(File(directory, job.id).canonicalPath + File.separator)) { "Unsafe torrent file path." }
        handle.prioritizeFiles(Array(files.numFiles()) { if (it == index) Priority.DEFAULT else Priority.IGNORE })
        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        handle.setSequentialRange((files.fileOffset(index) / info.pieceLength()).toInt(), ((files.fileOffset(index) + size - 1) / info.pieceLength()).toInt())
        job.set("fileIndex" to index, "file" to target.path, "size" to size, "state" to "downloading", "files" to JSONArray(options.map { json("index" to it, "name" to files.fileName(it), "size" to files.fileSize(it)) }))
        prioritize(job, 0)
        // MP4 metadata is often at the end. Fetch that tail alongside the opening buffer.
        val end = ((files.fileOffset(index) + size - 1) / info.pieceLength()).toInt()
        for (piece in (end - 2).coerceAtLeast(0)..end) handle.setPieceDeadline(piece, 500)
        persist()
    }
    fun chooseFile(args: JSONObject): JSONObject {
        val job = jobs[args.getString("id")] ?: error("Download was removed.")
        job.streaming?.let { it.choose(args.getInt("index")); return job.snapshot() }
        selectFile(job, args.getInt("index"))
        return job.snapshot()
    }
    fun prioritize(job: Job, offset: Long) {
        val handle = job.handle ?: return
        val info = handle.torrentFile() ?: return
        val data = job.snapshot()
        val index = data.optInt("fileIndex", -1)
        if (index < 0) return
        val absolute = info.files().fileOffset(index) + offset
        val first = (absolute / info.pieceLength()).toInt()
        val last = ((info.files().fileOffset(index) + data.optLong("size") - 1) / info.pieceLength()).toInt()
        for (piece in first..minOf(first + 12, last)) if (!handle.havePiece(piece)) handle.setPieceDeadline(piece, (piece - first) * 150)
    }
    private fun tick() {
        var changed = false
        jobs.values.forEach { job ->
            val data = job.snapshot()
            if (data.optString("mode") == "stream") {
                if (!job.cancelled && data.optString("state") != "failed") runCatching { job.streaming?.update() }.onFailure { fail(job, it) }
                return@forEach
            }
            val handle = job.handle
            if (handle == null || job.cancelled || data.optString("state") in listOf("paused", "failed", "cancelled")) return@forEach
            try {
                val status = handle.status()
                if (status.errorCode().value != 0) error(status.errorCode().message)
                val index = data.optInt("fileIndex", -1)
                val size = data.optLong("size")
                val done = if (index >= 0) handle.fileProgress().getOrElse(index) { 0L } else 0
                val rate = status.downloadPayloadRate()
                job.set("bytes" to done, "rate" to rate, "peers" to status.numPeers(), "seeds" to status.numSeeds(), "progress" to if (size > 0) done.toDouble() / size else 0, "eta" to if (rate > 0 && size > done) (size - done) / rate else -1)
                if (size > 0 && done >= size && data.optString("state") != "complete") {
                    job.set("state" to "complete", "progress" to 1, "eta" to 0)
                    handle.pause()
                    changed = true
                } else if (data.optString("state") == "downloading") {
                    if (done > data.optLong("bytes")) job.touched = System.currentTimeMillis()
                    job.set("stalled" to (System.currentTimeMillis() - job.touched > 45_000))
                }
            } catch (e: Exception) { fail(job, e); changed = true }
        }
        if (changed || System.currentTimeMillis() / 1000 % 10 == 0L) persist()
    }
    fun pause(id: String) {
        val job = jobs[id] ?: return
        if (job.snapshot().optString("mode") == "stream") { endStream(job, true); return }
        job.cancelled = true
        job.handle?.pause()
        if (job.snapshot().optString("kind") == "web") runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        job.set("state" to "paused", "rate" to 0)
        persist()
    }
    fun resume(id: String) {
        val job = jobs[id] ?: error("Download was removed.")
        job.cancelled = false
        job.touched = System.currentTimeMillis()
        job.set("state" to "starting", "error" to "")
        startService()
        app.io.execute {
            runCatching {
                if (job.snapshot().optString("mode") == "stream") startStream(job)
                else if (job.snapshot().optString("kind") == "web") startWeb(job)
                else if (job.handle != null && job.snapshot().optInt("fileIndex", -1) >= 0) { job.handle?.resume(); job.set("state" to "downloading") }
                else startTorrent(job)
            }.onFailure { fail(job, it) }
        }
        persist()
    }
    fun remove(id: String) {
        val job = jobs[id] ?: return
        if (job.snapshot().optString("mode") == "stream") { endStream(job, true); return }
        pause(id)
        job.handle?.let { session.remove(it) }
        jobs.remove(id)
        // libtorrent removes a handle asynchronously. Leave open readers time to close.
        scheduler.schedule({ File(directory, id).deleteRecursively() }, 2, TimeUnit.SECONDS)
        persist()
    }
    private fun fail(job: Job, error: Throwable) {
        if (job.cancelled) return
        android.util.Log.e("Yoink", "Transfer failed (${job.snapshot().optString("mode")})", error)
        job.handle?.pause()
        job.set("state" to "failed", "error" to (error.message ?: "Download failed. Try a different source."), "rate" to 0)
        if (job.snapshot().optString("mode") == "stream") endStream(job, false)
        persist()
    }
    @Synchronized private fun youtube() {
        if (!youtubeReady) { YoutubeDL.getInstance().init(app); FFmpeg.getInstance().init(app); youtubeReady = true }
    }
    fun linkInfo(uri: String): JSONObject {
        require(uri.startsWith("https://") || uri.startsWith("http://"))
        youtube()
        val request = YoutubeDLRequest(uri).also { it.addOption("--dump-single-json"); it.addOption("--no-playlist"); it.addOption("--skip-download"); it.addOption("--socket-timeout", 15) }
        return JSONObject(YoutubeDL.getInstance().execute(request).out)
    }
    private fun startWeb(job: Job) {
        youtube()
        val data = job.snapshot()
        val folder = File(directory, job.id).also { it.mkdirs() }
        require(directory.usableSpace > 200_000_000) { "Free up some space on the TV before downloading." }
        val request = YoutubeDLRequest(data.getString("uri")).also {
            it.addOption("--no-playlist"); it.addOption("--no-mtime"); it.addOption("--continue"); it.addOption("--socket-timeout", 20)
            it.addOption("--merge-output-format", "mp4"); it.addOption("-f", "bestvideo[height<=${data.optInt("quality", 1080)}]+bestaudio/best[height<=${data.optInt("quality", 1080)}]/best")
            it.addOption("-o", File(folder, "%(title).150B.%(ext)s").path)
            it.addOption("--print", "after_move:filepath")
        }
        job.set("state" to "downloading")
        val response = YoutubeDL.getInstance().execute(request, job.id) { progress, eta, line ->
            if (job.cancelled) return@execute
            if (directory.usableSpace < 100_000_000) { YoutubeDL.getInstance().destroyProcessById(job.id); job.set("state" to "failed", "error" to "The TV ran out of space. Remove a download and retry.") }
            else job.set("progress" to progress / 100.0, "eta" to eta, "detail" to line.take(250))
        }
        if (job.cancelled) return
        val file = response.out.lineSequence().map { File(it.trim()) }.lastOrNull { it.isFile && it.canonicalPath.startsWith(folder.canonicalPath + "/") }
            ?: folder.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }?.maxByOrNull { it.length() }
            ?: error("The download did not produce a playable file.")
        job.set("state" to "complete", "progress" to 1, "file" to file.path, "bytes" to file.length(), "size" to file.length(), "eta" to 0)
        persist()
    }
    fun stream(id: String): JSONObject {
        val job = jobs[id] ?: error("This download was removed.")
        val start = System.currentTimeMillis()
        while (!job.cancelled && System.currentTimeMillis() - start < 125_000) {
            val data = job.snapshot()
            if (data.optString("state") == "failed") error(data.optString("error"))
            if (data.optString("mode") == "stream") {
                val transient = job.streaming
                if (transient?.ready() == true) {
                    transient.read(0, ByteArray(1), 0, 1) { job.cancelled }
                    return json("url" to "http://127.0.0.1:${server.listeningPort}/video/${job.id}", "job" to job.snapshot())
                }
                Thread.sleep(100)
                continue
            }
            val path = data.optString("file")
            if (path.isNotBlank() && data.optLong("size") > 0) {
                if (data.optString("state") == "complete") return json("url" to android.net.Uri.fromFile(File(path)).toString(), "job" to data)
                if (job.handle != null) {
                    val info = job.handle!!.torrentFile() ?: continue
                    val first = (info.files().fileOffset(data.getInt("fileIndex")) / info.pieceLength()).toInt()
                    val last = minOf(info.numPieces() - 1, first + (2_000_000 / info.pieceLength()).coerceAtLeast(1))
                    if ((first..last).all { job.handle!!.havePiece(it) }) return json("url" to "http://127.0.0.1:${server.listeningPort}/video/${job.id}", "job" to data)
                }
            }
            Thread.sleep(300)
        }
        val data = job.snapshot()
        error(if (data.optString("state") == "failed") data.optString("error") else if (job.cancelled) "Playback stopped." else "The opening video buffer could not be downloaded. Try another source.")
    }
    fun get(id: String) = jobs[id]
    fun close() { jobs.values.forEach { pause(it.id) }; if (session.isRunning) session.stop(); server.stop(); scheduler.shutdown() }
}

/** Loopback-only, piece-aware byte-range server. Never return zero-filled undownloaded bytes. */
private class PieceServer(private val transfers: Transfers) : NanoHTTPD("127.0.0.1", 0) {
    override fun serve(session: IHTTPSession): Response {
        if (session.method != Method.GET && session.method != Method.HEAD) return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED, "text/plain", "GET or HEAD required")
        val job = transfers.get(session.uri.removePrefix("/video/")) ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Video unavailable")
        val data = job.snapshot()
        val file = File(data.optString("file"))
        val total = data.optLong("size")
        val streaming = job.streaming
        if (total <= 0 || (streaming == null && !file.isFile)) return newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "Buffering")
        val range = ByteRange.parse(session.headers["range"], total)
        if (range == null) return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "Invalid range").also { it.addHeader("Content-Range", "bytes */$total") }
        val partial = session.headers["range"] != null
        if (streaming == null) transfers.prioritize(job, range.first)
        val input: InputStream = if (session.method == Method.HEAD) ByteArrayInputStream(ByteArray(0)) else if (streaming != null) StreamInput(streaming, range.first, range.last) else PieceInput(job, file, range.first, range.last, transfers)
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

private class PieceInput(private val job: Transfers.Job, file: File, start: Long, private val end: Long, private val transfers: Transfers) : InputStream() {
    private val reader = RandomAccessFile(file, "r").also { it.seek(start) }
    private var position = start
    @Volatile private var closed = false
    override fun read(): Int { val bytes = ByteArray(1); return if (read(bytes, 0, 1) < 0) -1 else bytes[0].toInt() and 255 }
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (closed || position > end) return -1
        if (length == 0) return 0
        val handle = job.handle ?: throw IOException("Torrent disconnected")
        val info = handle.torrentFile() ?: throw IOException("Metadata lost")
        val index = job.snapshot().getInt("fileIndex")
        val absolute = info.files().fileOffset(index) + position
        val piece = (absolute / info.pieceLength()).toInt()
        val deadline = System.currentTimeMillis() + 60_000
        transfers.prioritize(job, position)
        while (!handle.havePiece(piece)) {
            if (closed || job.cancelled || System.currentTimeMillis() > deadline) throw IOException("Waiting for peers timed out")
            Thread.sleep(80)
        }
        val available = minOf(length.toLong(), end - position + 1, info.pieceLength() - absolute % info.pieceLength()).toInt()
        val count = reader.read(bytes, offset, available)
        if (count <= 0) throw IOException("Video data could not be read")
        position += count
        return count
    }
    override fun close() { closed = true; reader.close() }
}

class TransferService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val refresh = object : Runnable {
        override fun run() {
            val transfers = (application as YoinkApp).transfers
            val active = transfers.list().objects().filter { it.optString("state") !in listOf("complete", "paused", "failed", "cancelled") }
            if (active.isEmpty()) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return }
            if (wakeLock?.isHeld != true) wakeLock?.acquire(10 * 60_000L)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1, notification(active))
            handler.postDelayed(this, 2000)
        }
    }
    override fun onCreate() {
        super.onCreate()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel("downloads", "Yoink downloads", NotificationManager.IMPORTANCE_LOW))
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Yoink:Transfers")
        startForeground(1, notification(emptyList()))
    }
    private fun notification(jobs: List<JSONObject>): Notification {
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("page", "queue"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val first = jobs.firstOrNull()
        return Notification.Builder(this, "downloads").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(first?.optString("name") ?: "Yoink downloads").setContentText(if (first == null) "Starting…" else if (jobs.size > 1) "${jobs.size} active downloads" else "${(first.optDouble("progress") * 100).toInt()}% · ${first.optString("state")}").setOngoing(true).setContentIntent(pending).setProgress(100, ((first?.optDouble("progress") ?: 0.0) * 100).toInt(), first?.optString("state") == "metadata").build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int { handler.removeCallbacks(refresh); handler.postDelayed(refresh, 1000); return START_NOT_STICKY }
    override fun onDestroy() { handler.removeCallbacks(refresh); if (wakeLock?.isHeld == true) wakeLock?.release(); super.onDestroy() }
    override fun onBind(intent: Intent?) = null
}
