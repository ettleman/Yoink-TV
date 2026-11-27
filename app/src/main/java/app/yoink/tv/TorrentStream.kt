package app.yoink.tv

import com.sun.jna.Pointer
import org.json.JSONArray
import org.libtorrent4j.*
import org.libtorrent4j.alerts.*
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import java.io.File
import java.io.IOException
import java.util.LinkedHashMap
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Two bounded video windows overlap: the next fills before the current one is retired.
 * A bounded footer allowance handles container probes through the same peer connections.
 * Phone downloads retain a single window. No full media file or sparse full-file allocation.
 */
class TorrentStream(private val job: Transfers.Job, private val folder: File, private val torrentFile: File?) {
    private val television = job.snapshot().optString("mode") == "stream"
    private val banks = Array(if (television) 2 else 1) { Bank(it) }
    private val selection = Any()
    private val cacheLock = Any()
    private val discovery = Any()
    private val memory = LinkedHashMap<Int, ByteArray>(16, .75f, true)
    private var memoryBytes = 0
    private var trackers = emptyList<String>()
    private var webSeeds = emptyList<String>()
    private var peers = emptyList<TcpEndpoint>()
    private val retiredBytes = AtomicLong()
    private val waiting = AtomicInteger()
    private val readWaitMs = AtomicLong()
    private val handovers = AtomicInteger()
    private val prefetching = AtomicBoolean()
    private val prefetcher = Executors.newSingleThreadExecutor()
    @Volatile private var closed = false
    @Volatile private var changingFile = false
    @Volatile private var info: TorrentInfo? = null
    @Volatile private var selected = -1
    @Volatile private var metadataReady = false
    @Volatile private var fileFirst = 0
    @Volatile private var fileLast = -1
    @Volatile private var footerFirst = Int.MAX_VALUE
    @Volatile private var cursor = 0L
    @Volatile private var currentBank = 0
    @Volatile private var lastConsumedBank = 0
    @Volatile private var openedAt = 0L
    @Volatile private var startupReady = false
    @Volatile private var startupTarget = 1L
    @Volatile var testAllowLocalWebSeeds = false

    private inner class Lease(val bank: Bank, val handle: TorrentHandle) : AutoCloseable {
        override fun close() { synchronized(bank.gate) { bank.readers--; bank.lastUse = System.nanoTime() } }
    }
    private inner class Bank(val index: Int) {
        val gate = Any()
        private val configureLock = Any()
        private val session = SessionManager()
        private var started = false
        private var deletion = CompletableFuture<Unit>()
        val pending = ConcurrentHashMap<Int, CompletableFuture<ByteArray>>()
        val path = File(folder, "window-$index")
        @Volatile var handle: TorrentHandle? = null
        @Volatile var range = IntRange.EMPTY
        @Volatile var planned = IntRange.EMPTY
        @Volatile var changing = false
        @Volatile var configured = CompletableFuture.completedFuture(Unit)
        @Volatile var paused = false
        @Volatile var lastUse = 0L
        var readers = 0
        init {
            session.addListener(object : AlertListener {
                override fun types(): IntArray? = null
                override fun alert(alert: Alert<*>) {
                    when (alert) {
                        is TorrentDeletedAlert -> deletion.complete(Unit)
                        is TorrentDeleteFailedAlert -> deletion.completeExceptionally(IOException(alert.error.message))
                        is ReadPieceAlert -> {
                            val result = pending.remove(alert.piece()) ?: return
                            if (alert.error().isError || alert.bufferPtr() == 0L) result.completeExceptionally(IOException("The source could not supply a video piece."))
                            else {
                                // The native alert owns this pointer; copy before its callback returns.
                                val bytes = ByteArray(alert.size())
                                Pointer(alert.bufferPtr()).read(0, bytes, 0, bytes.size)
                                result.complete(bytes)
                            }
                        }
                    }
                }
            })
        }
        private fun start() {
            if (started) return
            path.mkdirs()
            val settings = SettingsPack().listenInterfaces("0.0.0.0:0").maxQueuedDiskBytes(2 * 1024 * 1024).sendBufferWatermark(256 * 1024)
            val params = SessionParams(settings); params.setPosixDiskIO(); session.start(params)
            if (testAllowLocalWebSeeds) session.applySettings(SettingsPack().setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.ssrf_mitigation.swigValue(), false))
            session.maxConnections(40)
            session.startDht()
            started = true
        }
        private fun add(params: AddTorrentParams) {
            params.savePath = path.path
            val error = ErrorCode(error_code())
            val h = SessionHandle(session.swig()).addTorrent(params, error)
            if (error.isError) throw IOException(error.message)
            handle = h
        }
        fun metadata() = synchronized(configureLock) {
            start()
            val params = parameters()
            params.flags = params.flags.or_(TorrentFlags.UPLOAD_MODE).and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv())
            add(params)
        }
        fun acquire(piece: Int): Lease? = synchronized(gate) {
            val h = handle
            if (closed || changingFile || changing || h == null || piece !in range && !(television && piece in footerFirst..fileLast)) null
            else { readers++; lastUse = System.nanoTime(); Lease(this, h) }
        }
        fun reserve(next: IntRange): Boolean = synchronized(gate) {
            if (closed || changing || readers != 0) false else {
                changing = true; planned = next; configured = CompletableFuture(); true
            }
        }
        fun idle() = synchronized(gate) { !changing && readers == 0 }
        private fun retire() {
            val old = handle ?: return
            collectDiscovery(old)
            retiredBytes.addAndGet(runCatching { old.status().totalPayloadDownload() }.getOrDefault(0))
            handle = null
            pending.values.forEach { it.completeExceptionally(IOException("Video position changed")) }; pending.clear()
            deletion = CompletableFuture()
            session.remove(old, SessionHandle.DELETE_FILES)
            try { deletion.get(15, TimeUnit.SECONDS) }
            catch (e: Exception) { throw IOException("The old video buffer could not be cleared.", e) }
            path.listFiles()?.forEach { it.deleteRecursively() }
        }
        fun configure() = synchronized(configureLock) {
            try {
                checkOpen(); start(); retire(); checkOpen()
                val ti = info ?: error("Missing video metadata")
                val required = planned.count().toLong() * ti.pieceLength() + if (television) maxOf(StreamWindow.PROBE_BYTES, ti.pieceLength().toLong()) else 0
                require(path.usableSpace > required + 40L * 1024 * 1024) { "Free at least 140 MB on the TV for smooth streaming." }
                val params = parameters(); params.torrentInfo = ti
                synchronized(discovery) {
                    params.trackers = (params.trackers + trackers).distinct()
                    params.urlSeeds = (params.urlSeeds + webSeeds).distinct()
                    params.peers((params.peers() + peers).distinctBy { it.toString() }.map { it.clone() })
                }
                params.filePriorities(Array(ti.files().numFiles()) { Priority.IGNORE })
                params.flags = params.flags.and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv()).and_(TorrentFlags.SEQUENTIAL_DOWNLOAD.inv()).or_(TorrentFlags.UPLOAD_MODE)
                add(params)
                val h = handle!!
                val next = planned
                h.prioritizePieces(Array(ti.numPieces()) { if (it in next) Priority.DEFAULT else Priority.IGNORE })
                // A deadline pipeline lets libtorrent assign urgent pieces to its fastest peers.
                for (piece in next) h.setPieceDeadline(piece, ((piece - next.first).toLong() * 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                range = next; paused = false
                h.unsetFlags(TorrentFlags.UPLOAD_MODE)
                configured.complete(Unit)
            } catch (e: Throwable) { range = IntRange.EMPTY; configured.completeExceptionally(e); throw e }
            finally { changing = false }
        }
        fun read(lease: Lease, piece: Int, cancelled: () -> Boolean): ByteArray {
            val fresh = CompletableFuture<ByteArray>()
            val result = pending.putIfAbsent(piece, fresh) ?: fresh.also {
                synchronized(gate) {
                    if (lease.handle.havePiece(piece)) lease.handle.readPiece(piece)
                    else {
                        lease.handle.piecePriority(piece, Priority.TOP_PRIORITY)
                        lease.handle.setPieceDeadline(piece, 0, TorrentHandle.ALERT_WHEN_AVAILABLE)
                        if (paused) { paused = false; lease.handle.resume() }
                    }
                }
            }
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(90)
            val start = System.nanoTime(); waiting.incrementAndGet()
            try {
                while (true) {
                    checkOpen(); if (cancelled()) throw IOException("Player closed this request")
                    try { return result.get(150, TimeUnit.MILLISECONDS) }
                    catch (_: TimeoutException) { if (System.nanoTime() > end) throw IOException("This source is too slow. Choose another source.") }
                }
                @Suppress("UNREACHABLE_CODE") error("unreachable")
            } finally { waiting.decrementAndGet(); readWaitMs.addAndGet(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)) }
        }
        fun stop() = synchronized(configureLock) {
            pending.values.forEach { it.completeExceptionally(IOException("Streaming stopped")) }; pending.clear()
            if (started) { runCatching { retire() }; session.stop(); started = false }
            range = IntRange.EMPTY; path.deleteRecursively()
        }
    }
    private fun parameters(): AddTorrentParams = if (torrentFile?.isFile == true) AddTorrentParams(libtorrent.load_torrent_file(torrentFile.path)) else AddTorrentParams.parseMagnetUri(job.snapshot().getString("uri"))
    private fun collectDiscovery(h: TorrentHandle) = synchronized(discovery) {
        trackers = (trackers + runCatching { h.trackers().map { it.url() } }.getOrDefault(emptyList())).distinct()
        webSeeds = (webSeeds + runCatching { h.urlSeeds() }.getOrDefault(emptyList())).distinct()
        peers = (peers + runCatching { h.peerInfo().mapNotNull { p -> runCatching { val uri = java.net.URI(p.ip()); TcpEndpoint(uri.host, uri.port) }.getOrNull() } }.getOrDefault(emptyList())).distinctBy { it.toString() }.take(60)
    }
    fun open(requested: Int = -1) {
        checkOpen(); folder.mkdirs(); openedAt = System.currentTimeMillis()
        banks[0].metadata(); job.set("state" to "metadata")
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(120)
        while (System.nanoTime() < end) {
            checkOpen()
            val h = banks[0].handle ?: error("Metadata connection was lost")
            if (h.status().hasMetadata()) {
                val borrowed = h.torrentFile() ?: error("Missing torrent metadata")
                info = TorrentInfo(org.libtorrent4j.swig.torrent_info(borrowed.swig()))
                select(requested); return
            }
            Thread.sleep(100)
        }
        error("No torrent metadata arrived. Try another source.")
    }
    private fun select(requested: Int) {
        val ti = info ?: error("Missing metadata"); val files = ti.files(); val data = job.snapshot()
        val options = (0 until files.numFiles()).filter { Regex("(?i)\\.(mp4|mkv|avi|mov|m4v|webm|ts|m2ts|mp3|flac|m4a|aac|ogg|wav)$").containsMatchIn(files.filePath(it)) && !Regex("(?i)(^|[/._ -])sample([/._ -]|$)").containsMatchIn(files.filePath(it)) }
        require(options.isNotEmpty()) { "This source has no playable video or audio." }
        val episode = "(?i)(S%02dE%02d|%dx%02d)(?![0-9])".format(data.optInt("season"), data.optInt("episode"), data.optInt("season"), data.optInt("episode")).toRegex()
        selected = requested.takeIf { it in options } ?: options.filter { data.optInt("episode") > 0 && episode.containsMatchIn(files.filePath(it)) }.maxByOrNull { files.fileSize(it) } ?: options.maxBy { files.fileSize(it) }
        fileFirst = (files.fileOffset(selected) / ti.pieceLength()).toInt()
        fileLast = ((files.fileOffset(selected) + files.fileSize(selected) - 1) / ti.pieceLength()).toInt()
        footerFirst = maxOf(fileFirst, fileLast - maxOf(1, ((StreamWindow.PROBE_BYTES + ti.pieceLength() - 1) / ti.pieceLength()).toInt()) + 1)
        cursor = 0; startupReady = false
        startupTarget = minOf(files.fileSize(selected), if (television) StreamWindow.STARTUP_BYTES else 1)
        val limit = if (television) 2 * (StreamWindow.BANK_BYTES + maxOf(StreamWindow.PROBE_BYTES, ti.pieceLength().toLong())) else StreamWindow.BANK_BYTES
        job.set("fileIndex" to selected, "size" to files.fileSize(selected), "bufferLimit" to limit, "startupTarget" to startupTarget, "state" to "buffering", "files" to JSONArray(options.map { json("index" to it, "name" to files.fileName(it), "size" to files.fileSize(it)) }))
        banks[0].reserve(StreamWindow.pieces(fileFirst, fileFirst, fileLast, ti.pieceLength()))
        banks[0].configure(); metadataReady = true
    }
    fun choose(index: Int) {
        changingFile = true; metadataReady = false
        try {
            banks.forEach { bank -> bank.pending.values.forEach { it.completeExceptionally(IOException("Selected file changed")) } }
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (banks.any { synchronized(it.gate) { it.readers > 0 } } && System.nanoTime() < end) Thread.sleep(10)
            require(banks.all { it.idle() }) { "Wait for playback to stop before choosing another file." }
            banks.forEach { it.stop() }; synchronized(cacheLock) { memory.clear(); memoryBytes = 0 }
            changingFile = false; select(index)
        } finally { changingFile = false }
    }
    private fun lease(piece: Int, cancelled: () -> Boolean): Lease {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(90)
        while (System.nanoTime() < end) {
            checkOpen(); if (cancelled() || changingFile) throw IOException("Video request ended")
            banks.sortedBy { it.paused }.forEach { bank -> bank.acquire(piece)?.let { return it } }
            val planned = banks.firstOrNull { it.changing && piece in it.planned }
            if (planned != null) { try { planned.configured.get(150, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) {}; continue }
            val slot = synchronized(selection) {
                if (banks.any { !it.changing && piece in it.range || it.changing && piece in it.planned }) return@synchronized null
                val ti = info ?: error("Missing metadata")
                banks.sortedBy { it.lastUse }.firstOrNull { bank ->
                    bank.reserve(StreamWindow.pieces(piece, fileFirst, fileLast, ti.pieceLength()))
                }
            }
            if (slot != null) { slot.configure(); continue }
            Thread.sleep(20)
        }
        throw IOException("The source could not keep up with playback.")
    }
    fun read(position: Long, bytes: ByteArray, offset: Int, length: Int, cancelled: () -> Boolean): Int {
        checkOpen(); if (length == 0) return 0
        val ti = info ?: throw IOException("Waiting for video metadata"); val file = selected
        val size = ti.files().fileSize(file); if (position >= size) return -1
        val absolute = ti.files().fileOffset(file) + position; val piece = (absolute / ti.pieceLength()).toInt()
        var block = synchronized(cacheLock) { memory[piece] }
        if (block == null) {
            lease(piece, cancelled).use { acquired ->
                block = synchronized(cacheLock) { memory[piece] }
                if (block == null) {
                    block = acquired.bank.read(acquired, piece, cancelled)
                    synchronized(cacheLock) {
                        if (!memory.containsKey(piece)) { memory[piece] = block!!; memoryBytes += block!!.size }
                        val limit = maxOf(StreamWindow.MEMORY_BYTES, block!!.size)
                        val entries = memory.entries.iterator()
                        while (memoryBytes > limit && entries.hasNext()) { val e = entries.next(); if (e.key == fileFirst && e.value.size <= limit / 2) continue; memoryBytes -= e.value.size; entries.remove() }
                    }
                }
                if (piece in acquired.bank.range) {
                    if (lastConsumedBank != acquired.bank.index) handovers.incrementAndGet()
                    lastConsumedBank = acquired.bank.index; currentBank = acquired.bank.index
                }
            }
        }
        val within = (absolute % ti.pieceLength()).toInt()
        val count = minOf(length.toLong(), size - position, (block!!.size - within).toLong()).toInt()
        if (count <= 0) throw IOException("Invalid video piece")
        System.arraycopy(block, within, bytes, offset, count)
        if (position < size - StreamWindow.PROBE_BYTES || size <= StreamWindow.BANK_BYTES) cursor = position + count
        job.touched = System.currentTimeMillis()
        // Avoid serializing mutable JSON for every 16 KiB HTTP copy.
        return count
    }
    fun ready() = metadataReady && info != null && selected >= 0 && !closed
    fun preroll() {
        val scratch = ByteArray(1)
        var position = 0L
        while (position < startupTarget) {
            read(position, scratch, 0, 1) { job.cancelled }
            val ti = info ?: error("Missing metadata")
            val absolute = ti.files().fileOffset(selected) + position
            position = minOf(startupTarget, position + ti.pieceLength() - absolute % ti.pieceLength())
        }
        cursor = 0; startupReady = true
        job.set("state" to "streaming", "startupReady" to true)
    }
    fun update() {
        if (closed || changingFile) return
        val ti = info
        var done = 0L; var total = 0L; var rate = 0; var peerCount = 0; var seeds = 0; var ahead = 0L
        var currentFull = false
        val cursorPiece = if (ti != null && selected >= 0) ((ti.files().fileOffset(selected) + cursor) / ti.pieceLength()).toInt() else -1
        for (bank in banks) {
            if (bank.changing) continue
            val h = bank.handle ?: continue
            val s = runCatching { h.status(TorrentHandle.QUERY_PIECES.or_(TorrentHandle.QUERY_ACCURATE_DOWNLOAD_COUNTERS)) }.getOrNull() ?: continue
            if (bank.changing || bank.handle !== h) continue
            if (s.errorCode().isError) throw IOException(s.errorCode().message)
            total += s.totalPayloadDownload(); done += s.totalWantedDone(); rate += s.downloadPayloadRate(); peerCount += s.numPeers(); seeds += s.numSeeds()
            if (ti != null && cursorPiece in bank.range) {
                val bits = s.pieces()
                for (piece in cursorPiece..bank.range.last) { if (!bits.getBit(piece)) break; ahead += ti.pieceSize(piece) }
                ahead = (ahead - (ti.files().fileOffset(selected) + cursor) % ti.pieceLength()).coerceAtLeast(0)
                currentBank = bank.index
                currentFull = !bank.range.isEmpty() && bank.range.all { bits.getBit(it) }
            }
        }
        val bufferedTarget = startupTarget.coerceAtLeast(1)
        job.set("bytes" to retiredBytes.get() + total, "rate" to rate, "peers" to peerCount, "seeds" to seeds, "bufferBytes" to done, "aheadBytes" to ahead, "streamPosition" to cursor, "readWaitMs" to readWaitMs.get(), "handovers" to handovers.get(), "progress" to if (!startupReady) minOf(1.0, ahead.toDouble() / bufferedTarget) else minOf(1.0, done.toDouble() / job.snapshot().optLong("bufferLimit", StreamWindow.BANK_BYTES)), "stalled" to (waiting.get() > 0 && System.currentTimeMillis() - job.touched > 15_000))
        if (television && currentFull && !prefetching.get()) {
            val active = banks[currentBank]
            val capturedRange = active.range
            val capturedHandle = active.handle
            val next = capturedRange.last + 1
            if (next > fileLast || banks.take(2).any { !it.changing && next in it.range || it.changing && next in it.planned }) return
            if (!prefetching.compareAndSet(false, true)) return
            prefetcher.execute {
                try {
                    if (!closed) {
                        val old = capturedHandle ?: return@execute
                        val other = banks[1 - active.index]
                        val accepted = synchronized(selection) {
                            !closed && currentBank == active.index && active.handle === old && active.range == capturedRange &&
                                !active.changing && other.lastUse <= active.lastUse &&
                                !(next in other.range || other.changing && next in other.planned) &&
                                other.reserve(StreamWindow.pieces(next, fileFirst, fileLast, info!!.pieceLength()))
                        }
                        if (accepted) {
                            collectDiscovery(old)
                            // The completed window remains readable while the next one connects.
                            synchronized(active.gate) {
                                // Do not pause a concurrent footer probe that still needs network bytes.
                                if (active.pending.keys.none { !old.havePiece(it) }) { active.paused = true; old.pause() }
                            }
                            other.configure()
                        }
                    }
                } catch (e: Exception) { if (!closed) android.util.Log.w("Yoink", "Read-ahead will retry", e) }
                finally { prefetching.set(false) }
            }
        }
    }
    fun close() {
        closed = true; prefetcher.shutdownNow()
        banks.forEach { bank -> bank.pending.values.forEach { it.completeExceptionally(IOException("Streaming stopped")) } }
        banks.forEach { it.stop() }
        folder.deleteRecursively(); synchronized(cacheLock) { memory.clear(); memoryBytes = 0 }
    }
    private fun checkOpen() { if (closed || job.cancelled) throw IOException("Streaming stopped") }
}
