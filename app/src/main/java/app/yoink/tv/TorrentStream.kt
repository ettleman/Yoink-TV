package app.yoink.tv

import com.sun.jna.Pointer
import org.json.JSONArray
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.ErrorCode
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.ReadPieceAlert
import org.libtorrent4j.alerts.TorrentDeletedAlert
import org.libtorrent4j.alerts.TorrentDeleteFailedAlert
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import java.io.File
import java.io.IOException
import java.util.LinkedHashMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Streaming has its own session and lifetime, entirely separate from saved downloads.
 * All files have priority zero. Only a 32 MiB piece window is selected, written to
 * libtorrent's compact part-file, and read through its verified read-piece API.
 * A window change first deletes that native storage and waits for deletion to finish.
 * Re-adding known metadata/peers resets HAVE bits, so backward seeks refetch real bytes.
 */
class TorrentStream(private val job: Transfers.Job, private val folder: File, private val torrentFile: File?) {
    private val lock = Any()
    private val pending = ConcurrentHashMap<Int, CompletableFuture<ByteArray>>()
    private val memory = LinkedHashMap<Int, ByteArray>(16, .75f, true)
    private var memoryBytes = 0
    private var deletion = CompletableFuture<Unit>()
    @Volatile private var closed = false
    @Volatile private var handle: TorrentHandle? = null
    @Volatile private var info: TorrentInfo? = null
    private var selected = -1
    private var window = IntRange.EMPTY
    private var trackers = emptyList<String>()
    private var webSeeds = emptyList<String>()
    private var peers = emptyList<TcpEndpoint>()
    @Volatile private var totalReceived = 0L
    private var previousDone = 0L
    private var waitingForPiece = false
    @Volatile private var changingWindow = false
    @Volatile var testAllowLocalWebSeeds = false
    val session = SessionManager()
    init {
        session.addListener(object : AlertListener {
            override fun types(): IntArray? = null
            override fun alert(alert: Alert<*>) {
                when (alert) {
                    is TorrentDeletedAlert -> deletion.complete(Unit)
                    is TorrentDeleteFailedAlert -> deletion.completeExceptionally(IOException(alert.error.message))
                    is ReadPieceAlert -> {
                        val future = pending.remove(alert.piece()) ?: return
                        if (alert.error().isError || alert.bufferPtr() == 0L) future.completeExceptionally(IOException("The source could not supply a video piece."))
                        else {
                            // Copy during the alert callback: its native buffer expires afterwards.
                            val bytes = ByteArray(alert.size())
                            Pointer(alert.bufferPtr()).read(0, bytes, 0, bytes.size)
                            future.complete(bytes)
                        }
                    }
                }
            }
        })
    }
    fun open(requested: Int = -1) = synchronized(lock) {
        checkOpen()
        folder.mkdirs()
        val params = SessionParams(SettingsPack().maxQueuedDiskBytes(2 * 1024 * 1024).sendBufferWatermark(256 * 1024))
        params.setPosixDiskIO()
        session.start(params)
        if (testAllowLocalWebSeeds) session.applySettings(SettingsPack().setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.ssrf_mitigation.swigValue(), false))
        session.maxConnections(50)
        session.startDht()
        val metadata = parameters()
        metadata.flags = metadata.flags.or_(TorrentFlags.UPLOAD_MODE).and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv())
        add(metadata)
        job.set("state" to "metadata")
        val deadline = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < deadline) {
            checkOpen()
            val h = handle ?: error("Streaming session was lost.")
            if (h.status().hasMetadata()) {
                val borrowed = h.torrentFile() ?: error("Missing torrent metadata")
                // torrentFile() borrows native metadata from its handle. The rolling
                // stream owns a deep copy that survives deletion of each window.
                info = TorrentInfo(org.libtorrent4j.swig.torrent_info(borrowed.swig()))
                select(requested)
                return@synchronized
            }
            Thread.sleep(150)
        }
        error("No torrent metadata arrived. Try another source.")
    }
    private fun parameters(): AddTorrentParams = if (torrentFile?.isFile == true) AddTorrentParams(libtorrent.load_torrent_file(torrentFile.path)) else AddTorrentParams.parseMagnetUri(job.snapshot().getString("uri"))
    private fun add(params: AddTorrentParams) {
        params.savePath = folder.path
        val error = ErrorCode(error_code())
        val h = SessionHandle(session.swig()).addTorrent(params, error)
        if (error.isError) throw IOException(error.message)
        handle = h
    }
    private fun select(requested: Int) {
        val ti = info ?: error("Missing metadata")
        val files = ti.files()
        val data = job.snapshot()
        val options = (0 until files.numFiles()).filter {
            Regex("(?i)\\.(mp4|mkv|avi|mov|m4v|webm|ts|m2ts|mp3|flac|m4a|aac|ogg|wav)$").containsMatchIn(files.filePath(it)) && !Regex("(?i)(^|[/._ -])sample([/._ -]|$)").containsMatchIn(files.filePath(it))
        }
        require(options.isNotEmpty()) { "This source has no playable video or audio." }
        val episode = "(?i)(S%02dE%02d|%dx%02d)(?![0-9])".format(data.optInt("season"), data.optInt("episode"), data.optInt("season"), data.optInt("episode")).toRegex()
        selected = requested.takeIf { it in options } ?: options.filter { data.optInt("episode") > 0 && episode.containsMatchIn(files.filePath(it)) }.maxByOrNull { files.fileSize(it) } ?: options.maxBy { files.fileSize(it) }
        job.set("fileIndex" to selected, "size" to files.fileSize(selected), "bufferLimit" to StreamWindow.DISK_BYTES, "files" to JSONArray(options.map { json("index" to it, "name" to files.fileName(it), "size" to files.fileSize(it)) }))
        rotate((files.fileOffset(selected) / ti.pieceLength()).toInt())
    }
    fun choose(index: Int) = synchronized(lock) { checkOpen(); select(index) }
    private fun rotate(piece: Int) {
        checkOpen()
        changingWindow = true
        val ti = info ?: error("Missing metadata")
        val files = ti.files()
        val first = (files.fileOffset(selected) / ti.pieceLength()).toInt()
        val last = ((files.fileOffset(selected) + files.fileSize(selected) - 1) / ti.pieceLength()).toInt()
        val next = StreamWindow.pieces(piece, first, last, ti.pieceLength())
        handle?.let { h ->
            trackers = (trackers + h.trackers().map { it.url() }).distinct()
            webSeeds = (webSeeds + h.urlSeeds()).distinct()
            peers = (peers + h.peerInfo().mapNotNull {
                runCatching { val uri = java.net.URI(it.ip()); TcpEndpoint(uri.host, uri.port) }.getOrNull()
            }).distinctBy { it.toString() }.take(40)
            totalReceived += runCatching { h.status().totalPayloadDownload() }.getOrDefault(0)
            removeWindow(h)
        }
        checkOpen()
        require(folder.usableSpace > StreamWindow.DISK_BYTES + 40L * 1024 * 1024) { "Streaming needs about 75 MB of free space for its temporary buffer." }
        val params = parameters()
        params.torrentInfo = ti
        params.trackers = (params.trackers + trackers).distinct()
        params.urlSeeds = (params.urlSeeds + webSeeds).distinct()
        params.peers(peers)
        params.filePriorities(Array(files.numFiles()) { Priority.IGNORE })
        params.flags = params.flags.and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv()).or_(TorrentFlags.UPLOAD_MODE).or_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        window = next
        add(params)
        // Initial file priorities override initial piece priorities in libtorrent.
        // Apply the bounded piece selection afterwards, before allowing payload data.
        handle!!.prioritizePieces(Array(ti.numPieces()) { if (it in next) Priority.DEFAULT else Priority.IGNORE })
        handle!!.unsetFlags(TorrentFlags.UPLOAD_MODE)
        changingWindow = false
        previousDone = 0
        job.set("state" to "buffering", "bufferBytes" to 0, "progress" to 0, "eta" to -1)
    }
    private fun removeWindow(h: TorrentHandle) {
        deletion = CompletableFuture()
        handle = null
        pending.values.forEach { it.completeExceptionally(IOException("Video position changed")) }; pending.clear()
        session.remove(h, SessionHandle.DELETE_FILES)
        try { deletion.get(15, TimeUnit.SECONDS) }
        catch (error: Exception) { throw IOException("The old streaming buffer could not be cleared.", error) }
        // This directory contains transient piece data only. Metadata is kept outside it.
        folder.listFiles()?.forEach { it.deleteRecursively() }
    }
    fun read(position: Long, bytes: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int = synchronized(lock) {
        checkOpen()
        if (cancelled()) throw IOException("Player closed this stream")
        val ti = info ?: throw IOException("Waiting for video metadata")
        val fileOffset = ti.files().fileOffset(selected)
        val size = ti.files().fileSize(selected)
        if (position >= size) return@synchronized -1
        val absolute = fileOffset + position
        val piece = (absolute / ti.pieceLength()).toInt()
        var block = memory[piece]
        if (block == null) {
            if (piece !in window) rotate(piece)
            val h = handle ?: throw IOException("Stream disconnected")
            val deadline = System.currentTimeMillis() + 90_000
            waitingForPiece = true
            try {
                h.setPieceDeadline(piece, 0)
                while (!h.havePiece(piece)) {
                    checkOpen()
                    if (cancelled()) throw IOException("Player closed this stream")
                    if (System.currentTimeMillis() > deadline) throw IOException("No video data arrived. Try another source.")
                    val status = h.status()
                    if (status.errorCode().isError) throw IOException(status.errorCode().message)
                    Thread.sleep(60)
                }
                val future = CompletableFuture<ByteArray>(); pending[piece] = future
                h.readPiece(piece)
                block = future.get(15, TimeUnit.SECONDS)
                // Retain one oversized piece rather than copying it again for every HTTP chunk.
                val memoryLimit = maxOf(StreamWindow.MEMORY_BYTES, block!!.size)
                memory[piece] = block!!; memoryBytes += block!!.size
                val iterator = memory.entries.iterator()
                while (memoryBytes > memoryLimit && iterator.hasNext()) { val entry = iterator.next(); memoryBytes -= entry.value.size; iterator.remove() }
            } finally { waitingForPiece = false }
        }
        val within = (absolute % ti.pieceLength()).toInt()
        val count = minOf(length.toLong(), size - position, (block!!.size - within).toLong()).toInt()
        if (count <= 0) throw IOException("Invalid streaming piece")
        System.arraycopy(block, within, bytes, offset, count)
        job.set("state" to "streaming", "streamPosition" to position + count)
        count
    }
    fun ready() = info != null && selected >= 0 && handle != null && !closed
    fun update() {
        if (changingWindow) return
        val h = handle ?: return
        if (!h.isValid) return
        val status = h.status()
        if (changingWindow || h !== handle) return
        val done = status.totalWantedDone()
        if (done > previousDone) job.touched = System.currentTimeMillis()
        previousDone = done
        val buffered = status.totalWanted().coerceAtMost(StreamWindow.DISK_BYTES)
        job.set("bytes" to totalReceived + status.totalPayloadDownload(), "rate" to status.downloadPayloadRate(), "peers" to status.numPeers(), "seeds" to status.numSeeds(), "bufferBytes" to done, "progress" to if (buffered > 0) done.toDouble() / buffered else 0, "stalled" to (waitingForPiece && System.currentTimeMillis() - job.touched > 45_000))
        if (status.errorCode().isError) throw IOException(status.errorCode().message)
    }
    fun close() {
        closed = true
        pending.values.forEach { it.completeExceptionally(IOException("Streaming stopped")) }
        synchronized(lock) {
            runCatching { handle?.let { removeWindow(it) } }
            session.stop()
            folder.deleteRecursively()
            memory.clear(); memoryBytes = 0
        }
    }
    private fun checkOpen() { if (closed || job.cancelled) throw IOException("Streaming stopped") }
}
